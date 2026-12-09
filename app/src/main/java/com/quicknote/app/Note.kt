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
) {
    val displayTitle: String get() = title.ifBlank { rawText.lineSequence().first().take(80) }
    val displayBody: String get() = body.ifBlank { rawText }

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
    }

    val inTrash: Boolean get() = deletedAt != null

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
        fun fromJson(o: JSONObject): Note {
            fun optStr(k: String) = if (o.isNull(k)) null else o.optString(k).ifBlank { null }
            val tagArr = o.optJSONArray("tags") ?: JSONArray()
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
                deletedAt = if (o.isNull("deletedAt") || !o.has("deletedAt")) null else o.optLong("deletedAt"),
            )
        }
    }
}

/** Notes with a time first (earliest first), then the ones without. */
val byDueTime: Comparator<Note> = Comparator { a, b ->
    compareValues(a.dueLocalTime ?: LocalTime.MAX, b.dueLocalTime ?: LocalTime.MAX)
}
