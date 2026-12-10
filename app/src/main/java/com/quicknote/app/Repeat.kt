package com.quicknote.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** How often a note comes back after it is ticked off. */
enum class Repeat(val label: String, val short: String) {
    DAILY("Every day", "Daily"),
    WEEKDAYS("Every weekday", "Weekdays"),
    WEEKLY("Every week", "Weekly"),
    MONTHLY("Every month", "Monthly"),
}

object Repeats {
    fun of(n: Note): Repeat? = n.repeat?.let { r -> runCatching { Repeat.valueOf(r) }.getOrNull() }

    private fun step(d: LocalDate, r: Repeat): LocalDate = when (r) {
        Repeat.DAILY -> d.plusDays(1)
        Repeat.WEEKDAYS -> {
            var n = d.plusDays(1)
            while (n.dayOfWeek == DayOfWeek.SATURDAY || n.dayOfWeek == DayOfWeek.SUNDAY) n = n.plusDays(1)
            n
        }
        Repeat.WEEKLY -> d.plusWeeks(1)
        Repeat.MONTHLY -> d.plusMonths(1)
    }

    /** The next day this comes round: at least one step on from [from], and after [today]. */
    fun next(from: LocalDate, r: Repeat, today: LocalDate): LocalDate {
        var d = step(from, r)
        var guard = 0
        while (!d.isAfter(today) && guard++ < 5000) d = step(d, r)
        return d
    }

    /**
     * Ticking off a repeating note. Returns the note moved on to its next day (still open, list
     * boxes unticked, reminder moved by the same number of days) and a finished copy of this round
     * that stays in Done. Null when the note doesn't repeat.
     */
    fun roll(n: Note, now: Long = System.currentTimeMillis(), today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Pair<Note, Note>? {
        val r = of(n) ?: return null
        val base = n.dueLocalDate ?: n.reminderAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: today
        val next = next(base, r, today)
        val days = ChronoUnit.DAYS.between(base, next)
        val reminder = n.reminderAt?.let {
            val at = Instant.ofEpochMilli(it).atZone(zone)
            // A reminder on or before the due day keeps its distance from it. One that was snoozed
            // past the due day goes back onto the next day at the same time, so it can't drift.
            if (!at.toLocalDate().isAfter(base)) at.plusDays(days).toInstant().toEpochMilli()
            else next.atTime(at.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
        }
        val body = n.displayBody
        val moved = n.copy(
            dueDate = next.toString(), reminderAt = reminder, done = false, doneAt = null,
            pinned = false, inShade = false, calendarEventId = null,
            body = if (Checklist.isList(body)) Checklist.untickAll(body) else n.body,
        )
        val finished = n.copy(
            id = UUID.randomUUID().toString(), done = true, doneAt = now, repeat = null,
            reminderAt = null, reminderAuto = false, pinned = false, inShade = false, photos = emptyList(),
        )
        return moved to finished
    }
}
