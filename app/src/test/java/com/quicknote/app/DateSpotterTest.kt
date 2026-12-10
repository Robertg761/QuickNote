package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DateSpotterTest {
    private val wed = LocalDate.of(2026, 12, 9) // a Wednesday
    private val ten = LocalTime.of(10, 0)
    private fun spot(s: String) = DateSpotter.spot(s, wed, ten)

    @Test fun plainWordsBecomeADateAndTime() {
        val r = spot("call mum tomorrow at 5")!!
        assertEquals("2026-12-10", r.dueDate)
        assertEquals("17:00", r.dueTime)
        assertEquals(listOf("tomorrow", "at 5"), r.ranges.map { "call mum tomorrow at 5".substring(it) })
    }

    @Test fun weekdaysAndClockTimes() {
        assertEquals("2026-12-11" to "09:30", spot("dentist fri 9:30am")!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-18", spot("party next friday")!!.dueDate)
        assertEquals("2026-12-23", spot("renew in 2 weeks")!!.dueDate)
        assertEquals("2027-03-03" to "14:00", spot("meeting march 3 at 14:00")!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-09" to "17:00", spot("send report by 5pm")!!.let { it.dueDate to it.dueTime })
    }

    @Test fun aBareHourMeansTheNextTimeTheClockShowsIt() {
        assertEquals("2026-12-09" to "21:00", spot("call at 9")!!.let { it.dueDate to it.dueTime })
        val afternoon = LocalTime.of(15, 0)
        assertEquals("2026-12-09" to "20:00", DateSpotter.spot("dinner at 8", wed, afternoon)!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-09" to "21:00", DateSpotter.spot("today at 9", wed, afternoon)!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-10" to "14:00", DateSpotter.spot("call at 2", wed, afternoon)!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-10" to "09:00", spot("tomorrow at 9")!!.let { it.dueDate to it.dueTime })
    }

    @Test fun aClockTimeBeatsTheWordTonight() {
        assertEquals("2026-12-09" to "21:30", spot("tonight at 9:30")!!.let { it.dueDate to it.dueTime })
        assertEquals("2026-12-18", spot("friday next week")!!.dueDate)
        assertEquals("2026-12-11", spot("sat down to plan friday")!!.dueDate)
    }

    @Test fun everydayNumbersAreNotTimesOrDates() {
        listOf(
            "meet at 3 locations", "by 2 people", "at 3/4 speed", "discount at 20%", "owe Sam 12.50", "$3.50 coffee",
            "run 1.25 miles", "version 2.10", "John 3:16", "option 3 may be better", "these 10 may help",
            "call Jan 5 times", "midnight snack ideas",
        ).forEach { assertNull(it, spot(it)) }
        // A story about earlier today is not a deadline.
        assertNull(DateSpotter.spot("this morning I had an idea", wed, LocalTime.of(15, 0)))
    }

    @Test fun ordinaryNumbersAndWordsAreLeftAlone() {
        assertNull(spot("buy 2 apples"))
        assertNull(spot("3 eggs and 12 buns"))
        assertNull(spot("the sun is nice"))
        assertNull(spot("I may go"))
        assertNull(spot("version 2.5 release"))
        assertNull(spot("idea for an app"))
    }

    @Test fun labelsReadNaturally() {
        assertEquals("Tomorrow, 5:00 PM", spot("call mum tomorrow at 5")!!.label(wed))
        assertEquals("Today, 8:00 PM", spot("movie tonight")!!.label(wed))
    }
}
