package com.quicknote.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private val FOCUS_MINUTES = listOf(10, 25, 45)

/**
 * Focus: one thing fills the screen and everything else steps away. A timer is there if it helps
 * (the phone says when it's up, even if it was put down), and "Another one" picks something else.
 */
@Composable
fun FocusScreen(noteId: String, vm: NotesViewModel, onOpenPage: (String) -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val n = notes.firstOrNull { it.id == noteId && !it.done }
    if (n == null) {
        LaunchedEffect(noteId) { vm.closeFocus() }
        return
    }
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    BackHandler { vm.closeFocus() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(noteId) { focusManager.clearFocus() } // the capture bar lets go of the keyboard

    var minutes by vm.focusMinutes
    val endsAt by vm.focusEndsAt
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var finished by vm.focusFinished
    LaunchedEffect(endsAt) {
        val end = endsAt ?: return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            if (now >= end) { view.buzz(Buzz.DONE); vm.focusTimerRanOut(); break }
            delay(500)
        }
    }
    val left = endsAt?.let { ((it - now).coerceAtLeast(0) + 999) / 1000 }
    // Keep the screen awake while the timer runs.
    DisposableEffect(endsAt != null) {
        view.keepScreenOn = endsAt != null
        onDispose { view.keepScreenOn = false }
    }

    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Just this", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.closeFocus() }) { Icon(Icons.Default.Close, "Close focus") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(16.dp))
                Text(n.displayTitle, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, color = cs.onSurface)
                dueLabel(n)?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                }
                val body = n.displayBody
                val items = remember(body, n.category, n.dueDate) { if (Checklist.tickable(n)) Checklist.items(body) else emptyList() }
                if (items.size >= 2) {
                    Spacer(Modifier.height(16.dp))
                    ChecklistRows(items, max = Int.MAX_VALUE, onToggle = { vm.toggleItem(n.id, it) })
                } else if (body.trim().isNotEmpty() && body.trim() != n.displayTitle.trim()) {
                    Spacer(Modifier.height(12.dp))
                    Text(body.trim(), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }

                Spacer(Modifier.height(28.dp))
                // The timer: a ring that empties, with the time left in the middle.
                val total = minutes * 60f
                val fraction = if (left != null) (left / total).coerceIn(0f, 1f) else 1f
                val track = cs.surfaceContainerHighest
                val ring = cs.primary
                val timeText = when {
                    finished -> "Time's up"
                    left != null -> "%d:%02d".format(left / 60, left % 60)
                    else -> "$minutes min"
                }
                Box(
                    Modifier.size(200.dp).semantics { contentDescription = if (left != null) "Time left $timeText" else timeText },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = 10.dp.toPx()
                        val inset = Offset(w / 2, w / 2)
                        val arc = Size(size.width - w, size.height - w)
                        drawArc(track, 0f, 360f, false, inset, arc, style = Stroke(w))
                        if (left != null) drawArc(ring, -90f, 360f * fraction, false, inset, arc, style = Stroke(w, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(timeText, style = if (finished) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall, color = cs.onSurface)
                        if (finished) Text("Take a breath.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (endsAt == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FOCUS_MINUTES.forEach { m ->
                            val selected = m == minutes
                            Box(
                                Modifier.height(44.dp).clip(CircleShape)
                                    .background(if (selected) cs.primary.copy(alpha = 0.14f) else cs.surfaceContainerHigh)
                                    .selectable(selected = selected, role = Role.RadioButton) { minutes = m; finished = false }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text("$m min", style = MaterialTheme.typography.labelLarge, color = if (selected) cs.primary else cs.onSurface) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = { finished = false; now = System.currentTimeMillis(); vm.startFocusTimer(minutes, n.displayTitle) }, shape = CircleShape) {
                        Text(if (finished) "Go again" else "Start timer")
                    }
                    Text(
                        "The timer is optional.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    TextButton(onClick = { vm.stopFocusTimer() }) { Text("Stop timer") }
                }
                Spacer(Modifier.height(16.dp))
            }

            Button(
                onClick = { view.buzz(Buzz.DONE); vm.closeFocus(); vm.toggleDone(n.id) },
                shape = CircleShape, modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Done", style = MaterialTheme.typography.titleSmall) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { vm.pickForMe(another = true) }) { Text("Another one") }
                TextButton(onClick = { vm.closeFocus(); onOpenPage(n.id) }) { Text("Open the note") }
                TextButton(onClick = { vm.closeFocus(); vm.reschedule(n.id, 1) }) { Text("Tomorrow") }
            }
        }
    }
}

/** The evening wrap-up: what got done, and one calm decision for each thing that didn't. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WrapUpSheet(vm: NotesViewModel, onDismiss: () -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val done = remember(notes) { NotesViewModel.doneToday(notes) }
    val left = remember(notes) { Reminders.leftOver(notes) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text("Wrap up the day", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    done > 0 && left.isEmpty() -> "$done done today and nothing left over. That's a good day."
                    done > 0 -> "$done done today. Here is what's still open."
                    left.isEmpty() -> "Nothing left over from today."
                    else -> "Here is what's still open. Nothing here is a failure; just choose where each one goes."
                },
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            if (left.size > 1) {
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = { left.forEach { vm.reschedule(it.id, 1) } }, shape = CircleShape) { Text("Move all ${left.size} to tomorrow") }
            }
            left.forEach { n ->
                Spacer(Modifier.height(14.dp))
                Surface(shape = MaterialTheme.shapes.large, color = cs.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(n.displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        dueLabel(n)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { vm.delete(n.id) }) { Text("To Trash", color = cs.onSurfaceVariant) }
                            TextButton(onClick = { vm.toggleDone(n.id) }) { Text("I did it") }
                            TextButton(onClick = { vm.reschedule(n.id, 1) }) { Text("Tomorrow") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = onDismiss, shape = CircleShape, modifier = Modifier.align(Alignment.End)) { Text(if (left.isEmpty()) "Good night" else "Close") }
        }
    }
}

/** One older idea a day, offered quietly under the Now list. */
@Composable
fun ResurfaceCard(n: Note, onOpen: () -> Unit, onKeep: () -> Unit, onLetGo: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = cs.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Column(
            Modifier.clickable(onClickLabel = "Open this idea", role = Role.Button, onClick = onOpen)
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
        ) {
            Text("From a while back  ·  " + ageLabel(n.createdAt), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(n.displayTitle, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val body = n.displayBody.trim()
            if (body.isNotEmpty() && body != n.displayTitle.trim()) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onLetGo) { Text("Let go", color = cs.onSurfaceVariant) }
                TextButton(onClick = onKeep) { Text("Keep") }
                TextButton(onClick = onOpen) { Text("Open") }
            }
        }
    }
}
