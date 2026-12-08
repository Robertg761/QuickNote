package com.quicknote.app

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class CalendarInfo(val id: Long, val name: String, val account: String, val primary: Boolean)
data class CalendarEvent(val title: String, val start: Long, val end: Long, val allDay: Boolean)

/**
 * Talks to the phone's own calendar provider, so events land in whatever accounts
 * the phone already syncs (Google Calendar, Outlook, etc.) with no extra sign-in.
 */
object CalendarHelper {
    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun listWritableCalendars(ctx: Context): List<CalendarInfo> {
        if (!hasPermission(ctx)) return emptyList()
        val out = mutableListOf<CalendarInfo>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, proj, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(4) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                out += CalendarInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: "", c.getInt(3) == 1)
            }
        }
        return out.sortedByDescending { it.primary }
    }

    fun resolveCalendarId(ctx: Context, prefs: Prefs): Long? {
        val cals = listWritableCalendars(ctx)
        return cals.firstOrNull { it.id == prefs.calendarId }?.id ?: cals.firstOrNull()?.id
    }

    /** Returns the new event id, or null if it couldn't be created. */
    fun addEvent(ctx: Context, prefs: Prefs, note: Note): Long? {
        if (!hasPermission(ctx)) return null
        val date = note.dueLocalDate ?: return null
        val calId = resolveCalendarId(ctx, prefs) ?: return null
        val zone = ZoneId.systemDefault()
        val time = note.dueLocalTime
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, note.displayTitle)
            put(CalendarContract.Events.DESCRIPTION, note.displayBody + "\n\n— added by QuickNote")
            if (time == null) {
                val startUtc = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                put(CalendarContract.Events.DTSTART, startUtc)
                put(CalendarContract.Events.DTEND, startUtc + 24 * 3600_000L)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            } else {
                val start = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                val mins = (note.durationMinutes ?: 30).coerceIn(5, 24 * 60)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, start + mins * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
            }
        }
        val uri = runCatching { ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) }.getOrNull() ?: return null
        val eventId = ContentUris.parseId(uri)
        if (time != null) {
            runCatching {
                ctx.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, if (note.priority == Priority.HIGH) 60 else 15)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                })
            }
        }
        return eventId
    }

    fun deleteEvent(ctx: Context, eventId: Long) {
        if (!hasPermission(ctx)) return
        runCatching {
            ctx.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId), null, null)
        }
    }

    fun eventsBetween(ctx: Context, from: LocalDate, toExclusive: LocalDate): List<CalendarEvent> {
        if (!hasPermission(ctx)) return emptyList()
        val zone = ZoneId.systemDefault()
        val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = toExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, start); ContentUris.appendId(builder, end)
        val proj = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
        )
        val out = mutableListOf<CalendarEvent>()
        runCatching {
            ctx.contentResolver.query(builder.build(), proj, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext()) out += CalendarEvent(c.getString(0) ?: "(no title)", c.getLong(1), c.getLong(2), c.getInt(3) == 1)
            }
        }
        return out
    }

    fun describe(events: List<CalendarEvent>): String {
        if (events.isEmpty()) return "(no events)"
        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm")
        val dfmt = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd")
        return events.joinToString("\n") { e ->
            if (e.allDay) {
                "- ${java.time.Instant.ofEpochMilli(e.start).atZone(ZoneOffset.UTC).format(dfmt)} (all day): ${e.title}"
            } else {
                val s = java.time.Instant.ofEpochMilli(e.start).atZone(zone)
                val en = java.time.Instant.ofEpochMilli(e.end).atZone(zone)
                "- ${s.format(fmt)}–${en.format(DateTimeFormatter.ofPattern("HH:mm"))}: ${e.title}"
            }
        }
    }
}
