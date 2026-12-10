package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TimelineTest {
    private val day = LocalDate.of(2026, 12, 9)
    private val zone = ZoneId.of("UTC")
    private fun at(h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @Test fun notesAndEventsLineUpByTheClock() {
        val notes = listOf(
            Note(id = "a", rawText = "Dentist", dueDate = day.toString(), dueTime = "15:00"),
            Note(id = "b", rawText = "Buy milk", dueDate = day.toString()),
            Note(id = "c", rawText = "Tomorrow thing", dueDate = day.plusDays(1).toString(), dueTime = "09:00"),
        )
        val events = listOf(
            CalendarEvent("Standup", at(9, 30), at(9, 45), allDay = false),
            CalendarEvent("dentist", at(15), at(16), allDay = false), // the note's own event: shown once
            CalendarEvent("Birthday", at(0), at(23, 59), allDay = true),
        )
        val t = Timeline.build(notes, events, day, zone)
        assertEquals(listOf("Standup", "Dentist", "Buy milk", "Birthday"), t.map { it.title })
        assertEquals(LocalTime.of(9, 30), t[0].time)
        assertEquals(LocalTime.of(9, 45), t[0].until)
        assertEquals("a", t[1].noteId)
        assertEquals(null, t[2].time)
    }
}
