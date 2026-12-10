package com.quicknote.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * Finds a date and a time in plain words ("call mum tomorrow at 5", "dentist fri 9:30am") right on
 * the phone, with no network and no AI. The capture bar uses it to show what was understood while
 * you are still typing, and a note saved that way has its date straight away.
 */
object DateSpotter {
    /** What was found: the day, an optional time, and where in the text each was written. */
    data class Spotted(val date: LocalDate, val time: LocalTime?, val ranges: List<IntRange>) {
        val dueDate: String get() = date.toString()
        val dueTime: String? get() = time?.format(DateTimeFormatter.ofPattern("HH:mm"))

        /** "Tomorrow, 5:00 PM", "Friday", "Mar 3, 9:30 AM". */
        fun label(today: LocalDate = LocalDate.now(), twentyFourHour: Boolean = false): String {
            val day = when (date) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> if (date.isBefore(today.plusDays(7))) date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
                else date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE, MMM d" else "MMM d, yyyy"))
            }
            val t = time?.format(DateTimeFormatter.ofPattern(if (twentyFourHour) "HH:mm" else "h:mm a"))
            return if (t != null) "$day, $t" else day
        }
    }

    private val days = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )
    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private fun monthOf(word: String): Int? {
        val w = word.lowercase().trimEnd('.')
        if (w.length < 3) return null
        val i = months.indexOfFirst { it == w || (w.length == 3 && it.startsWith(w)) || (w == "sept" && it == "september") }
        return if (i >= 0) i + 1 else null
    }

    private val dayWords = days.keys.sortedByDescending { it.length }.joinToString("|")
    private val relative = Regex("""\b(day after tomorrow|tomorrow|tonight|today|this evening|this afternoon|this morning|next week|next month)\b""", RegexOption.IGNORE_CASE)
    private val weekday = Regex("""\b(?:(next|this|on)\s+)?($dayWords)\b""", RegexOption.IGNORE_CASE)
    private val inSome = Regex("""\bin\s+(\d{1,2}|a|an|one|two|three|four|five|six|seven)\s+(day|days|week|weeks)\b""", RegexOption.IGNORE_CASE)
    private val monthDay = Regex("""\b([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?\b""")
    private val dayMonth = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([A-Za-z]{3,9})\b""")
    private val clock = Regex("""\b(?:(at|by|@)\s*)?(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?(?![\w:])""", RegexOption.IGNORE_CASE)
    private val namedTime = Regex("""\b(?:at\s+)?(noon|midday|midnight)\b""", RegexOption.IGNORE_CASE)

    private fun count(word: String): Long = when (word.lowercase()) {
        "a", "an", "one" -> 1; "two" -> 2; "three" -> 3; "four" -> 4; "five" -> 5; "six" -> 6; "seven" -> 7
        else -> word.toLongOrNull() ?: 1
    }

    fun spot(text: String, today: LocalDate = LocalDate.now(), now: LocalTime = LocalTime.now()): Spotted? {
        if (text.isBlank() || text.length > 2000) return null
        var date: LocalDate? = null
        var time: LocalTime? = null
        val ranges = mutableListOf<IntRange>()

        relative.find(text)?.let { m ->
            when (m.value.lowercase()) {
                "day after tomorrow" -> date = today.plusDays(2)
                "tomorrow" -> date = today.plusDays(1)
                "today" -> date = today
                "tonight", "this evening" -> { date = today; time = LocalTime.of(20, 0) }
                "this afternoon" -> { date = today; time = LocalTime.of(15, 0) }
                "this morning" -> { date = today; time = LocalTime.of(9, 0) }
                "next week" -> date = today.plusWeeks(1)
                "next month" -> date = today.plusMonths(1)
            }
            ranges += m.range
        }
        if (date == null) inSome.find(text)?.let { m ->
            val n = count(m.groupValues[1])
            date = if (m.groupValues[2].lowercase().startsWith("week")) today.plusWeeks(n) else today.plusDays(n)
            ranges += m.range
        }
        if (date == null) weekday.find(text)?.let { m ->
            val d = days[m.groupValues[2].lowercase()] ?: return@let
            // A bare three-letter word ("sun", "sat", "wed") is too often not a day; ask for a hint.
            val lead = m.groupValues[1].lowercase()
            val word = m.groupValues[2]
            if (word.length <= 3 && lead.isEmpty() && word.lowercase() in setOf("sun", "sat", "mon", "wed")) return@let
            var next = today.with(TemporalAdjusters.next(d))
            // "next friday" said on a Monday means the Friday after this one.
            if (lead == "next" && d.value > today.dayOfWeek.value) next = next.plusWeeks(1)
            date = next
            ranges += m.range
        }
        if (date == null) {
            val found = monthDay.findAll(text).firstNotNullOfOrNull { m ->
                val mo = monthOf(m.groupValues[1]) ?: return@firstNotNullOfOrNull null
                // "may 3" is a date; "may" alone is caught by needing the number.
                val day = m.groupValues[2].toInt()
                resolve(today, mo, day)?.let { it to m.range }
            } ?: dayMonth.findAll(text).firstNotNullOfOrNull { m ->
                val mo = monthOf(m.groupValues[2]) ?: return@firstNotNullOfOrNull null
                resolve(today, mo, m.groupValues[1].toInt())?.let { it to m.range }
            }
            found?.let { date = it.first; ranges += it.second }
        }

        if (time == null) namedTime.find(text)?.let { m ->
            time = if (m.groupValues[1].lowercase() == "midnight") LocalTime.of(23, 59) else LocalTime.NOON
            ranges += m.range
        }
        if (time == null) {
            for (m in clock.findAll(text)) {
                if (ranges.any { it.first <= m.range.last && m.range.first <= it.last }) continue
                val lead = m.groupValues[1]
                val minutes = m.groupValues[3]
                val half = m.groupValues[4].lowercase().replace(".", "")
                // A bare number ("buy 2 apples") is not a time: it needs "at", minutes or am/pm.
                if (lead.isEmpty() && minutes.isEmpty() && half.isEmpty()) continue
                var h = m.groupValues[2].toInt()
                val min = minutes.toIntOrNull() ?: 0
                if (h > 23 || min > 59) continue
                if (half.isNotEmpty() && (h == 0 || h > 12)) continue
                when {
                    half == "pm" && h < 12 -> h += 12
                    half == "am" && h == 12 -> h = 0
                    // "at 5" with nothing else almost always means the afternoon.
                    half.isEmpty() && minutes.isEmpty() && h in 1..7 -> h += 12
                }
                time = LocalTime.of(h, min)
                ranges += m.range
                break
            }
        }

        val t = time
        var d = date
        if (d == null && t != null) d = if (t.isAfter(now)) today else today.plusDays(1) // "at 5" with no day: the next 5 o'clock
        if (d == null) return null
        return Spotted(d, t, ranges.sortedBy { it.first })
    }

    /** The next time this month and day comes around; null for dates that don't exist. */
    private fun resolve(today: LocalDate, month: Int, day: Int): LocalDate? {
        if (day !in 1..31) return null
        val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
        return when {
            thisYear != null && !thisYear.isBefore(today) -> thisYear
            else -> runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull()
        }
    }
}
