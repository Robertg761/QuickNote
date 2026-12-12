package com.quicknote.app

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quicknote.app.update.AppUpdater

@Composable
fun SettingsScreen(vm: NotesViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    var key by remember { mutableStateOf(p.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(p.model) }
    var autoCal by remember { mutableStateOf(p.autoCalendar) }
    var autoFolder by remember { mutableStateOf(p.autoFolder) }
    var autoRemoveFolders by remember { mutableStateOf(p.autoRemoveEmptyFolders) }
    var splitDumps by remember { mutableStateOf(p.splitDumps) }
    var weeklyTidy by remember { mutableStateOf(p.weeklyTidy) }
    var calCtx by remember { mutableStateOf(p.calendarContext) }
    var autoVoice by remember { mutableStateOf(p.autoStartVoice) }
    var autoSave by remember { mutableStateOf(p.autoSaveVoice) }
    var handsFree by remember { mutableStateOf(p.handsFreeVoice) }
    var pendingRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    var autoRemind by remember { mutableStateOf(p.autoReminder) }
    var nudge by remember { mutableStateOf(p.morningNudge) }
    var nudgeMinutes by remember { mutableStateOf(p.morningMinutes) }
    var pickNudgeTime by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(p.eveningWrap) }
    var wrapMinutes by remember { mutableStateOf(p.eveningMinutes) }
    var pickWrapTime by remember { mutableStateOf(false) }
    var resurface by remember { mutableStateOf(p.resurfaceIdeas) }
    var calId by remember { mutableStateOf(p.calendarId) }
    var calendars by remember { mutableStateOf(CalendarHelper.listWritableCalendars(ctx)) }
    var hasCalPerm by remember { mutableStateOf(CalendarHelper.hasPermission(ctx)) }
    var calMenu by remember { mutableStateOf(false) }

    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCalPerm = CalendarHelper.hasPermission(ctx)
        calendars = CalendarHelper.listWritableCalendars(ctx)
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestore = uri
    }

    // Every change is kept the moment it is made; there is nothing to remember to save.
    fun keep() {
        p.apiKey = key; p.model = model; p.autoCalendar = autoCal; p.autoFolder = autoFolder; p.calendarContext = calCtx
        p.autoStartVoice = autoVoice; p.autoSaveVoice = autoSave; p.handsFreeVoice = handsFree; p.calendarId = calId
        p.autoReminder = autoRemind; p.morningNudge = nudge; p.morningMinutes = nudgeMinutes
        p.themeMode = Appearance.mode.name; p.dynamicColor = Appearance.dynamicColor
        p.reduceMotion = Motion.reduced
        p.palette = Appearance.palette.name; p.calmMode = Appearance.calm; p.textScale = Appearance.textScale
        p.eveningWrap = wrap; p.eveningMinutes = wrapMinutes; p.resurfaceIdeas = resurface
    }
    LaunchedEffect(
        key, model, autoCal, autoFolder, calCtx, autoVoice, autoSave, handsFree, calId, autoRemind, nudge, nudgeMinutes,
        Appearance.mode, Appearance.dynamicColor, Motion.reduced, wrap, wrapMinutes, resurface,
        Appearance.palette, Appearance.calm, Appearance.textScale,
    ) { keep() }
    LaunchedEffect(nudge, nudgeMinutes) { Reminders.scheduleMorning(ctx, p) }
    LaunchedEffect(wrap, wrapMinutes) { p.eveningWrap = wrap; p.eveningMinutes = wrapMinutes; Reminders.scheduleEvening(ctx, p) }
    fun leave() { keep(); onDone() }
    BackHandler { leave() }
    if (pickWrapTime) NudgeTimeDialog(wrapMinutes, title = "Evening wrap-up time", onPick = { wrapMinutes = it; pickWrapTime = false }, onDismiss = { pickWrapTime = false })
    if (pickNudgeTime) NudgeTimeDialog(nudgeMinutes, onPick = { nudgeMinutes = it; pickNudgeTime = false }, onDismiss = { pickNudgeTime = false })
    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup?") },
            text = { Text("This replaces your current notes, folders and rules with the ones in the backup file. Your API key is untouched.") },
            confirmButton = {
                TextButton(onClick = { vm.importBackup(uri); pendingRestore = null }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            },
        )
    }

    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            Text(
                "Changes save by themselves", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 16.dp),
            )
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 4.dp, top = 4.dp))

            // --- Capture ---
            SectionHeader("Capture")
            SettingsGroup {
                SwitchRow("Listen on open", autoVoice, icon = painterResource(R.drawable.ic_mic), subtitle = "Start listening as soon as the app opens") { autoVoice = it }
                GroupDivider()
                SwitchRow("Save when I tap stop", autoSave, icon = rememberVectorPainter(Icons.Default.Check), subtitle = "Voice keeps listening through pauses; tapping stop saves the note") { autoSave = it }
                GroupDivider()
                SwitchRow("Keep listening across long pauses", handsFree, icon = painterResource(R.drawable.ic_mic), subtitle = "Never auto-stop on silence — great for long brain dumps until you tap Stop") { handsFree = it }
            }

            // --- Reminders ---
            SectionHeader("Reminders")
            SettingsGroup {
                SwitchRow(
                    "Remind me automatically", autoRemind, icon = rememberVectorPainter(Icons.Default.Notifications),
                    subtitle = "A note with a date or time gets its reminder by itself",
                ) { autoRemind = it }
                GroupDivider()
                SwitchRow(
                    "Morning nudge", nudge, icon = painterResource(R.drawable.shell_clock),
                    subtitle = "One notification with what's due today. Silent on empty days",
                ) { nudge = it }
                if (nudge) {
                    GroupDivider()
                    val label = java.time.LocalTime.of(nudgeMinutes / 60, nudgeMinutes % 60)
                        .format(java.time.format.DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"))
                    SettingsRow(icon = null, title = "Nudge time", subtitle = null, onClick = { pickNudgeTime = true }) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SwitchRow(
                    "Evening wrap-up", wrap, icon = painterResource(R.drawable.shell_clock),
                    subtitle = "One notification with what got done and what to carry to tomorrow. Silent on empty days",
                ) { wrap = it }
                if (wrap) {
                    GroupDivider()
                    val wrapLabel = java.time.LocalTime.of(wrapMinutes / 60, wrapMinutes % 60)
                        .format(java.time.format.DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"))
                    SettingsRow(icon = null, title = "Wrap-up time", subtitle = null, onClick = { pickWrapTime = true }) {
                        Text(wrapLabel, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                    }
                }
                GroupDivider()
                SwitchRow(
                    "Bring back old ideas", resurface, icon = painterResource(R.drawable.shell_sparkle),
                    subtitle = "One idea from a month or more ago appears under Now each day",
                ) { resurface = it }
            }

            // --- Calendar ---
            SectionHeader("Calendar")
            SettingsGroup {
                if (!hasCalPerm) {
                    SettingsRow(
                        icon = rememberVectorPainter(Icons.Default.DateRange),
                        title = "Calendar access",
                        subtitle = "Lets Claude file dated notes as events",
                        onClick = { calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) },
                    ) {
                        FilledTonalButton(
                            onClick = { calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) },
                            shape = CircleShape,
                        ) { Text("Grant") }
                    }
                } else {
                    val current = calendars.firstOrNull { it.id == calId } ?: calendars.firstOrNull()
                    Box {
                        SettingsRow(
                            icon = rememberVectorPainter(Icons.Default.DateRange),
                            title = "Calendar",
                            subtitle = current?.let { "${it.name} · ${it.account}" } ?: "No writable calendar found",
                            onClick = { if (calendars.isNotEmpty()) calMenu = true },
                        ) { Icon(Icons.Default.KeyboardArrowDown, null, tint = scheme.onSurfaceVariant) }
                        DropdownMenu(
                            calMenu, { calMenu = false },
                            shape = MaterialTheme.shapes.medium,
                            containerColor = scheme.surfaceContainerLow,
                            offset = androidx.compose.ui.unit.DpOffset(56.dp, 0.dp),
                        ) {
                            calendars.forEach { c ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                            Text(c.account, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                        }
                                    },
                                    trailingIcon = { if (c.id == current?.id) Icon(Icons.Default.Check, null, tint = scheme.primary) },
                                    onClick = { calId = c.id; calMenu = false },
                                )
                            }
                        }
                    }
                }
                GroupDivider()
                SwitchRow("Add events automatically", autoCal, subtitle = "Dated events and deadlines go straight onto your calendar") { autoCal = it }
                GroupDivider()
                SwitchRow("Share my week with Claude", calCtx, subtitle = "Claude sees the next 7 days, so \"after my meeting\" just works") { calCtx = it }
            }

            // --- Appearance ---
            SectionHeader("Appearance")
            SettingsGroup {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_dark_mode), "Theme", null)
                    Spacer(Modifier.height(12.dp))
                    ThemeModePicker(Appearance.mode) { Appearance.mode = it }
                }
                GroupDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_palette), "Colour", if (Appearance.dynamicColor) "Wallpaper colors are on, so this waits" else Appearance.palette.label)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Palette.entries.forEach { pal ->
                            val selected = pal == Appearance.palette
                            Box(
                                Modifier.size(48.dp).clip(CircleShape)
                                    .selectable(selected = selected, role = Role.RadioButton) { Appearance.palette = pal }
                                    .semantics { contentDescription = pal.label },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(if (selected) 40.dp else 32.dp).clip(CircleShape).background(pal.swatch), contentAlignment = Alignment.Center) {
                                    if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
                GroupDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_chip), "Text size", null)
                    Spacer(Modifier.height(12.dp))
                    SegmentPicker(TEXT_SIZES.map { it.first }, TEXT_SIZES.indexOfFirst { it.second == Appearance.textScale }.coerceAtLeast(1)) {
                        if (Appearance.textScale != TEXT_SIZES[it].second) {
                            Appearance.textScale = TEXT_SIZES[it].second
                            p.textScale = Appearance.textScale
                            // The size belongs to the whole screen, so it is redrawn once with the new one.
                            (ctx as? android.app.Activity)?.recreate()
                        }
                    }
                }
                GroupDivider()
                SwitchRow(
                    "Low-stimulation mode", Appearance.calm, icon = painterResource(R.drawable.shell_dark_mode),
                    subtitle = "Quiet greys instead of colours, and nothing moves",
                ) { Appearance.calm = it; if (it) Motion.reduced = true }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    GroupDivider()
                    SwitchRow(
                        "Wallpaper colors", Appearance.dynamicColor, icon = painterResource(R.drawable.shell_palette),
                        subtitle = "Use your phone's Material You palette instead of QuickNote indigo",
                    ) { Appearance.dynamicColor = it }
                }
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SwitchRow(
                    "Reduce motion", Motion.reduced, icon = painterResource(R.drawable.shell_sparkle),
                    subtitle = if (Appearance.calm) "Always on in low-stimulation mode" else "Things appear in place instead of sliding, growing or bouncing",
                ) { if (!Appearance.calm) Motion.reduced = it }
            }

            // --- Your notes: the housekeeping that used to crowd the home screen's menu ---
            val allNotes by vm.notes.collectAsStateWithLifecycle()
            val waiting = allNotes.count { it.state != ProcessState.PROCESSED }
            val finished = allNotes.count { it.done }
            SectionHeader("Your notes")
            SettingsGroup {
                SettingsRow(
                    icon = painterResource(R.drawable.shell_export),
                    title = "Back up to file (.zip)",
                    subtitle = "Save all notes, photos, folders and rules in one file",
                    onClick = { backupPicker.launch("QuickNote-backup-${java.time.LocalDate.now()}.zip") },
                ) {}
                GroupDivider()
                SettingsRow(
                    icon = rememberVectorPainter(Icons.Default.Refresh),
                    title = "Restore from backup",
                    subtitle = "Bring back notes and photos from a QuickNote .zip backup",
                    onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) },
                ) {}
                GroupDivider()
                SettingsRow(
                    icon = painterResource(R.drawable.shell_export),
                    title = "Export as Markdown",
                    subtitle = "Share every note as one piece of text",
                    onClick = {
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_SUBJECT, "QuickNote export")
                            putExtra(android.content.Intent.EXTRA_TEXT, vm.exportMarkdown())
                        }, "Export notes"))
                    },
                ) {}
                GroupDivider()
                SettingsRow(
                    icon = painterResource(R.drawable.shell_sweep),
                    title = "Clear completed",
                    subtitle = if (finished > 0) "$finished finished note${if (finished == 1) "" else "s"} will move to Trash" else "No finished notes right now",
                    onClick = if (finished > 0) ({ vm.clearDone() }) else null,
                ) {}
                if (waiting > 0 && key.isNotBlank()) {
                    GroupDivider()
                    SettingsRow(
                        icon = rememberVectorPainter(Icons.Default.Refresh),
                        title = "Retry tidying",
                        subtitle = "$waiting note${if (waiting == 1) " is" else "s are"} still waiting to be cleaned up and filed",
                        onClick = { vm.processPending() },
                    ) {}
                }
            }

            // --- Claude connection: optional, so it sits below everything you use day to day ---
            val (monthCalls, monthUsd) = remember(allNotes, model) { p.monthUsage() }
            SectionHeader("Claude connection")
            SettingsGroup {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(
                        painterResource(R.drawable.shell_key), "Anthropic API key",
                        if (key.isBlank()) "Optional. With a key, Claude tidies and files each note" else "Connected. Stored only on this phone (excluded from cloud backup)",
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        key, { key = it }, singleLine = true,
                        placeholder = { Text("sk-ant-…") },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { if (key.isNotEmpty()) TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                        shape = MaterialTheme.shapes.medium,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        if (monthCalls > 0) {
                            val cost = if (monthUsd < 0.01) "< \$0.01" else "~\$${"%.2f".format(monthUsd)}"
                            "This month: $monthCalls call${if (monthCalls == 1) "" else "s"} · $cost (prompt caching on). Without a key your notes are still saved locally."
                        } else {
                            "Without a key your notes are still saved exactly as you write them. To get one, open console.anthropic.com, choose API Keys and create a key for one workspace."
                        },
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                GroupDivider()
                Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                    Box(Modifier.padding(horizontal = 16.dp)) { RowLabel(painterResource(R.drawable.shell_chip), "How carefully Claude tidies", null) }
                    Spacer(Modifier.height(6.dp))
                    val choices = buildList {
                        addAll(MODEL_CHOICES)
                        if (MODEL_CHOICES.none { it.id == model }) add(ModelChoice(model, "Custom", model))
                    }
                    choices.forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = c.id == model, role = Role.RadioButton) { model = c.id }
                                .padding(start = 16.dp, end = 16.dp).heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = c.id == model, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                                Text(c.about, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                GroupDivider()
                SwitchRow(
                    "File notes into folders automatically", autoFolder,
                    icon = painterResource(R.drawable.ic_folder),
                    subtitle = "Claude puts each new note in a folder, creating new folders when needed",
                ) { autoFolder = it }
                GroupDivider()
                SwitchRow(
                    "Split brain dumps", splitDumps,
                    icon = painterResource(R.drawable.shell_sparkle),
                    subtitle = "When one note holds several separate thoughts, each becomes its own linked note",
                ) { splitDumps = it; p.splitDumps = it }
                GroupDivider()
                SwitchRow(
                    "Weekly folder tidy", weeklyTidy,
                    icon = painterResource(R.drawable.ic_folder),
                    subtitle = "Once a week, offer to merge folders that mean the same thing. Nothing moves without your OK",
                ) { weeklyTidy = it; p.weeklyTidy = it }
                GroupDivider()
                SwitchRow(
                    "Remove empty folders", autoRemoveFolders,
                    icon = painterResource(R.drawable.ic_folder),
                    subtitle = "A folder goes away by itself once its last note leaves it. Folders with a keyword rule are kept",
                ) {
                    autoRemoveFolders = it
                    p.autoRemoveEmptyFolders = it
                    if (it) vm.removeEmptyFoldersNow()
                }
            }

            // --- App updates ---
            val updater = remember { AppUpdater.get(ctx) }
            val updates by updater.state.collectAsStateWithLifecycle()
            SectionHeader("App updates")
            SettingsGroup {
                SwitchRow(
                    "Check for updates automatically", updates.automatic,
                    icon = rememberVectorPainter(Icons.Default.Notifications),
                    subtitle = "Looks for a new version on GitHub when you open QuickNote, at most once a day",
                ) { updater.automatic(it) }
                GroupDivider()
                SettingsRow(
                    icon = rememberVectorPainter(Icons.Default.Refresh),
                    title = if (updates.checking) "Checking for updates…" else "Check for updates",
                    subtitle = "Installed version ${BuildConfig.VERSION_NAME}",
                    onClick = { updater.check() },
                ) {}
                updates.available?.let { a ->
                    GroupDivider()
                    SettingsRow(
                        icon = rememberVectorPainter(Icons.Default.KeyboardArrowDown),
                        title = "Update to ${a.version}",
                        subtitle = if (updates.phase == "ready") "Downloaded and ready to install" else "See what's new and download",
                        onClick = { updater.showSheet() },
                    ) {}
                }
            }
            if (updates.message.isNotBlank()) Text(
                updates.message, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
            )

            Text(
                "Tip: long-press the app icon for a \"Voice note\" shortcut, or share text from any app to QuickNote.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 24.dp).navigationBarsPadding(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NudgeTimeDialog(minutes: Int, title: String = "Morning nudge time", onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = minutes / 60, initialMinute = minutes % 60,
        is24Hour = android.text.format.DateFormat.is24HourFormat(ctx),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
        confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ThemeModePicker(mode: ThemeMode, onChange: (ThemeMode) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ThemeMode.entries.forEach { m ->
            val selected = m == mode
            val bg by androidx.compose.animation.animateColorAsState(
                if (selected) scheme.surfaceContainerLowest else Color.Transparent, androidx.compose.animation.core.tween(200), label = "seg")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(bg).clickable { onChange(m) },
                contentAlignment = Alignment.Center,
            ) {
                Text(m.label, style = MaterialTheme.typography.labelLarge, color = if (selected) scheme.onSurface else scheme.onSurfaceVariant)
            }
        }
    }
}

private val TEXT_SIZES = listOf("Small" to 0.9f, "Normal" to 1f, "Large" to 1.15f, "Largest" to 1.3f)

/** A row of choices where exactly one is picked. */
@Composable
private fun SegmentPicker(labels: List<String>, selected: Int, onChange: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (on) scheme.surfaceContainerLowest else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onChange(i) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onSurface else scheme.onSurfaceVariant, maxLines = 1) }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
)

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 0.08.em,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        modifier = Modifier.padding(start = 12.dp, top = 28.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
        Column(content = content)
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(start = 68.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
private fun IconBadge(icon: Painter) {
    Box(
        Modifier.size(36.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun RowLabel(icon: Painter, title: String, subtitle: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SettingsRow(
    icon: Painter?,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon); Spacer(Modifier.width(16.dp)) } else Spacer(Modifier.width(52.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, subtitle: String? = null, icon: Painter? = null, onChange: (Boolean) -> Unit) {
    SettingsRow(icon = icon, title = label, subtitle = subtitle, onClick = { onChange(!checked) }) {
        Switch(
            checked, onChange,
            colors = SwitchDefaults.colors(
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                uncheckedBorderColor = Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            ),
        )
    }
}

/** The model behind tidying, offered as a plain choice instead of an id to type. */
data class ModelChoice(val id: String, val name: String, val about: String)

val MODEL_CHOICES = listOf(
    ModelChoice("claude-haiku-5-5", "Quick", "Fastest and cheapest: fractions of a cent per note"),
    ModelChoice("claude-sonnet-5-5", "Balanced", "A little slower, better with long or messy notes"),
    ModelChoice("claude-opus-5-5", "Most careful", "Slowest and costs the most per note"),
)
