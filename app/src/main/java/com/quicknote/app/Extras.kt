package com.quicknote.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.core.content.ContextCompat
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// Weekly sweep: old, undated notes shown one at a time with three easy answers, so the pile
// never becomes something to dread.
// ---------------------------------------------------------------------------------------------

private fun ageLabel(createdAt: Long): String {
    val days = ((System.currentTimeMillis() - createdAt) / (24L * 60 * 60 * 1000)).toInt()
    return when {
        days < 14 -> "$days days ago"
        days < 60 -> "${days / 7} weeks ago"
        else -> "${days / 30} months ago"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SweepSheet(
    candidates: List<Note>,
    onKeep: (String) -> Unit,
    onToday: (String) -> Unit,
    onLetGo: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var index by remember { mutableIntStateOf(0) }
    val n = candidates.getOrNull(index)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            if (n == null) {
                Text(if (candidates.isEmpty()) "Nothing to sweep" else "All swept", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (candidates.isEmpty()) "Notes without a date show up here once they are two weeks old."
                    else "That's every old note looked at. Nice work.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onDismiss, shape = CircleShape, modifier = Modifier.align(Alignment.End)) { Text("Done") }
            } else {
                Text(
                    "Sweep  ·  ${index + 1} of ${candidates.size}",
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(n.displayTitle, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val body = n.displayBody.trim()
                if (body.isNotEmpty() && body != n.displayTitle.trim()) {
                    Spacer(Modifier.height(6.dp))
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull("From " + ageLabel(n.createdAt), n.folder).joinToString("  ·  "),
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onLetGo(n.id); index++ }) { Text("Let go", color = scheme.onSurfaceVariant) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { onKeep(n.id); index++ }, shape = CircleShape) { Text("Keep") }
                    Button(onClick = { onToday(n.id); index++ }, shape = CircleShape) { Text("Do today") }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Idea web: every connected note as a dot, every connection as a line. Drag to move around,
// pinch to zoom, tap a dot to see the note.
// ---------------------------------------------------------------------------------------------

private const val MAX_WEB_NODES = 80

private class WebLayout(
    val nodes: List<Note>,
    val pos: Map<String, Offset>,
    val edges: List<Triple<String, String, Boolean>>,
    val degree: Map<String, Int>,
)

/** A small force-directed layout: connected notes pull together, all notes push apart. */
private fun layoutWeb(notes: List<Note>): WebLayout {
    val allEdges = NoteLinks(notes).edges()
    val degreeAll = HashMap<String, Int>()
    allEdges.forEach { e ->
        degreeAll[e.first] = (degreeAll[e.first] ?: 0) + 1
        degreeAll[e.second] = (degreeAll[e.second] ?: 0) + 1
    }
    val keep = notes.filter { (degreeAll[it.id] ?: 0) > 0 }.sortedByDescending { degreeAll[it.id] ?: 0 }.take(MAX_WEB_NODES)
    val count = keep.size
    if (count == 0) return WebLayout(emptyList(), emptyMap(), emptyList(), emptyMap())
    val idx = HashMap<String, Int>()
    keep.forEachIndexed { i, note -> idx[note.id] = i }
    val edges = allEdges.filter { it.first in idx && it.second in idx }
    val degree = HashMap<String, Int>()
    edges.forEach { e ->
        degree[e.first] = (degree[e.first] ?: 0) + 1
        degree[e.second] = (degree[e.second] ?: 0) + 1
    }

    val x = FloatArray(count)
    val y = FloatArray(count)
    for (i in 0 until count) {
        val a = 2.0 * PI * i / count
        x[i] = cos(a).toFloat()
        y[i] = sin(a).toFloat()
    }
    val k = sqrt(4f / count) // ideal spacing inside a 2 x 2 square
    var temp = 0.2f
    val dx = FloatArray(count)
    val dy = FloatArray(count)
    repeat(250) {
        dx.fill(0f)
        dy.fill(0f)
        for (i in 0 until count) {
            for (j in i + 1 until count) {
                var ex = x[i] - x[j]
                var ey = y[i] - y[j]
                var d = sqrt(ex * ex + ey * ey)
                if (d < 0.01f) { ex = 0.01f; ey = 0.007f * (j - i); d = sqrt(ex * ex + ey * ey) }
                val f = k * k / d
                dx[i] += ex / d * f; dy[i] += ey / d * f
                dx[j] -= ex / d * f; dy[j] -= ey / d * f
            }
        }
        for (e in edges) {
            val i = idx[e.first] ?: continue
            val j = idx[e.second] ?: continue
            val ex = x[i] - x[j]
            val ey = y[i] - y[j]
            val d = max(sqrt(ex * ex + ey * ey), 0.01f)
            val f = d * d / k
            dx[i] -= ex / d * f; dy[i] -= ey / d * f
            dx[j] += ex / d * f; dy[j] += ey / d * f
        }
        for (i in 0 until count) {
            dx[i] -= x[i] * 0.5f // a pull to the middle keeps separate clusters close enough to read
            dy[i] -= y[i] * 0.5f
            val d = max(sqrt(dx[i] * dx[i] + dy[i] * dy[i]), 0.0001f)
            val step = min(d, temp)
            x[i] += dx[i] / d * step
            y[i] += dy[i] / d * step
        }
        temp *= 0.985f
    }
    var m = 0.001f
    for (i in 0 until count) m = max(m, max(kotlin.math.abs(x[i]), kotlin.math.abs(y[i])))
    val pos = HashMap<String, Offset>()
    keep.forEachIndexed { i, note -> pos[note.id] = Offset(x[i] / m, y[i] / m) }
    return WebLayout(keep, pos, edges, degree)
}

private val folderPalette = listOf(
    Color(0xFF5B57D6), Color(0xFF1E9E78), Color(0xFFD9822B), Color(0xFFC7498F), Color(0xFF2F8FCB), Color(0xFF8A6FD1),
)

private fun folderColor(folder: String?, fallback: Color): Color =
    if (folder == null) fallback else folderPalette[(folder.lowercase().hashCode() and 0x7fffffff) % folderPalette.size]

@Composable
fun IdeaWeb(notes: List<Note>, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val scheme = MaterialTheme.colorScheme
        val layout = remember(notes) { layoutWeb(notes) }
        var scale by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        var selected by remember { mutableStateOf<String?>(null) }
        var box by remember { mutableStateOf(IntSize.Zero) }
        val measurer = rememberTextMeasurer()
        val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurface)
        val labels = remember(layout, labelStyle) {
            layout.nodes.associate { n ->
                val t = n.displayTitle.let { if (it.length > 22) it.take(21).trimEnd() + "…" else it }
                n.id to measurer.measure(t, labelStyle, maxLines = 1)
            }
        }
        val neighbours = remember(layout, selected) {
            val s = selected
            if (s == null) emptySet() else layout.edges.filter { it.first == s || it.second == s }
                .map { if (it.first == s) it.second else it.first }.toSet()
        }

        Surface(Modifier.fillMaxSize(), color = scheme.background) {
            Box(Modifier.fillMaxSize().systemBarsPadding()) {
                if (layout.nodes.isEmpty()) {
                    Column(Modifier.align(Alignment.Center).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No connections yet", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "As you capture more, notes about the same idea, project or person link up here by themselves.",
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                        )
                    }
                } else {
                    val outline = scheme.outline
                    val primary = scheme.primary
                    val surface = scheme.background
                    Canvas(
                        Modifier.fillMaxSize()
                            .onSizeChanged { box = it }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, drag, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(0.6f, 4f)
                                    pan += drag
                                }
                            }
                            .pointerInput(layout) {
                                detectTapGestures { tap ->
                                    val c = Offset(box.width / 2f, box.height / 2f) + pan
                                    val r = min(box.width, box.height) / 2f * 0.8f * scale
                                    var best: String? = null
                                    var bestDist = 36.dp.toPx()
                                    for (n in layout.nodes) {
                                        val p = layout.pos[n.id] ?: continue
                                        val d = (c + p * r - tap).getDistance()
                                        if (d < bestDist) { bestDist = d; best = n.id }
                                    }
                                    selected = best
                                }
                            },
                    ) {
                        val c = center + pan
                        val r = min(size.width, size.height) / 2f * 0.8f * scale
                        val sel = selected
                        for (e in layout.edges) {
                            val a = layout.pos[e.first] ?: continue
                            val b = layout.pos[e.second] ?: continue
                            val touches = sel != null && (e.first == sel || e.second == sel)
                            val dim = sel != null && !touches
                            drawLine(
                                color = when {
                                    touches -> primary
                                    e.third -> primary.copy(alpha = if (dim) 0.15f else 0.5f)
                                    else -> outline.copy(alpha = if (dim) 0.12f else 0.45f)
                                },
                                start = c + a * r, end = c + b * r,
                                strokeWidth = (if (touches) 2.dp else if (e.third) 1.5.dp else 1.dp).toPx(),
                            )
                        }
                        val showAllLabels = layout.nodes.size <= 24 || scale >= 1.6f
                        for (n in layout.nodes) {
                            val p = c + (layout.pos[n.id] ?: continue) * r
                            val deg = layout.degree[n.id] ?: 1
                            val radius = (6f + min(deg, 6) * 1.3f).dp.toPx()
                            val isSel = n.id == sel
                            val near = isSel || n.id in neighbours
                            val base = folderColor(n.folder, outline)
                            val color = if (sel != null && !near) base.copy(alpha = 0.3f) else if (n.done) base.copy(alpha = 0.55f) else base
                            drawCircle(surface, radius + 2.dp.toPx(), p)
                            drawCircle(color, radius, p)
                            if (isSel) drawCircle(primary, radius + 5.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                            if (showAllLabels || near) {
                                val label = labels[n.id] ?: continue
                                drawText(label, topLeft = Offset(p.x - label.size.width / 2f, p.y + radius + 4.dp.toPx()))
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Idea web", style = MaterialTheme.typography.titleLarge)
                        if (layout.nodes.isNotEmpty()) {
                            Text(
                                "${layout.nodes.size} notes  ·  ${layout.edges.size} connections  ·  tap a dot",
                                style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close") }
                }

                val note = layout.nodes.firstOrNull { it.id == selected }
                if (note != null) {
                    Surface(
                        shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLowest, shadowElevation = 8.dp,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(note.displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val body = note.displayBody.trim()
                            if (body.isNotEmpty() && body != note.displayTitle.trim()) {
                                Spacer(Modifier.height(2.dp))
                                Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    listOfNotNull("${neighbours.size} connection${if (neighbours.size == 1) "" else "s"}", note.folder).joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = { onOpen(note.id) }, shape = CircleShape) { Text("Open note") }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// "Add to this idea": say or type more about a note. Listening starts straight away; the cleanup
// step then folds the words into the note or files them as a new note linked to it.
// ---------------------------------------------------------------------------------------------

@Composable
fun AddToNoteDialog(n: Note, autoSave: Boolean, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val latestAdd by rememberUpdatedState(onAdd)

    val speech = remember {
        SpeechInput(
            ctx,
            onPartial = { p -> text = (prefix + " " + p).trim() },
            onSegment = { f -> prefix = (prefix + " " + f).trim(); text = prefix },
            onSessionEnd = { if (autoSave && text.isNotBlank()) latestAdd(text.trim()) },
            onListeningChanged = { listening = it },
            onError = { problem = it },
        )
    }
    DisposableEffect(Unit) { onDispose { speech.cancel() } }

    fun hasMic() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun start() { prefix = text; problem = null; speech.start() }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else problem = "Microphone permission is needed for voice."
    }
    // Tap, talk, done: listening begins as soon as the box opens.
    LaunchedEffect(Unit) { if (speech.isAvailable() && hasMic()) start() }

    AlertDialog(
        onDismissRequest = { speech.cancel(); onDismiss() },
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("Add to this idea", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                Text(n.displayTitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; prefix = it },
                    placeholder = { Text(if (listening) "Listening…" else "Say or type what to add…") },
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 220.dp),
                )
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        when {
                            listening -> speech.stop()
                            !speech.isAvailable() -> problem = "No speech recognizer on this device."
                            hasMic() -> start()
                            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    shape = CircleShape,
                ) {
                    Icon(painterResource(if (listening) R.drawable.ic_stop else R.drawable.ic_mic), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (listening) (if (autoSave) "Stop and add" else "Stop") else "Speak")
                }
                problem?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "QuickNote works it into this note, or saves it as a new note linked to this one.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = { speech.cancel(); onAdd(text.trim()) }, shape = CircleShape) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { speech.cancel(); onDismiss() }) { Text("Cancel") } },
    )
}
