package com.quicknote.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d")

fun dueLabel(n: Note): String? {
    val d = n.dueLocalDate ?: return null
    val today = LocalDate.now()
    val days = ChronoUnit.DAYS.between(today, d)
    val day = when (days) { 0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; in 2..6 -> d.format(DateTimeFormatter.ofPattern("EEEE")); else -> d.format(dateFmt) }
    val t = n.dueLocalTime?.format(DateTimeFormatter.ofPattern("h:mm a"))
    return if (t != null) "$day · $t" else day
}

@Composable
fun NoteCard(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    var expanded by rememberSaveable(n.id) { mutableStateOf(false) }
    val overdue = !n.done && n.dueLocalDate?.isBefore(LocalDate.now()) == true

    ElevatedCard(Modifier.fillMaxWidth().animateContentSize().clickable { expanded = !expanded }) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(if (n.done) Color.Gray else n.priority.color()))
            Column(Modifier.padding(12.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(checked = n.done, onCheckedChange = { vm.toggleDone(n.id) }, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            n.displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            textDecoration = if (n.done) TextDecoration.LineThrough else null,
                            maxLines = if (expanded) 4 else 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (n.state == ProcessState.PENDING) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (n.error == null) { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp); Spacer(Modifier.width(6.dp)) }
                                Text(n.error ?: "Organizing…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (n.state == ProcessState.FAILED) Text("⚠ ${n.error ?: "Couldn't organize"} — tap ↻ to retry", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    n.displayBody, style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(n.priority.name.lowercase().replaceFirstChar { it.uppercase() }, n.priority.color())
                    if (n.state == ProcessState.PROCESSED) Pill(n.category, MaterialTheme.colorScheme.secondary)
                    dueLabel(n)?.let { Pill((if (n.calendarEventId != null) "📅 " else "⏰ ") + it, if (overdue) HighColor else MaterialTheme.colorScheme.tertiary) }
                    n.tags.forEach { Text("#$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                }
                AnimatedVisibility(expanded) {
                    Column {
                        if (n.body.isNotBlank() && n.body != n.rawText) {
                            Spacer(Modifier.height(8.dp))
                            Text("Original: “${n.rawText}”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Priority.entries.forEach { p ->
                                Box(
                                    Modifier.size(22.dp).clip(CircleShape).background(p.color().copy(alpha = if (p == n.priority) 1f else 0.3f))
                                        .clickable { vm.setPriority(n.id, p) }
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit") }
                            IconButton(onClick = { vm.reprocess(n.id) }) { Icon(Icons.Default.Refresh, "Re-organize with Claude") }
                            if (n.dueLocalDate != null) {
                                IconButton(onClick = { if (n.calendarEventId == null) vm.addToCalendar(n.id) else vm.removeFromCalendar(n.id) }) {
                                    Icon(if (n.calendarEventId == null) Icons.Default.DateRange else Icons.Default.Close,
                                        if (n.calendarEventId == null) "Add to calendar" else "Remove from calendar")
                                }
                            }
                            IconButton(onClick = {
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, n.displayTitle + "\n\n" + n.displayBody)
                                }, "Share note"))
                            }) { Icon(Icons.Default.Share, "Share") }
                            IconButton(onClick = { vm.delete(n.id) }) { Icon(Icons.Default.Delete, "Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Pill(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

