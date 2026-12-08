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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickNoteApp(vm: NotesViewModel, activity: MainActivity) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val briefing by vm.briefing.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var showSettings by rememberSaveable { mutableStateOf(vm.prefs.apiKey.isBlank()) }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Note?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    // Ask for calendar access once, up front, so the organizer can file events.
    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        if (!CalendarHelper.hasPermission(ctx) && vm.prefs.autoCalendar) {
            calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        vm.consumeMessage()
        if (m == "UNDO_DELETE") {
            val r = snackbar.showSnackbar("Note deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.finalizeDelete()
        } else snackbar.showSnackbar(m)
    }

    if (showSettings) {
        SettingsScreen(vm) { showSettings = false; vm.processPending() }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("QuickNote", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Default.Search, "Search") }
                    IconButton(onClick = { vm.planDay() }) { Icon(Icons.Default.DateRange, "Plan my day") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Plan my day") }, onClick = { menuOpen = false; vm.planDay() })
                        DropdownMenuItem(text = { Text("Export all (Markdown)") }, onClick = {
                            menuOpen = false
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "QuickNote export"); putExtra(Intent.EXTRA_TEXT, vm.exportMarkdown())
                            }, "Export notes"))
                        })
                        DropdownMenuItem(text = { Text("Retry unprocessed") }, onClick = { menuOpen = false; vm.processPending() })
                        DropdownMenuItem(text = { Text("Clear completed") }, onClick = { menuOpen = false; vm.clearDone() })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; showSettings = true })
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            CaptureCard(vm, activity)
            AnimatedVisibility(searching) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search notes, tags…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Clear") } },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filter.entries.forEach { f ->
                    val count = NotesViewModel.filter(notes, f, "").size
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} $count") })
                }
            }
            val shown = remember(notes, filter, query) { NotesViewModel.filter(notes, filter, query) }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (notes.isEmpty()) "Say or type anything above.\nClaude will tidy it up, set a priority, and put dated things on your calendar."
                        else "Nothing here.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.id }) { n -> NoteCard(n, vm, onEdit = { editing = n }) }
                }
            }
        }
    }

    editing?.let { n -> EditDialog(n, onDismiss = { editing = null }, onSave = { vm.update(it); editing = null }) }

    if (briefing.loading || briefing.text != null || briefing.error != null) {
        AlertDialog(
            onDismissRequest = { vm.dismissBriefing() },
            title = { Text("Your day") },
            text = {
                when {
                    briefing.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)); Text("Looking at your calendar and notes…")
                    }
                    briefing.error != null -> Text(briefing.error!!)
                    else -> Text(briefing.text!!, Modifier.verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton(onClick = { vm.dismissBriefing() }) { Text("Close") } },
            dismissButton = {
                if (briefing.text != null) TextButton(onClick = { vm.addNote("Daily plan " + LocalDate.now() + ":\n" + briefing.text); vm.dismissBriefing() }) { Text("Save as note") }
            },
        )
    }
}

@Composable
fun CaptureCard(vm: NotesViewModel, activity: MainActivity) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    fun submit() {
        if (text.isNotBlank()) {
            vm.addNote(text); text = ""
            Toast.makeText(ctx, "Saved — organizing…", Toast.LENGTH_SHORT).show()
        }
    }

    val speech = remember {
        SpeechInput(
            ctx,
            onPartial = { p -> text = (prefix + " " + p).trim() },
            onFinal = { f ->
                if (f.isNotBlank()) text = (prefix + " " + f).trim()
                if (vm.prefs.autoSaveVoice && f.isNotBlank()) submit()
            },
            onListeningChanged = { listening = it },
            onError = { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() },
        )
    }
    DisposableEffect(Unit) { onDispose { speech.stop() } }

    fun startVoice() { prefix = text; speech.start() }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else Toast.makeText(ctx, "Microphone permission is needed for voice notes", Toast.LENGTH_LONG).show()
    }
    fun onMic() {
        when {
            listening -> speech.stop()
            !speech.isAvailable() -> Toast.makeText(ctx, "No speech recognizer on this device", Toast.LENGTH_LONG).show()
            activity.hasMic() -> startVoice()
            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val shared by activity.incomingText
    LaunchedEffect(shared) { shared?.let { text = (text + "\n" + it).trim(); activity.incomingText.value = null } }
    val voiceReq by activity.startVoiceRequest
    LaunchedEffect(voiceReq) { if (voiceReq > 0) onMic() else runCatching { focus.requestFocus() } }

    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text(if (listening) "Listening…" else "What's on your mind?") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 220.dp).focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val micColor by androidx.compose.animation.animateColorAsState(
                    if (listening) HighColor else MaterialTheme.colorScheme.primary, label = "mic")
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(micColor).clickable { onMic() },
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(if (listening) R.drawable.ic_stop else R.drawable.ic_mic), "Voice", tint = Color.White, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.width(12.dp))
                Text(
                    if (listening) "Listening — tap to stop" else "Tap to talk",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (text.isNotEmpty()) TextButton(onClick = { text = "" }) { Text("Clear") }
                Button(onClick = { submit() }, enabled = text.isNotBlank()) {
                    Icon(Icons.Default.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save")
                }
            }
        }
    }
}

private val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d")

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

@Composable
fun EditDialog(n: Note, onDismiss: () -> Unit, onSave: (Note) -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(n.displayTitle) }
    var body by remember { mutableStateOf(n.displayBody) }
    var priority by remember { mutableStateOf(n.priority) }
    var date by remember { mutableStateOf(n.dueLocalDate) }
    var time by remember { mutableStateOf(n.dueLocalTime) }
    var tags by remember { mutableStateOf(n.tags.joinToString(", ")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit note") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(body, { body = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Priority.entries.forEach { p -> FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(p.name.lowercase()) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val d = date ?: LocalDate.now()
                        DatePickerDialog(ctx, { _, y, m, day -> date = LocalDate.of(y, m + 1, day) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                    }) { Text(date?.format(dateFmt) ?: "Set date") }
                    OutlinedButton(onClick = {
                        val t = time ?: LocalTime.of(9, 0)
                        TimePickerDialog(ctx, { _, h, min -> time = LocalTime.of(h, min); if (date == null) date = LocalDate.now() }, t.hour, t.minute, false).show()
                    }) { Text(time?.format(DateTimeFormatter.ofPattern("h:mm a")) ?: "Set time") }
                    if (date != null || time != null) IconButton(onClick = { date = null; time = null }) { Icon(Icons.Default.Clear, "Clear date") }
                }
                OutlinedTextField(tags, { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(n.copy(
                    title = title.trim(), body = body.trim(), priority = priority,
                    dueDate = date?.toString(), dueTime = time?.format(DateTimeFormatter.ofPattern("HH:mm")),
                    tags = tags.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() },
                ))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: NotesViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    var key by remember { mutableStateOf(p.apiKey) }
    var model by remember { mutableStateOf(p.model) }
    var autoCal by remember { mutableStateOf(p.autoCalendar) }
    var calCtx by remember { mutableStateOf(p.calendarContext) }
    var autoVoice by remember { mutableStateOf(p.autoStartVoice) }
    var autoSave by remember { mutableStateOf(p.autoSaveVoice) }
    var calId by remember { mutableStateOf(p.calendarId) }
    var calendars by remember { mutableStateOf(CalendarHelper.listWritableCalendars(ctx)) }
    var calMenu by remember { mutableStateOf(false) }

    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        calendars = CalendarHelper.listWritableCalendars(ctx)
    }

    fun save() {
        p.apiKey = key; p.model = model; p.autoCalendar = autoCal; p.calendarContext = calCtx
        p.autoStartVoice = autoVoice; p.autoSaveVoice = autoSave; p.calendarId = calId
        onDone()
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings") }, actions = { TextButton(onClick = { save() }) { Text("Done") } })
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Claude", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                key, { key = it }, label = { Text("Anthropic API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Create one at console.anthropic.com → API Keys. Stored only on this phone.") },
            )
            OutlinedTextField(
                model, { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Default claude-haiku-5-5 (fast and cheap — fractions of a cent per note).") },
            )

            HorizontalDivider()
            Text("Calendar", style = MaterialTheme.typography.titleMedium)
            if (!CalendarHelper.hasPermission(ctx)) {
                OutlinedButton(onClick = { calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }) {
                    Text("Grant calendar access")
                }
            } else {
                Box {
                    OutlinedButton(onClick = { calMenu = true }) {
                        val c = calendars.firstOrNull { it.id == calId } ?: calendars.firstOrNull()
                        Text(c?.let { "Calendar: ${it.name} (${it.account})" } ?: "No writable calendar found")
                    }
                    DropdownMenu(calMenu, { calMenu = false }) {
                        calendars.forEach { c -> DropdownMenuItem(text = { Text("${c.name} — ${c.account}") }, onClick = { calId = c.id; calMenu = false }) }
                    }
                }
            }
            SwitchRow("Add dated events & deadlines to calendar automatically", autoCal) { autoCal = it }
            SwitchRow("Let Claude see the next 7 days of my calendar (helps with \"after my meeting\")", calCtx) { calCtx = it }

            HorizontalDivider()
            Text("Capture", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Start listening as soon as the app opens", autoVoice) { autoVoice = it }
            SwitchRow("Save automatically when I stop talking", autoSave) { autoSave = it }
            Text(
                "Tip: long-press the app icon for a \"Voice note\" shortcut, or share text from any app to QuickNote.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}
