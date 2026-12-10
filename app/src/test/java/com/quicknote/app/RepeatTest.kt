package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RepeatTest {
    private val wed = LocalDate.of(2026, 12, 9)
    private val zone = ZoneId.of("UTC")

    @Test fun nextDayRespectsTheRhythm() {
        assertEquals(wed.plusDays(1), Repeats.next(wed, Repeat.DAILY, wed))
        assertEquals(LocalDate.of(2026, 12, 14), Repeats.next(LocalDate.of(2026, 12, 11), Repeat.WEEKDAYS, LocalDate.of(2026, 12, 11)))
        assertEquals(wed.plusWeeks(1), Repeats.next(wed, Repeat.WEEKLY, wed))
        // Ticked off late: it jumps to the next day that is still ahead, not into the past.
        assertEquals(LocalDate.of(2026, 12, 16), Repeats.next(LocalDate.of(2026, 11, 25), Repeat.WEEKLY, wed))
    }

    @Test fun tickingARepeatingNoteMovesItOnAndKeepsAFinishedCopy() {
        val at = wed.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val n = Note(
            id = "a", rawText = "water plants", title = "Water plants", body = "- [x] kitchen\n- balcony", category = "task",
            dueDate = wed.toString(), reminderAt = at, repeat = "DAILY", pinned = true, state = ProcessState.PROCESSED,
        )
        val (moved, finished) = Repeats.roll(n, now = at, today = wed, zone = zone)!!
        assertEquals("a", moved.id)
        assertFalse(moved.done)
        assertEquals(wed.plusDays(1).toString(), moved.dueDate)
        assertEquals(at + 24L * 60 * 60 * 1000, moved.reminderAt)
        assertEquals("- [ ] kitchen\n- balcony", moved.body)
        assertFalse(moved.pinned)
        assertTrue(finished.done)
        assertNull(finished.repeat)
        assertNull(finished.reminderAt)
        assertTrue(finished.id != "a")
    }

    @Test fun aSnoozedReminderGoesBackOntoTheNextDay() {
        val snoozed = wed.plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val n = Note(id = "a", rawText = "x", category = "task", dueDate = wed.toString(), reminderAt = snoozed, repeat = "DAILY")
        val (moved, _) = Repeats.roll(n, now = 0, today = wed, zone = zone)!!
        assertEquals(wed.plusDays(1).toString(), moved.dueDate)
        assertEquals(snoozed, moved.reminderAt) // tomorrow 9:00, not the day after
    }

    @Test fun plainNotesDoNotRoll() {
        assertNull(Repeats.roll(Note(rawText = "x")))
    }

    @Test fun pickForMeStartsWithWhatMattersNow() {
        val notes = listOf(
            Note(id = "idea", rawText = "idea", category = "idea"),
            Note(id = "later", rawText = "later", category = "task", dueDate = wed.plusDays(3).toString()),
            Note(id = "today", rawText = "today", category = "task", dueDate = wed.toString()),
            Note(id = "any", rawText = "any", category = "task"),
        )
        val now = wed.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("today", NotesViewModel.pickOne(notes, nowMs = now, today = wed)?.id)
        assertEquals("any", NotesViewModel.pickOne(notes, setOf("today"), now, wed)?.id)
        assertEquals("later", NotesViewModel.pickOne(notes, setOf("today", "any"), now, wed)?.id)
        assertNull(NotesViewModel.pickOne(notes, setOf("today", "any", "later"), now, wed))
    }

    @Test fun onlyOldIdeasComeBack() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        val notes = listOf(
            Note(id = "old", rawText = "old idea", category = "idea", createdAt = now - 40 * day),
            Note(id = "new", rawText = "new idea", category = "idea", createdAt = now - 2 * day),
            Note(id = "task", rawText = "old task", category = "task", createdAt = now - 40 * day),
        )
        assertEquals("old", NotesViewModel.resurface(notes, wed, now)?.id)
        assertNull(NotesViewModel.resurface(notes.drop(1), wed, now))
    }
}
