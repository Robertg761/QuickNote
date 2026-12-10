package com.quicknote.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One line of today: a note with a time, or something from the calendar. */
data class TimelineEntry(val time: LocalTime?, val title: String, val noteId: String?, val done: Boolean = false, val until: LocalTime? = null)

object Timeline {
    /**
     * Today in order: things with a time first by the clock (notes and calendar events together),
     * then the things for today that have no time. A calendar event a note already created is
     * shown once, as the note.
     */
    fun build(notes: List<Note>, events: List<CalendarEvent>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<TimelineEntry> {
        val mine = notes.filter { !it.inTrash && it.dueLocalDate == today && (!it.done || it.doneAt != null) }
        val noteEntries = mine.map { TimelineEntry(it.dueLocalTime, it.displayTitle, it.id, it.done) }
        val titles = mine.map { it.displayTitle.trim().lowercase() }.toSet()
        val eventEntries = events.filter { it.title.trim().lowercase() !in titles }.mapNotNull { e ->
            val start = Instant.ofEpochMilli(e.start).atZone(zone)
            val end = Instant.ofEpochMilli(e.end).atZone(zone)
            if (e.allDay) {
                // All-day events are stored as UTC days; only the ones that cover today belong here.
                val from = Instant.ofEpochMilli(e.start).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                val to = Instant.ofEpochMilli(e.end).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                val end = if (to.isAfter(from)) to else from.plusDays(1)
                if (today.isBefore(from) || !today.isBefore(end)) null else TimelineEntry(null, e.title, null)
            } else if (start.toLocalDate().isBefore(today)) TimelineEntry(null, e.title, null)
            else TimelineEntry(start.toLocalTime(), e.title, null, until = if (end.toLocalDate() == today) end.toLocalTime() else null)
        }
        val all = noteEntries + eventEntries
        return all.filter { it.time != null }.sortedBy { it.time } + all.filter { it.time == null }
    }
}

/** Today as a timeline: when each thing happens, where "now" is, and what can happen any time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineSheet(notes: List<Note>, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val today = remember { LocalDate.now() }
    var events by remember { mutableStateOf(emptyList<CalendarEvent>()) }
    LaunchedEffect(Unit) {
        if (CalendarHelper.hasPermission(ctx)) events = withContext(Dispatchers.IO) {
            runCatching { CalendarHelper.eventsBetween(ctx, today, today.plusDays(1)) }.getOrDefault(emptyList())
        }
    }
    val entries = remember(notes, events) { Timeline.build(notes, events, today) }
    val timed = entries.filter { it.time != null }
    val anytime = entries.filter { it.time == null }
    val now = remember { LocalTime.now() }
    val fmt = remember { DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text("Today", style = MaterialTheme.typography.titleLarge)
            Text(today.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (entries.isEmpty()) {
                Text(
                    "Nothing has a time today. Notes with today's date and your calendar's events will line up here.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
            }

            @Composable
            fun row(e: TimelineEntry, past: Boolean) {
                val click = e.noteId?.let { id -> Modifier.clickable(role = Role.Button, onClickLabel = "Open note") { onOpen(id) } } ?: Modifier
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(click).heightIn(min = 48.dp).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        e.time?.format(fmt) ?: "", style = MaterialTheme.typography.labelLarge,
                        color = if (past) cs.onSurfaceVariant.copy(alpha = 0.7f) else cs.onSurface, modifier = Modifier.width(76.dp),
                    )
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (e.noteId == null) cs.tertiary else if (e.done) cs.outline else cs.primary))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            e.title, style = MaterialTheme.typography.bodyLarge,
                            color = if (e.done || past) cs.onSurfaceVariant else cs.onSurface,
                            textDecoration = if (e.done) TextDecoration.LineThrough else null,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (e.noteId == null) Text(
                            "Calendar" + (e.until?.let { "  ·  until " + it.format(fmt) } ?: ""),
                            style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            @Composable
            fun nowLine() {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Now", style = MaterialTheme.typography.labelLarge, color = cs.primary, modifier = Modifier.width(76.dp))
                    Box(Modifier.weight(1f).height(2.dp).clip(CircleShape).background(cs.primary))
                }
            }

            var nowShown = false
            timed.forEach { e ->
                if (!nowShown && e.time!!.isAfter(now)) { nowLine(); nowShown = true }
                // Only calendar events that are over fade; an open note stays at full strength until it is done.
                row(e, past = e.noteId == null && !e.time!!.isAfter(now) && (e.until?.isAfter(now) != true))
            }
            if (timed.isNotEmpty() && !nowShown) nowLine()

            if (anytime.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Any time today", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                anytime.forEach { row(it, past = false) }
            }
        }
    }
}
