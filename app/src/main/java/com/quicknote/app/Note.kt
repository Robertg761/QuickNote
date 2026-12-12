package com.quicknote.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

enum class Priority { HIGH, MEDIUM, LOW }
enum class ProcessState { PENDING, PROCESSED, FAILED }

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
    val rawText: String,
    val title: String = "",
    val body: String = "",
    val priority: Priority = Priority.MEDIUM,
    val category: String = "note",
    val dueDate: String? = null,   // yyyy-MM-dd
    val dueTime: String? = null,   // HH:mm
    val durationMinutes: Int? = null,
    val tags: List<String> = emptyList(),
    val wantsCalendar: Boolean = false,
    val calendarEventId: Long? = null,
    val done: Boolean = false,
    val state: ProcessState = ProcessState.PENDING,
    val error: String? = null,
    /** Folder name, or null when the note isn't filed. */
    val folder: String? = null,
    /** When to send a reminder notification (epoch millis), or null for none. */
    val reminderAt: Long? = null,
    /** Claude's folder pick from the last cleanup; not saved, only used right after processing. */
    val suggestedFolder: String? = null,
    /** When the note was moved to Trash (epoch millis), or null when it isn't in Trash. */
    val deletedAt: Long? = null,
    /** When the note was ticked off (epoch millis); powers the "done today" count. */
    val doneAt: Long? = null,
    /** When the weekly sweep last showed this note and it was kept. */
    val reviewedAt: Long? = null,
    /** Ids of related notes picked by the cleanup step. Links read both ways. */
    val links: List<String> = emptyList(),
    /** Kept at the top of Now until it is done or unpinned. */
    val pinned: Boolean = false,
    /** Also shown as a quiet, lasting notification while it is pinned. */
    val inShade: Boolean = false,
    /** The words were changed by hand. They are then shown exactly as left, and never re-tidied from the original. */
    val edited: Boolean = false,
    /** "Don't set a date" was tapped at capture, so no date is read into this note later either. */
    val noDate: Boolean = false,
    /** The reminder was set by the app from the note's date (so it may follow a corrected date). */
    val reminderAuto: Boolean = false,
    /** A [Repeat] name when the note comes back after being ticked off, or null. */
    val repeat: String? = null,
    /** File names of pictures attached to the note (see Photos). */
    val photos: List<String> = emptyList(),
    /** A split brain dump was undone: keep this note whole from now on. */
    val keepWhole: Boolean = false,
    /** Transient: existing note id that Claude suggests appending to instead of creating a new note. */
    val appendTargetId: String? = null,
    /** Transient: bullet items to append to [appendTargetId]. */
    val appendItems: List<String> = emptyList(),
) {
    val displayTitle: String get() = title.ifBlank {
        (if (edited) body else rawText).lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: "Untitled note"
    }
    val displayBody: String get() = if (edited) body else body.ifBlank { rawText }

    val dueLocalDate: LocalDate? get() = dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val dueLocalTime: LocalTime? get() = dueTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("createdAt", createdAt); put("rawText", rawText)
        put("title", title); put("body", body); put("priority", priority.name)
        put("category", category); put("dueDate", dueDate ?: JSONObject.NULL)
        put("dueTime", dueTime ?: JSONObject.NULL)
        put("durationMinutes", durationMinutes ?: JSONObject.NULL)
        put("tags", JSONArray(tags)); put("wantsCalendar", wantsCalendar)
        put("calendarEventId", calendarEventId ?: JSONObject.NULL)
        put("done", done); put("state", state.name); put("error", error ?: JSONObject.NULL)
        put("folder", folder ?: JSONObject.NULL)
        put("reminderAt", reminderAt ?: JSONObject.NULL)
        put("deletedAt", deletedAt ?: JSONObject.NULL)
        put("doneAt", doneAt ?: JSONObject.NULL)
        put("reviewedAt", reviewedAt ?: JSONObject.NULL)
        put("links", JSONArray(links))
        put("pinned", pinned); put("inShade", inShade)
        put("edited", edited); put("noDate", noDate); put("reminderAuto", reminderAuto)
        put("repeat", repeat ?: JSONObject.NULL)
        if (photos.isNotEmpty()) put("photos", JSONArray(photos))
        if (keepWhole) put("keepWhole", true)
    }

    val inTrash: Boolean get() = deletedAt != null

    /**
     * Something to do, as opposed to something to remember. Ideas, plain notes and journal
     * entries only count once they have a date or a reminder; they get no tick circle and stay
     * out of Now, so a thought worth keeping never turns into a chore.
     */
    val isAction: Boolean get() = category.lowercase() in ACTION_CATEGORIES || dueDate != null || reminderAt != null

    /** The moment this note is due: its date and time, or the end of its day when it has no time. */
    val dueAtMillis: Long? get() {
        val d = dueLocalDate ?: return null
        val t = dueLocalTime
        val dt = if (t != null) d.atTime(t) else d.plusDays(1).atStartOfDay()
        return dt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    /** Open, and either past its due moment or with a reminder that already went off. */
    fun isLate(now: Long = System.currentTimeMillis()): Boolean =
        !done && ((dueAtMillis?.let { it <= now } ?: false) || (reminderAt?.let { it <= now } ?: false))

    val hasUpcomingReminder: Boolean get() = reminderAt != null && reminderAt > System.currentTimeMillis()

    companion object {
        val ACTION_CATEGORIES = setOf("task", "event", "reminder", "shopping")

        fun fromJson(o: JSONObject): Note {
            fun optStr(k: String) = if (o.isNull(k)) null else o.optString(k).ifBlank { null }
            val tagArr = o.optJSONArray("tags") ?: JSONArray()
            val linkArr = o.optJSONArray("links") ?: JSONArray()
            fun optLong(k: String) = if (o.isNull(k) || !o.has(k)) null else o.optLong(k)
            return Note(
                id = o.getString("id"),
                createdAt = o.optLong("createdAt"),
                rawText = o.optString("rawText"),
                title = o.optString("title"),
                body = o.optString("body"),
                priority = runCatching { Priority.valueOf(o.optString("priority")) }.getOrDefault(Priority.MEDIUM),
                category = o.optString("category", "note"),
                dueDate = optStr("dueDate"),
                dueTime = optStr("dueTime"),
                durationMinutes = if (o.isNull("durationMinutes")) null else o.optInt("durationMinutes"),
                tags = (0 until tagArr.length()).map { tagArr.getString(it) },
                wantsCalendar = o.optBoolean("wantsCalendar"),
                calendarEventId = if (o.isNull("calendarEventId")) null else o.optLong("calendarEventId"),
                done = o.optBoolean("done"),
                state = runCatching { ProcessState.valueOf(o.optString("state")) }.getOrDefault(ProcessState.PENDING),
                error = optStr("error"),
                folder = optStr("folder"),
                reminderAt = if (o.isNull("reminderAt") || !o.has("reminderAt")) null else o.optLong("reminderAt"),
                deletedAt = optLong("deletedAt"),
                doneAt = optLong("doneAt"),
                reviewedAt = optLong("reviewedAt"),
                links = (0 until linkArr.length()).map { linkArr.getString(it) },
                pinned = o.optBoolean("pinned"),
                inShade = o.optBoolean("inShade"),
                edited = o.optBoolean("edited"),
                noDate = o.optBoolean("noDate"),
                reminderAuto = o.optBoolean("reminderAuto"),
                repeat = optStr("repeat"),
                photos = o.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                keepWhole = o.optBoolean("keepWhole"),
            )
        }
    }
}

/** Notes with a time first (earliest first), then the ones without. */
val byDueTime: Comparator<Note> = Comparator { a, b ->
    compareValues(a.dueLocalTime ?: LocalTime.MAX, b.dueLocalTime ?: LocalTime.MAX)
}
