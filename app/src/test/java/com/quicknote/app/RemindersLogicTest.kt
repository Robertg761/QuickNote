package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RemindersLogicTest {
    private val now: LocalDateTime = LocalDateTime.of(2026, 3, 10, 14, 0)
    private fun ms(dt: LocalDateTime) = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun note(date: String?, time: String? = null, category: String = "task", done: Boolean = false, reminderAt: Long? = null, title: String = "t") =
        Note(rawText = title, title = title, dueDate = date, dueTime = time, category = category, done = done, reminderAt = reminderAt)

    @Test fun timedTaskRemindsAtItsTime() =
        assertEquals(ms(LocalDateTime.of(2026, 3, 11, 10, 0)), NotesViewModel.autoReminderAt(note("2026-03-11", "10:00"), now))

    @Test fun eventRemindsFifteenMinutesEarly() =
        assertEquals(ms(LocalDateTime.of(2026, 3, 11, 9, 45)), NotesViewModel.autoReminderAt(note("2026-03-11", "10:00", "event"), now))

    @Test fun eventStartingVerySoonRemindsAtStart() =
        assertEquals(ms(LocalDateTime.of(2026, 3, 10, 14, 10)), NotesViewModel.autoReminderAt(note("2026-03-10", "14:10", "event"), now))

    @Test fun dateOnlyRemindsAtNine() =
        assertEquals(ms(LocalDateTime.of(2026, 3, 12, 9, 0)), NotesViewModel.autoReminderAt(note("2026-03-12"), now))

    @Test fun dateOnlyTodayAfterNineRemindsInAnHour() =
        assertEquals(ms(LocalDateTime.of(2026, 3, 10, 15, 0)), NotesViewModel.autoReminderAt(note("2026-03-10"), now))

    @Test fun pastOrUndatedGetsNoReminder() {
        assertNull(NotesViewModel.autoReminderAt(note("2026-03-09"), now))
        assertNull(NotesViewModel.autoReminderAt(note("2026-03-10", "09:00"), now))
        assertNull(NotesViewModel.autoReminderAt(note(null), now))
    }

    @Test fun lateMeansPastDueOrMissedReminder() {
        val t = ms(now)
        assertTrue(note("2026-03-10", "10:30").isLate(t))
        assertFalse(note("2026-03-10", "16:00").isLate(t))
        assertFalse(note("2026-03-10").isLate(t)) // no time: due by the end of the day
        assertTrue(note("2026-03-09").isLate(t))
        assertTrue(note(null, reminderAt = t - 1000).isLate(t))
        assertFalse(note("2026-03-09", done = true).isLate(t))
        assertFalse(note(null).isLate(t))
    }

    @Test fun morningSummaryListsTodayAndCountsOlder() {
        val today = LocalDate.of(2026, 3, 10)
        val notes = listOf(
            note("2026-03-10", "16:00", title = "Recap"), note("2026-03-10", "10:30", title = "Dentist"),
            note("2026-03-08", title = "Passport"), note("2026-03-10", done = true, title = "Done one"),
            note("2026-03-10", title = "Trashed").copy(deletedAt = 1L), note(null, title = "Idea"),
        )
        val s = Reminders.morningSummary(notes, today)
        assertNotNull(s)
        assertEquals("Today: 2 things", s!!.first)
        assertTrue(s.second[0].endsWith("Dentist"))
        assertTrue(s.second[1].endsWith("Recap"))
        assertEquals("1 waiting from before", s.second[2])
        assertNull(Reminders.morningSummary(listOf(note(null), note("2026-03-11")), today))
    }
}
