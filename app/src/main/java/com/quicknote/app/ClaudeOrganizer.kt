package com.quicknote.app

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.errors.RateLimitException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import org.json.JSONObject
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class OrganizerException(message: String) : Exception(message)

/**
 * The "agent under the hood": one Claude call per note that cleans up the text
 * and returns structured fields (priority, category, due date, calendar intent, repeat, vision).
 */
class ClaudeOrganizer(
    apiKey: String,
    private val model: String,
    private val onUsage: (input: Long, output: Long, cacheRead: Long, cacheWrite: Long) -> Unit = { _, _, _, _ -> },
) {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofSeconds(60))
        .build()

    /** The fields Claude fills in for one note. */
    private val noteProperties: LinkedHashMap<String, Any> = run {
        fun str(desc: String) = mapOf("type" to "string", "description" to desc)
        linkedMapOf(
            "title" to str("Short, clear title, max ~8 words."),
            "body" to str("Cleaned-up, readable version of the note. Fix transcription errors, filler words and grammar; keep the user's meaning and every concrete detail. Use short paragraphs or '- ' bullet lines for lists/steps. Do not invent facts."),
            "priority" to mapOf("type" to "string", "enum" to listOf("high", "medium", "low"),
                "description" to "high = urgent, time-sensitive (within ~48h), important commitments or blockers; low = someday ideas, nice-to-haves; medium otherwise."),
            "category" to mapOf("type" to "string", "enum" to listOf("task", "event", "reminder", "idea", "note", "shopping", "journal")),
            "due_date" to str("Absolute date YYYY-MM-DD if the note implies one (resolve 'tomorrow', 'next Friday' etc. relative to the current date given), else empty string."),
            "due_time" to str("24h HH:mm if a specific time is implied, else empty string."),
            "duration_minutes" to mapOf("type" to "integer", "description" to "Expected event length in minutes if it is an event/appointment, else 0."),
            "add_to_calendar" to mapOf("type" to "boolean", "description" to "true only if this is an appointment, meeting, event, deadline or time-bound reminder that has a due_date."),
            "repeat" to mapOf("type" to "string", "enum" to listOf("", "DAILY", "WEEKDAYS", "WEEKLY", "MONTHLY"),
                "description" to "Set only when the note describes a recurring habit, routine or bill (e.g. 'every day', 'every weekday', 'every week', 'every month'), else empty string."),
            "tags" to mapOf("type" to "array", "items" to mapOf("type" to "string"), "description" to "1-4 short lowercase topic tags. Reuse the user's existing tags (listed) whenever one fits; only add a new tag when none does."),
            "related" to mapOf("type" to "array", "items" to mapOf("type" to "integer"),
                "description" to "Numbers of the user's existing notes (from the numbered list) that are genuinely connected to this one: same project, idea, person or goal. At most 4. Empty when nothing is clearly connected or no list is given."),
            "folder" to str("Folder to file this note in. Strongly prefer one of the user's existing folders (exact name) whose example notes are on the same topic, and follow the user's past corrections. Only when no existing folder fits, invent a short, specific new folder name (1-3 words, Title Case). Never invent a folder that means the same as an existing one, and avoid vague names like Misc, Other or General."),
            "append_to" to mapOf("type" to "integer",
                "description" to "0 in almost all cases. Set to the 1-based number of an existing open list/shopping note ONLY when the user is clearly adding item(s) to that specific existing list (e.g. 'add oat milk to groceries' when an open Groceries list is in the numbered list)."),
            "append_items" to mapOf("type" to "array", "items" to mapOf("type" to "string"),
                "description" to "When append_to > 0, the concise item(s) to append to that list (no leading dash). Empty array when append_to is 0."),
        )
    }

    private fun objectSchema(properties: Map<String, Any>) = mapOf(
        "type" to "object", "properties" to properties,
        "required" to properties.keys.toList(), "additionalProperties" to false,
    )

    private fun format(schema: Map<String, Any>): JsonOutputFormat = JsonOutputFormat.builder().schema(
        JsonOutputFormat.Schema.builder().apply { schema.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }.build()
    ).build()

    /** One note, as before. */
    private val noteSchema: JsonOutputFormat = format(objectSchema(noteProperties))

    /** A brain dump that may hold several separate thoughts: one entry per thought. */
    private val splitSchema: JsonOutputFormat = run {
        val part = LinkedHashMap<String, Any>()
        part["source"] = mapOf("type" to "string", "description" to "The user's own words (as given, uncleaned) that make up this thought. Together the parts cover the whole input.")
        part.putAll(noteProperties)
        format(objectSchema(mapOf(
            "notes" to mapOf(
                "type" to "array", "items" to objectSchema(part),
                "description" to "Usually exactly ONE entry. Use several only when the input clearly holds separate, unrelated thoughts (see the rules).",
            ),
        )))
    }

    private fun nowLine(): String {
        val now = ZonedDateTime.now()
        return "Current local date/time: ${now.format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm"))} (${now.zone.id})."
    }

    /** Effort is sent when the model supports it; see [call] for the fallback when it doesn't. */
    private fun outputConfig(format: JsonOutputFormat?, withEffort: Boolean): OutputConfig {
        val b = OutputConfig.builder()
        if (withEffort) b.effort(OutputConfig.Effort.LOW)
        if (format != null) b.format(format)
        return b.build()
    }

    private fun cachedSystemBlocks(stablePrefix: String, dynamicSuffix: String? = null): List<TextBlockParam> = buildList {
        add(
            TextBlockParam.builder()
                .text(stablePrefix)
                .cacheControl(CacheControlEphemeral.builder().build())
                .build()
        )
        if (!dynamicSuffix.isNullOrBlank()) {
            add(TextBlockParam.builder().text(dynamicSuffix).build())
        }
    }

    /**
     * Sends one request built by [build] (its argument says whether to include `effort`). If the
     * API rejects `effort` for the chosen model, the request is sent once more without it.
     * Every failure becomes an [OrganizerException] with a short, plain message.
     */
    private fun call(build: (withEffort: Boolean) -> MessageCreateParams): String {
        val response: Message = try {
            try {
                client.messages().create(build(true))
            } catch (e: AnthropicServiceException) {
                val msg = apiMessage(e).orEmpty()
                if (e.statusCode() == 400 && msg.contains("effort", ignoreCase = true)) client.messages().create(build(false)) else throw e
            }
        } catch (e: UnauthorizedException) {
            throw OrganizerException("Your API key wasn't accepted. Check it in Settings.")
        } catch (e: RateLimitException) {
            throw OrganizerException("Claude is busy (rate limited). Tap Retry in a minute.")
        } catch (e: AnthropicServiceException) {
            throw OrganizerException(friendlyError(e.statusCode(), apiMessage(e), model))
        } catch (e: AnthropicIoException) {
            throw OrganizerException("No connection. Tap Retry when you're online.")
        }
        runCatching {
            val u = response.usage()
            onUsage(
                u.inputTokens(),
                u.outputTokens(),
                u.cacheReadInputTokens().orElse(0L),
                u.cacheCreationInputTokens().orElse(0L),
            )
        }
        val stop = response.stopReason().orElse(null)
        if (stop == StopReason.REFUSAL) throw OrganizerException("Claude declined to process this note.")
        if (stop == StopReason.MAX_TOKENS) throw OrganizerException("Claude's answer was cut off. Tap Retry.")
        return response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
    }

    /**
     * Tidies one captured note. With [allowSplit], a ramble that holds several separate thoughts
     * comes back as several notes: the first is [note] itself, the rest are new notes. [folders]
     * shows what each folder holds, [tags] are tags already in use, [lessons] are the user's
     * own past filing corrections, and [base64Images] are attached JPEG photos for Vision.
     */
    fun organize(
        note: Note,
        upcomingEvents: String?,
        folders: List<FolderInfo> = emptyList(),
        linkCandidates: List<Note> = emptyList(),
        tags: List<String> = emptyList(),
        lessons: List<String> = emptyList(),
        allowSplit: Boolean = false,
        base64Images: List<String> = emptyList(),
    ): List<Note> {
        val stablePrefix = buildString {
            append("You are the organizer inside a quick-capture note app. The user dictates, types, or snaps a photo of a raw thought; ")
            append("you clean it up and sort it. Voice transcripts can contain misheard words — infer the intended word from context. ")
            append("If photos are attached, read all useful text, dates, items or details from them. ")
            append("Write in the user's voice (first person if they used it). Keep it concise.")
            if (allowSplit) {
                append("\n\nThe user often brain-dumps several things at once. Split the input into separate notes ONLY when it clearly ")
                append("holds separate thoughts that each stand on their own and belong in different places, e.g. a reminder to call someone, ")
                append("an app idea and a shopping item. Keep it as ONE note when it is one thought with details, one list (shopping list, steps, ")
                append("packing list), or several points about the same project, person or plan. When in doubt, keep one note. At most 8 notes, ")
                append("in the order they were said. Every word of the input must end up in exactly one note's 'source'.")
            }
            append("\n\nThe user's existing folders")
            if (folders.isEmpty()) append(": (none yet)")
            else {
                append(" (with their newest notes as examples):\n")
                folders.forEach { f ->
                    append("- ").append(f.name).append(" (").append(f.count).append(" notes)")
                    if (f.examples.isNotEmpty()) append(": ").append(f.examples.joinToString("; ") { "\"$it\"" })
                    append("\n")
                }
            }
            if (lessons.isNotEmpty()) {
                append("\nThe user moved these notes by hand, so file similar notes the same way:\n")
                lessons.forEach { append("- ").append(it).append("\n") }
            }
            if (tags.isNotEmpty()) append("\nTags already in use (reuse them): ").append(tags.joinToString(", ")).append("\n")
            if (linkCandidates.isNotEmpty()) {
                append("\nThe user's existing notes (for 'related' and optional 'append_to' only; never copy their content into a new note):\n")
                linkCandidates.forEachIndexed { i, c ->
                    append(i + 1).append(". ").append(c.displayTitle.take(80))
                    val gist = c.displayBody.replace(Regex("\\s+"), " ").take(70)
                    if (gist.isNotBlank() && !gist.startsWith(c.displayTitle.take(20))) append(" — ").append(gist)
                    append("\n")
                }
            }
        }
        val dynamicSuffix = buildString {
            append(nowLine())
            if (!upcomingEvents.isNullOrBlank()) {
                append("\n\nThe user's calendar for the next 7 days (for context, e.g. to resolve 'after my dentist appointment'):\n")
                append(upcomingEvents)
            }
        }
        val paramsBuilder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(if (allowSplit) 8000L else 4000L)
            .systemOfTextBlockParams(cachedSystemBlocks(stablePrefix, dynamicSuffix))

        if (base64Images.isEmpty()) {
            paramsBuilder.addUserMessage(note.rawText)
        } else {
            val blocks = buildList<ContentBlockParam> {
                base64Images.take(4).forEach { b64 ->
                    add(
                        ContentBlockParam.ofImage(
                            Base64ImageSource.builder()
                                .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                                .data(b64)
                                .build()
                        )
                    )
                }
                val caption = note.rawText.trim().ifBlank {
                    "Turn this image into a clean note. Extract any text, tasks, checklist items, dates or deadlines shown."
                }
                add(ContentBlockParam.ofText(caption))
            }
            paramsBuilder.addUserMessageOfContentBlockParams(blocks)
        }

        val params = paramsBuilder.build()
        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(if (allowSplit) splitSchema else noteSchema, effort)).build() })
        val names = folders.map { it.name }
        if (!allowSplit) return listOf(toNote(note, o, names, linkCandidates, allowAppend = true))
        val arr = o.optJSONArray("notes")
        val parts = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.take(8)
        if (parts.isEmpty()) throw OrganizerException("Claude's answer was empty. Tap Retry.")
        if (parts.size == 1) return listOf(toNote(note, parts[0], names, linkCandidates, allowAppend = true))
        // Each thought keeps its own words as its raw text, so a later Retry tidies only that thought.
        return parts.mapIndexed { i, p ->
            val source = p.optString("source").trim()
            val base = if (i == 0) note.copy(rawText = source.ifBlank { note.rawText })
            else Note(rawText = source.ifBlank { p.optString("body") }, createdAt = note.createdAt - i, noDate = note.noDate)
            toNote(base, p, names, linkCandidates, allowAppend = false)
        }
    }

    /** Reads one note's fields from Claude's answer onto [note]. */
    private fun toNote(note: Note, o: JSONObject, folders: List<String>, linkCandidates: List<Note>, allowAppend: Boolean = false): Note {
        val dueDate = o.optString("due_date").trim().ifBlank { null }
        val dueTime = o.optString("due_time").trim().ifBlank { null }
        val duration = o.optInt("duration_minutes", 0).takeIf { it > 0 }
        val repeatRaw = o.optString("repeat").trim()
        val repeat = Repeat.entries.firstOrNull { it.name.equals(repeatRaw, ignoreCase = true) }?.name
        val tagsArr = o.optJSONArray("tags")
        val tags = if (tagsArr == null) emptyList() else (0 until tagsArr.length()).map { tagsArr.getString(it).trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        val wantsCal = o.optBoolean("add_to_calendar") && dueDate != null
        val relatedArr = o.optJSONArray("related")
        val links = if (relatedArr == null) emptyList() else (0 until relatedArr.length())
            .mapNotNull { linkCandidates.getOrNull(relatedArr.optInt(it, 0) - 1)?.id }.distinct().take(4)
        val folderRaw = cleanFolderName(o.optString("folder"))
        val suggested = folders.firstOrNull { it.equals(folderRaw, ignoreCase = true) } ?: folderRaw.ifEmpty { null }
        val appendIdx = if (allowAppend) o.optInt("append_to", 0) else 0
        val appendTarget = if (appendIdx > 0) linkCandidates.getOrNull(appendIdx - 1)?.takeIf { !it.done && !it.inTrash }?.id else null
        val appendItemsArr = if (appendTarget != null) o.optJSONArray("append_items") else null
        val appendItems = if (appendItemsArr == null) emptyList() else (0 until appendItemsArr.length())
            .map { appendItemsArr.optString(it).trim().trimStart('-', '•', ' ') }
            .filter { it.isNotEmpty() }
            .distinct()
        return note.copy(
            title = o.optString("title"),
            body = o.optString("body"),
            priority = when (o.optString("priority")) { "high" -> Priority.HIGH; "low" -> Priority.LOW; else -> Priority.MEDIUM },
            category = o.optString("category", "note"),
            dueDate = dueDate, dueTime = dueTime, durationMinutes = duration,
            repeat = note.repeat ?: repeat,
            tags = tags, wantsCalendar = wantsCal,
            state = ProcessState.PROCESSED, error = null,
            suggestedFolder = suggested,
            links = (note.links + links).distinct(),
            appendTargetId = if (appendItems.isNotEmpty()) appendTarget else null,
            appendItems = if (appendTarget != null) appendItems else emptyList(),
        )
    }

    /**
     * The weekly folder tidy: spots folders that mean the same thing or overlap so much they
     * should be one. Nothing moves here; the caller shows the suggestions for the user to accept.
     */
    fun suggestFolderMerges(folders: List<FolderInfo>): List<FolderMerge> {
        val item = objectSchema(mapOf(
            "into" to mapOf("type" to "string", "description" to "The existing folder to keep (exact name). Usually the clearer name or the one with more notes."),
            "from" to mapOf("type" to "array", "items" to mapOf("type" to "string"), "description" to "Existing folders (exact names) whose notes should move into 'into'."),
            "why" to mapOf("type" to "string", "description" to "One short plain sentence, under 12 words, on why these belong together."),
        ))
        val schema = format(objectSchema(mapOf(
            "merges" to mapOf("type" to "array", "items" to item, "description" to "Empty when the folders are already tidy."),
        )))
        val listing = folders.joinToString("\n") { f ->
            "- ${f.name} (${f.count} notes)" + if (f.examples.isEmpty()) "" else ": " + f.examples.joinToString("; ") { "\"$it\"" }
        }
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(3000L)
            .system(
                "You keep a person's note folders tidy. Find folders that are duplicates or near-duplicates (e.g. 'Work' and " +
                    "'Job Stuff', 'Recipes' and 'Cooking'), or a tiny folder that clearly belongs inside a bigger one on the same topic. " +
                    "Suggest merging only those. Do not merge folders that are merely loosely related, and suggest nothing when the " +
                    "folders are already distinct. Use exact folder names from the list."
            )
            .addUserMessage("Folders, with a few of their newest notes:\n$listing")
            .build()
        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(schema, effort)).build() })
        val arr = o.optJSONArray("merges") ?: return emptyList()
        val raw = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { m ->
            val from = m.optJSONArray("from")
            FolderMerge(
                into = m.optString("into"),
                from = if (from == null) emptyList() else (0 until from.length()).map { from.optString(it) },
                why = m.optString("why"),
            )
        }
        return Filing.validMerges(raw, folders.map { it.name })
    }

    /** What "Add to this idea" decided: fold the new words into the note, or keep them as their own note. */
    data class Addition(val separate: Boolean, val title: String, val body: String, val dueDate: String?, val dueTime: String?)

    /**
     * "Add to this idea": the user said or typed something more about an existing note. Claude either
     * rewrites the note with the addition folded in, or says it deserves its own (linked) note.
     */
    fun addTo(note: Note, addition: String): Addition {
        fun str(desc: String) = mapOf("type" to "string", "description" to desc)
        val properties = linkedMapOf<String, Any>(
            "action" to mapOf("type" to "string", "enum" to listOf("merge", "new"),
                "description" to "merge = the addition is more detail, a correction, an update or a next step of the same thing, so it belongs inside the existing note. new = it is a separate task or idea that deserves its own note (it will be linked to the existing one)."),
            "title" to str("For merge: the note's title, changed only if the addition changes what the note is about. For new: empty string."),
            "body" to str("For merge: the full updated note with the addition folded in where it belongs. Keep every concrete detail from both, fix transcription errors, use short paragraphs or '- ' bullet lines, and keep every '- [x]' mark exactly as it is. Do not invent facts. For new: empty string."),
            "due_date" to str("For merge: YYYY-MM-DD only if the addition sets or changes the date, else empty string. For new: empty string."),
            "due_time" to str("For merge: 24h HH:mm only if the addition sets or changes the time, else empty string. For new: empty string."),
        )
        val schema = JsonOutputFormat.builder().schema(
            JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(properties))
                .putAdditionalProperty("required", JsonValue.from(properties.keys.toList()))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build()
        ).build()
        val due = listOfNotNull(note.dueDate, note.dueTime).joinToString(" ")
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(
                "You are the organizer inside a quick-capture note app. The user opened one of their notes and dictated or typed " +
                    "something to add to it. Voice transcripts can contain misheard words; infer the intended word from context. " +
                    "Decide whether the addition belongs inside the note or is its own note. When in doubt, merge. " +
                    "Write in the user's voice and keep it concise.\n" + nowLine()
            )
            .addUserMessage(
                "Existing note\nTitle: ${note.displayTitle}\n" + (if (due.isNotBlank()) "Due: $due\n" else "") +
                    "Text:\n${note.displayBody}\n\nAddition:\n$addition"
            )
            .build()
        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(schema, effort)).build() })
        return Addition(
            separate = o.optString("action") == "new",
            title = o.optString("title").trim(),
            body = o.optString("body").trim(),
            dueDate = o.optString("due_date").trim().ifBlank { null },
            dueTime = o.optString("due_time").trim().ifBlank { null },
        )
    }

    /**
     * "Break it down": a few small, concrete first steps for one note. Only ever run when the
     * user taps the button for it.
     */
    fun breakDown(note: Note): List<String> {
        val properties = linkedMapOf<String, Any>(
            "steps" to mapOf(
                "type" to "array", "items" to mapOf("type" to "string"),
                "description" to "3 to 6 small, concrete steps in the order to do them. Each starts with a verb, is under 9 words, and can be done in one sitting. The first one should take about two minutes, so starting is easy. No numbering.",
            ),
        )
        val schema = JsonOutputFormat.builder().schema(
            JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(properties))
                .putAdditionalProperty("required", JsonValue.from(listOf("steps")))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build()
        ).build()
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(1000L)
            .system(
                "You help someone with ADHD get started on a task that feels too big. Break the task into a few small, " +
                    "concrete steps. Use only what the note says; do not invent details, names or deadlines. " +
                    "If the note already lists steps, do not repeat them: give the steps that are missing, or smaller first steps."
            )
            .addUserMessage("Task: ${note.displayTitle}\n\n${note.displayBody}")
            .build()
        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(schema, effort)).build() })
        val arr = o.optJSONArray("steps") ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it).trim().trimStart('-', '•', ' ') }.filter { it.isNotEmpty() }.take(8)
    }

    /** "Plan my day": combine today's calendar with open notes into a short briefing. */
    fun planDay(todayEvents: String, openNotes: List<Note>): String {
        val notesText = openNotes.take(60).joinToString("\n") { n ->
            val due = listOfNotNull(n.dueDate, n.dueTime).joinToString(" ")
            "- [${n.priority.name.lowercase()}] ${n.displayTitle}${if (due.isNotBlank()) " (due $due)" else ""}"
        }.ifBlank { "(none)" }
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(
                "You write a short, practical daily briefing for the user of a note-taking app. " +
                    "Plain text only, no markdown headings or bold. Use short '- ' bullet lines. " +
                    "Sections in this order, each starting with a plain label line: 'Today's schedule', 'Focus on', 'If you have time', 'Heads up' (overdue or soon-due items; omit if none). " +
                    "Suggest when to do the top tasks around the calendar. Keep it under 200 words.\n" + nowLine()
            )
            .addUserMessage("Today's calendar:\n$todayEvents\n\nOpen notes and tasks:\n$notesText")
            .build()
        return call { effort -> params.toBuilder().outputConfig(outputConfig(null, effort)).build() }.trim()
    }
    /**
     * The one "organize" AI feature: groups notes into folders, reusing existing folders where they
     * fit and inventing new ones where they don't. Returns folder name -> note ids. Nothing is
     * changed here; the caller shows the plan and applies it only if the user agrees.
     */
    fun organizeFolders(notes: List<Note>, existingFolders: List<String>): Map<String, List<String>> {
        val schema = JsonOutputFormat.builder().schema(
            JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(mapOf(
                    "folders" to mapOf(
                        "type" to "array",
                        "items" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "name" to mapOf("type" to "string", "description" to "Folder name: 1-3 words, Title Case. Reuse an existing folder's exact name when it fits."),
                                "notes" to mapOf("type" to "array", "items" to mapOf("type" to "integer"), "description" to "Numbers of the notes that belong in this folder."),
                            ),
                            "required" to listOf("name", "notes"),
                            "additionalProperties" to false,
                        ),
                    ),
                )))
                .putAdditionalProperty("required", JsonValue.from(listOf("folders")))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build()
        ).build()

        val list = notes.take(150)
        val listing = list.mapIndexed { i, n ->
            val body = n.displayBody.replace(Regex("\\s+"), " ").take(220)
            val tags = if (n.tags.isEmpty()) "" else " [tags: ${n.tags.joinToString(", ")}]"
            "${i + 1}. ${n.displayTitle} — $body (${n.category})$tags"
        }.joinToString("\n")
        val existing = if (existingFolders.isEmpty()) "(none yet)" else existingFolders.joinToString(", ")

        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(8000L)
            .system(
                "You organize a person's notes and ideas into folders, like a tidy filing system. " +
                    "Group notes by topic or project. Reuse an existing folder (exact same name) whenever a note fits it; " +
                    "otherwise create a new, short, specific folder name. Avoid vague names like 'Misc', 'Other' or 'General' " +
                    "unless nothing else fits. Prefer a handful of meaningful folders over one folder per note, " +
                    "but don't force unrelated notes together. Put every note number in exactly one folder."
            )
            .addUserMessage("Existing folders: $existing\n\nNotes:\n$listing")
            .build()

        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(schema, effort)).build() })
        val arr = o.optJSONArray("folders") ?: throw OrganizerException("Claude didn't return any folders.")
        val result = linkedMapOf<String, MutableList<String>>()
        val used = mutableSetOf<Int>()
        for (i in 0 until arr.length()) {
            val f = arr.getJSONObject(i)
            val raw = cleanFolderName(f.optString("name"))
            if (raw.isEmpty()) continue
            // Snap to an existing folder's spelling if Claude changed the case.
            val name = existingFolders.firstOrNull { it.equals(raw, ignoreCase = true) } ?: raw
            val nums = f.optJSONArray("notes") ?: continue
            for (j in 0 until nums.length()) {
                val k = nums.optInt(j, -1) - 1
                if (k in list.indices && used.add(k)) result.getOrPut(name) { mutableListOf() }.add(list[k].id)
            }
        }
        return result.filterValues { it.isNotEmpty() }
    }

    /** Natural-language answer to a question about the user's notes, with the matching note ids. */
    data class AskAnswer(val answer: String, val noteIds: List<String>)

    /**
     * "Ask my notes": answers a question using only the user's own notes and cites which notes
     * the answer came from.
     */
    fun askNotes(question: String, notes: List<Note>): AskAnswer {
        val list = notes.sortedByDescending { it.createdAt }.take(120)
        if (list.isEmpty()) return AskAnswer("You don't have any notes yet.", emptyList())
        val schema = format(objectSchema(mapOf(
            "answer" to mapOf("type" to "string", "description" to "Short, direct plain-text answer (1-3 sentences) based ONLY on the notes. If nothing in the notes answers the question, say so plainly."),
            "sources" to mapOf("type" to "array", "items" to mapOf("type" to "integer"), "description" to "1-based numbers of the notes that support this answer (at most 5). Empty if none matched."),
        )))
        val catalog = list.mapIndexed { i, n ->
            val meta = listOfNotNull(
                n.folder?.let { "[$it]" },
                n.dueDate?.let { "due $it" },
                if (n.done) "done" else null,
                n.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
            ).joinToString(" ")
            val body = n.displayBody.replace(Regex("\\s+"), " ").take(240)
            "${i + 1}. ${n.displayTitle}" + (if (meta.isNotEmpty()) " ($meta)" else "") + (if (body.isNotBlank()) " — $body" else "")
        }.joinToString("\n")
        val stable = "You answer questions strictly from the user's personal notes. Be concise and direct. Never invent facts not in the notes.\n\nNotes:\n$catalog"
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(1000L)
            .systemOfTextBlockParams(cachedSystemBlocks(stable, nowLine()))
            .addUserMessage(question.trim())
            .build()
        val o = JSONObject(call { effort -> params.toBuilder().outputConfig(outputConfig(schema, effort)).build() })
        val ans = o.optString("answer").trim().ifBlank { "I couldn't find an answer in your notes." }
        val srcArr = o.optJSONArray("sources")
        val ids = if (srcArr == null) emptyList() else (0 until srcArr.length())
            .mapNotNull { list.getOrNull(srcArr.optInt(it, 0) - 1)?.id }
            .distinct()
            .take(5)
        return AskAnswer(ans, ids)
    }
}

/** The human-readable "message" inside an API error body, e.g. "Your credit balance is too low…". */
internal fun apiMessage(e: Exception): String? {
    // A regex rather than a JSON parser, so it also works on cut-off bodies.
    val raw = e.message ?: return null
    val m = Regex(""""message"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(raw) ?: return null
    return m.groupValues[1].replace("\\n", " ").replace("\\\"", "\"").replace("\\\\", "\\").trim().ifBlank { null }
}

/** Turns an API failure into one short sentence a person can act on. Never shows raw JSON. */
internal fun friendlyError(status: Int, apiMessage: String?, model: String): String {
    val m = apiMessage.orEmpty().lowercase()
    return when {
        "credit balance" in m || "billing" in m -> "Your Anthropic account is out of credits. Add credits at console.anthropic.com, then tap Retry."
        status == 404 || ("model" in m && ("not found" in m || "invalid" in m || "does not exist" in m)) ->
            "The model \"$model\" isn't available. Pick another under Claude connection in Settings."
        status == 403 -> "This API key isn't allowed to use Claude. Check it in Settings."
        status == 413 -> "This note is too long for Claude to organize."
        status == 529 || status >= 500 -> "Claude is having trouble right now. Tap Retry in a bit."
        apiMessage != null -> "Claude couldn't organize this: " + apiMessage.substringBefore('\n').take(140)
        else -> "Claude couldn't organize this note (error $status). Tap Retry."
    }
}

/** For errors saved by older versions, which stored the raw API response. */
fun readableError(stored: String?): String? = when {
    stored == null -> null
    '{' in stored -> {
        val status = Regex("""\b(\d{3})\b""").find(stored)?.value?.toIntOrNull() ?: 400
        friendlyError(status, apiMessage(Exception(stored)), Prefs.DEFAULT_MODEL)
    }
    else -> stored
}
