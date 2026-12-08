package com.quicknote.app

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.errors.RateLimitException
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import org.json.JSONObject
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class OrganizerException(message: String) : Exception(message)

/**
 * The "agent under the hood": one Claude call per note that cleans up the text
 * and returns structured fields (priority, category, due date, calendar intent).
 */
class ClaudeOrganizer(apiKey: String, private val model: String) {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofSeconds(60))
        .build()

    private val noteSchema: JsonOutputFormat = run {
        fun str(desc: String) = mapOf("type" to "string", "description" to desc)
        val properties = linkedMapOf<String, Any>(
            "title" to str("Short, clear title, max ~8 words."),
            "body" to str("Cleaned-up, readable version of the note. Fix transcription errors, filler words and grammar; keep the user's meaning and every concrete detail. Use short paragraphs or '- ' bullet lines for lists/steps. Do not invent facts."),
            "priority" to mapOf("type" to "string", "enum" to listOf("high", "medium", "low"),
                "description" to "high = urgent, time-sensitive (within ~48h), important commitments or blockers; low = someday ideas, nice-to-haves; medium otherwise."),
            "category" to mapOf("type" to "string", "enum" to listOf("task", "event", "reminder", "idea", "note", "shopping", "journal")),
            "due_date" to str("Absolute date YYYY-MM-DD if the note implies one (resolve 'tomorrow', 'next Friday' etc. relative to the current date given), else empty string."),
            "due_time" to str("24h HH:mm if a specific time is implied, else empty string."),
            "duration_minutes" to mapOf("type" to "integer", "description" to "Expected event length in minutes if it is an event/appointment, else 0."),
            "add_to_calendar" to mapOf("type" to "boolean", "description" to "true only if this is an appointment, meeting, event, deadline or time-bound reminder that has a due_date."),
            "tags" to mapOf("type" to "array", "items" to mapOf("type" to "string"), "description" to "1-4 short lowercase topic tags."),
        )
        JsonOutputFormat.builder().schema(
            JsonOutputFormat.Schema.builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(properties))
                .putAdditionalProperty("required", JsonValue.from(properties.keys.toList()))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build()
        ).build()
    }

    private fun nowLine(): String {
        val now = ZonedDateTime.now()
        return "Current local date/time: ${now.format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm"))} (${now.zone.id})."
    }

    private fun call(params: MessageCreateParams): String {
        val response: Message = try {
            client.messages().create(params)
        } catch (e: UnauthorizedException) {
            throw OrganizerException("Invalid API key — check Settings.")
        } catch (e: RateLimitException) {
            throw OrganizerException("Rate limited by the API — will retry later.")
        } catch (e: AnthropicServiceException) {
            throw OrganizerException("API error ${e.statusCode()}: ${e.message}")
        } catch (e: AnthropicIoException) {
            throw OrganizerException("Network problem — will retry when online.")
        }
        val stop = response.stopReason().orElse(null)
        if (stop == StopReason.REFUSAL) throw OrganizerException("Claude declined to process this note.")
        if (stop == StopReason.MAX_TOKENS) throw OrganizerException("Response was cut off.")
        return response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
    }

    fun organize(note: Note, upcomingEvents: String?): Note {
        val system = buildString {
            append("You are the organizer inside a quick-capture note app. The user dictates or types a raw thought; ")
            append("you clean it up and sort it. Voice transcripts can contain misheard words — infer the intended word from context. ")
            append("Write in the user's voice (first person if they used it). Keep it concise.\n")
            append(nowLine())
            if (!upcomingEvents.isNullOrBlank()) {
                append("\n\nThe user's calendar for the next 7 days (for context, e.g. to resolve 'after my dentist appointment'):\n")
                append(upcomingEvents)
            }
        }
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(system)
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).format(noteSchema).build())
            .addUserMessage(note.rawText)
            .build()
        val o = JSONObject(call(params))
        val dueDate = o.optString("due_date").trim().ifBlank { null }
        val dueTime = o.optString("due_time").trim().ifBlank { null }
        val duration = o.optInt("duration_minutes", 0).takeIf { it > 0 }
        val tagsArr = o.optJSONArray("tags")
        val tags = if (tagsArr == null) emptyList() else (0 until tagsArr.length()).map { tagsArr.getString(it) }
        val wantsCal = o.optBoolean("add_to_calendar") && dueDate != null
        return note.copy(
                title = o.optString("title"),
                body = o.optString("body"),
                priority = when (o.optString("priority")) { "high" -> Priority.HIGH; "low" -> Priority.LOW; else -> Priority.MEDIUM },
                category = o.optString("category", "note"),
                dueDate = dueDate, dueTime = dueTime, durationMinutes = duration,
                tags = tags, wantsCalendar = wantsCal,
                state = ProcessState.PROCESSED, error = null,
            )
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
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            .addUserMessage("Today's calendar:\n$todayEvents\n\nOpen notes and tasks:\n$notesText")
            .build()
        return call(params).trim()
    }
}
