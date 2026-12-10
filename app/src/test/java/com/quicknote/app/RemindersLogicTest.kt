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

    @Test fun nowListIsShortAndPutsTodayFirst() {
        val t = ms(now)
        val today = now.toLocalDate()
        fun n(title: String, date: String? = null, time: String? = null, p: Priority = Priority.MEDIUM) =
            Note(rawText = title, title = title, dueDate = date, dueTime = time, priority = p, state = ProcessState.PROCESSED)
        val list = listOf(
            n("idea"), n("late", "2026-03-08"), n("high", p = Priority.HIGH), n("recap", "2026-03-10", "16:00"),
            n("someday", "2026-03-20"), n("untimed today", "2026-03-10"), Note(rawText = "just said"),
        )
        val picked = NotesViewModel.pickNow(list, t, today).map { it.displayTitle }
        assertEquals(listOf("just said", "recap", "untimed today", "late"), picked)
    }

    @Test fun pinnedNotesLeadNowWithoutUsingItsPlaces() {
        val t = ms(now)
        val today = now.toLocalDate()
        fun n(title: String, date: String? = null, pinned: Boolean = false, done: Boolean = false) =
            Note(rawText = title, title = title, dueDate = date, pinned = pinned, done = done, state = ProcessState.PROCESSED)
        val list = listOf(
            n("a", "2026-03-10"), n("b", "2026-03-10"), n("c", "2026-03-10"), n("d", "2026-03-10"),
            n("pinned idea", pinned = true), n("pinned but done", pinned = true, done = true),
        )
        val picked = NotesViewModel.pickNow(list, t, today).map { it.displayTitle }
        assertEquals("pinned idea", picked.first())
        assertEquals(1 + NotesViewModel.NOW_MAX, picked.size)
        assertFalse("pinned but done" in picked)
        // In the full list, pinned open notes come before everything else that is open.
        assertEquals("pinned idea", NotesViewModel.sorted(list).first().displayTitle)
    }

    @Test fun ideasAreNotToDosUntilTheyGetADate() {
        assertFalse(Note(rawText = "x", category = "idea").isAction)
        assertFalse(Note(rawText = "x").isAction) // a plain note
        assertFalse(Note(rawText = "x", category = "journal").isAction)
        assertTrue(Note(rawText = "x", category = "task").isAction)
        assertTrue(Note(rawText = "x", category = "shopping").isAction)
        assertTrue(Note(rawText = "x", category = "idea", dueDate = "2026-03-12").isAction)
        assertTrue(Note(rawText = "x", category = "note", reminderAt = 5L).isAction)
        // An important idea still stays out of Now: Now is for things to do.
        val t = ms(now)
        val idea = Note(rawText = "big idea", title = "big idea", category = "idea", priority = Priority.HIGH, state = ProcessState.PROCESSED)
        val task = Note(rawText = "big task", title = "big task", category = "task", priority = Priority.HIGH, state = ProcessState.PROCESSED)
        assertEquals(listOf("big task"), NotesViewModel.pickNow(listOf(idea, task), t, now.toLocalDate()).map { it.displayTitle })
    }

    @Test fun searchCanBeLimitedToOneFolder() {
        val home = Note(rawText = "x", folder = "Home")
        val work = Note(rawText = "y", folder = "Work")
        val f = SearchFilters(folder = "home")
        assertTrue(f.matches(home))
        assertFalse(f.matches(work))
        assertFalse(f.matches(Note(rawText = "z")))
        assertEquals(1, f.count)
    }

    @Test fun sweepFindsOldUndatedNotesOnly() {
        val t = ms(now)
        val day = 24L * 60 * 60 * 1000
        val old = Note(rawText = "old", createdAt = t - 20 * day)
        val kept = Note(rawText = "kept", createdAt = t - 40 * day, reviewedAt = t - 2 * day)
        val dated = Note(rawText = "dated", createdAt = t - 40 * day, dueDate = "2026-04-01")
        val fresh = Note(rawText = "fresh", createdAt = t - 3 * day)
        assertEquals(listOf("old"), NotesViewModel.sweepCandidates(listOf(old, kept, dated, fresh), t).map { it.rawText })
    }

    @Test fun notesLinkBySharedTagsAndWords() {
        fun n(id: String, title: String, tags: List<String> = emptyList(), links: List<String> = emptyList()) =
            Note(id = id, rawText = title, title = title, tags = tags, links = links, state = ProcessState.PROCESSED)
        val a = n("a", "Garden shed roof repair quote", listOf("house"))
        val b = n("b", "Buy timber for the garden shed roof")
        val c = n("c", "Dentist appointment")
        val d = n("d", "Paint the fence", listOf("house"))
        val e = n("e", "Birthday gift for Sam", links = listOf("c"))
        val links = NoteLinks(listOf(a, b, c, d, e))
        assertEquals(setOf("b", "d"), links.related(a).map { it.id }.toSet())
        assertEquals(listOf("e"), links.related(c).map { it.id }) // picked links read both ways
        assertEquals(3, links.edges().size)
    }
}
