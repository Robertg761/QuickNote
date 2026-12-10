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
    private val monthDay = Regex("""\b([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?\b(?!\s*(?:times|%|x\b|[:./]\d))""")
    private val dayMonth = Regex("""(?<![\w.,:/$€£])(\d{1,2})(st|nd|rd|th)?\s+(of\s+)?([A-Za-z]{3,9})\b""")
    // Not after a currency sign, a digit, or inside a decimal, fraction or reference ("$3.50", "1.25", "3/4", "John 3:16").
    private val clock = Regex("""(?<![\w.,:/$€£])(?:(at|by|before|around)\s+)?(\d{1,2})(?:([:.])(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?(?![\w:%/]|\.\d)""", RegexOption.IGNORE_CASE)
    private val namedTime = Regex("""\b(?:at|by|before|around)\s+(noon|midday|midnight)\b""", RegexOption.IGNORE_CASE)
    /** What may follow a bare "at 5": the end, punctuation, or a word about when. Not "at 3 locations". */
    private val afterBareHour = Regex("""^\s*(?:$|[.,;!?)]|(?:on|this|next|today|tomorrow|tonight|sharp|for|to|with|and|$dayWords)\b)""", RegexOption.IGNORE_CASE)
    private val ambiguousDays = setOf("sun", "sat", "mon", "wed")

    private fun count(word: String): Long = when (word.lowercase()) {
        "a", "an", "one" -> 1; "two" -> 2; "three" -> 3; "four" -> 4; "five" -> 5; "six" -> 6; "seven" -> 7
        else -> word.toLongOrNull() ?: 1
    }

    fun spot(text: String, today: LocalDate = LocalDate.now(), now: LocalTime = LocalTime.now()): Spotted? {
        if (text.isBlank() || text.length > 2000) return null
        var date: LocalDate? = null
        var time: LocalTime? = null
        /** The time only came from a word like "tonight"; a real clock time replaces it. */
        var looseTime = false
        /** "pm" or "am" implied by a word like "tonight" or "this morning". */
        var half = ""
        val ranges = mutableListOf<IntRange>()

        val wd = weekday.findAll(text).firstOrNull { m ->
            val word = m.groupValues[2].lowercase()
            // A bare three-letter word ("sun", "sat", "wed") is too often not a day; it needs "on", "this" or "next".
            !(m.groupValues[1].isEmpty() && word in ambiguousDays)
        }

        relative.find(text)?.let { m ->
            when (m.value.lowercase()) {
                "day after tomorrow" -> date = today.plusDays(2)
                "tomorrow" -> date = today.plusDays(1)
                "today" -> date = today
                "tonight", "this evening" -> { date = today; time = LocalTime.of(20, 0); looseTime = true; half = "pm" }
                "this afternoon" -> { date = today; time = LocalTime.of(15, 0); looseTime = true; half = "pm" }
                "this morning" -> { date = today; time = LocalTime.of(9, 0); looseTime = true; half = "am" }
                "next week" -> {
                    // "friday next week" means that Friday, not seven days from now.
                    val d = wd?.let { days[it.groupValues[2].lowercase()] }
                    date = if (d != null) today.plusWeeks(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(d))
                    else today.plusWeeks(1)
                    if (d != null) ranges += wd!!.range
                }
                "next month" -> date = today.plusMonths(1)
            }
            ranges += m.range
        }
        if (date == null) inSome.find(text)?.let { m ->
            val n = count(m.groupValues[1])
            date = if (m.groupValues[2].lowercase().startsWith("week")) today.plusWeeks(n) else today.plusDays(n)
            ranges += m.range
        }
        if (date == null && wd != null) {
            val d = days.getValue(wd.groupValues[2].lowercase())
            val lead = wd.groupValues[1].lowercase()
            var next = today.with(if (lead == "this") TemporalAdjusters.nextOrSame(d) else TemporalAdjusters.next(d))
            // "next friday" said on a Monday means the Friday after this one.
            if (lead == "next" && d.value > today.dayOfWeek.value) next = next.plusWeeks(1)
            date = next
            ranges += wd.range
        }
        if (date == null) {
            val found = monthDay.findAll(text).firstNotNullOfOrNull { m ->
                val mo = monthOf(m.groupValues[1]) ?: return@firstNotNullOfOrNull null
                resolve(today, mo, m.groupValues[2].toInt())?.let { it to m.range }
            } ?: dayMonth.findAll(text).firstNotNullOfOrNull { m ->
                val word = m.groupValues[4]
                val mo = monthOf(word) ?: return@firstNotNullOfOrNull null
                // "3 may be enough" is not the third of May: "may" after a number needs "3rd" or "of".
                if (word.lowercase() == "may" && m.groupValues[2].isEmpty() && m.groupValues[3].isEmpty()) return@firstNotNullOfOrNull null
                resolve(today, mo, m.groupValues[1].toInt())?.let { it to m.range }
            }
            found?.let { date = it.first; ranges += it.second }
        }

        var clockTime: LocalTime? = null
        namedTime.find(text)?.let { m ->
            clockTime = if (m.groupValues[1].lowercase() == "midnight") LocalTime.of(23, 59) else LocalTime.NOON
            ranges += m.range
        }
        if (clockTime == null) {
            for (m in clock.findAll(text)) {
                if (ranges.any { it.first <= m.range.last && m.range.first <= it.last }) continue
                val lead = m.groupValues[1]
                val sep = m.groupValues[3]
                val minutes = m.groupValues[4]
                val said = m.groupValues[5].lowercase().replace(".", "")
                // A bare number ("buy 2 apples") is not a time: it needs "at", minutes or am/pm.
                if (lead.isEmpty() && minutes.isEmpty() && said.isEmpty()) continue
                // "12.50" is a price unless it says am/pm or follows "at".
                if (sep == "." && said.isEmpty() && lead.isEmpty()) continue
                // "3:16" with no day, no "at" and no am/pm is as likely a score or a verse as a time.
                if (lead.isEmpty() && said.isEmpty() && date == null) continue
                if (lead.isNotEmpty() && minutes.isEmpty() && said.isEmpty() && !afterBareHour.containsMatchIn(text.substring(m.range.last + 1))) continue
                var h = m.groupValues[2].toInt()
                val min = minutes.toIntOrNull() ?: 0
                if (h > 23 || min > 59) continue
                if (said.isNotEmpty() && (h == 0 || h > 12)) continue
                val ampm = said.ifEmpty { if (h in 1..12) half else "" }
                when {
                    ampm == "pm" && h < 12 -> h += 12
                    ampm == "am" && h == 12 -> h = 0
                    ampm.isNotEmpty() -> Unit
                    h !in 1..11 -> Unit // already unambiguous (13:00, 0:30, 12:15)
                    // No day was given: the next time the clock shows that hour, morning or evening.
                    date == null || date == today -> { if (!LocalTime.of(h, min).isAfter(now) && LocalTime.of(h + 12, min).isAfter(now)) h += 12 else if (!LocalTime.of(h, min).isAfter(now) && h <= 7) h += 12 }
                    // "tomorrow at 5" almost always means the afternoon; "tomorrow at 9" the morning.
                    h in 1..7 -> h += 12
                }
                clockTime = LocalTime.of(h, min)
                ranges += m.range
                break
            }
        }
        if (clockTime != null) { time = clockTime; looseTime = false }
        // "this morning I had an idea", typed in the afternoon, is a story and not a deadline.
        if (looseTime && time?.isAfter(now) != true) return null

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
