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
    val firstRun = remember { p.apiKey.isBlank() }
    var key by remember { mutableStateOf(p.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(p.model) }
    var autoCal by remember { mutableStateOf(p.autoCalendar) }
    var autoFolder by remember { mutableStateOf(p.autoFolder) }
    var calCtx by remember { mutableStateOf(p.calendarContext) }
    var autoVoice by remember { mutableStateOf(p.autoStartVoice) }
    var autoSave by remember { mutableStateOf(p.autoSaveVoice) }
    var autoRemind by remember { mutableStateOf(p.autoReminder) }
    var nudge by remember { mutableStateOf(p.morningNudge) }
    var nudgeMinutes by remember { mutableStateOf(p.morningMinutes) }
    var pickNudgeTime by remember { mutableStateOf(false) }
    var calId by remember { mutableStateOf(p.calendarId) }
    var calendars by remember { mutableStateOf(CalendarHelper.listWritableCalendars(ctx)) }
    var hasCalPerm by remember { mutableStateOf(CalendarHelper.hasPermission(ctx)) }
    var calMenu by remember { mutableStateOf(false) }

    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCalPerm = CalendarHelper.hasPermission(ctx)
        calendars = CalendarHelper.listWritableCalendars(ctx)
    }

    fun save() {
        p.apiKey = key; p.model = model; p.autoCalendar = autoCal; p.autoFolder = autoFolder; p.calendarContext = calCtx
        p.autoStartVoice = autoVoice; p.autoSaveVoice = autoSave; p.calendarId = calId
        p.autoReminder = autoRemind; p.morningNudge = nudge; p.morningMinutes = nudgeMinutes
        Reminders.scheduleMorning(ctx, p)
        p.themeMode = Appearance.mode.name; p.dynamicColor = Appearance.dynamicColor
        onDone()
    }
    BackHandler { save() }
    if (pickNudgeTime) NudgeTimeDialog(nudgeMinutes, onPick = { nudgeMinutes = it; pickNudgeTime = false }, onDismiss = { pickNudgeTime = false })

    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!firstRun) IconButton(onClick = { save() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { save() }) { Text(if (firstRun) "Skip for now" else "Done", style = MaterialTheme.typography.labelLarge) }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            if (firstRun) WelcomeHero() else {
                Text("Settings", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp))
            }

            // --- Claude ---
            SectionHeader("Claude")
            SettingsGroup {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_key), "Anthropic API key", if (key.isBlank()) "Needed to organize notes" else "Stored only on this phone")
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
                        "Create one at console.anthropic.com → API Keys.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                GroupDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_chip), "Model", "Default ${Prefs.DEFAULT_MODEL}: fast and cheap, fractions of a cent per note")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        model, { model = it }, singleLine = true,
                        shape = MaterialTheme.shapes.medium, colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SwitchRow(
                    "File notes into folders automatically", autoFolder,
                    icon = painterResource(R.drawable.ic_folder),
                    subtitle = "Claude puts each new note in a folder, creating new folders when needed",
                ) { autoFolder = it }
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

            // --- Capture ---
            SectionHeader("Capture")
            SettingsGroup {
                SwitchRow("Listen on open", autoVoice, icon = painterResource(R.drawable.ic_mic), subtitle = "Start listening as soon as the app opens") { autoVoice = it }
                GroupDivider()
                SwitchRow("Save when I tap stop", autoSave, icon = rememberVectorPainter(Icons.Default.Check), subtitle = "Voice keeps listening through pauses; tapping stop saves the note") { autoSave = it }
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

            // --- Appearance ---
            SectionHeader("Appearance")
            SettingsGroup {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    RowLabel(painterResource(R.drawable.shell_dark_mode), "Theme", null)
                    Spacer(Modifier.height(12.dp))
                    ThemeModePicker(Appearance.mode) { Appearance.mode = it }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    GroupDivider()
                    SwitchRow(
                        "Wallpaper colors", Appearance.dynamicColor, icon = painterResource(R.drawable.shell_palette),
                        subtitle = "Use your phone's Material You palette instead of QuickNote indigo",
                    ) { Appearance.dynamicColor = it }
                }
            }

            // --- Your notes: the housekeeping that used to crowd the home screen's menu ---
            val allNotes by vm.notes.collectAsStateWithLifecycle()
            val waiting = allNotes.count { it.state != ProcessState.PROCESSED }
            val finished = allNotes.count { it.done }
            SectionHeader("Your notes")
            SettingsGroup {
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
                if (waiting > 0) {
                    GroupDivider()
                    SettingsRow(
                        icon = rememberVectorPainter(Icons.Default.Refresh),
                        title = "Retry tidying",
                        subtitle = "$waiting note${if (waiting == 1) " is" else "s are"} still waiting to be cleaned up and filed",
                        onClick = { vm.processPending() },
                    ) {}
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
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 24.dp),
            )
        }

        // Sticky primary action
        Surface(color = scheme.background) {
            Button(
                onClick = { save() },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp),
            ) { Text(if (firstRun) "Get started" else "Save", style = MaterialTheme.typography.titleSmall) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NudgeTimeDialog(minutes: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = minutes / 60, initialMinute = minutes % 60,
        is24Hour = android.text.format.DateFormat.is24HourFormat(ctx),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("Morning nudge time", style = MaterialTheme.typography.titleMedium) },
        text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
        confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun WelcomeHero() {
    val dark = isAppInDarkTheme()
    val gradient = Brush.linearGradient(
        if (dark) listOf(Color(0xFF2B2A6B), Color(0xFF1B1A44)) else listOf(Color(0xFF3D3A9E), Color(0xFF2B2A6B)),
    )
    Box(Modifier.fillMaxWidth().padding(top = 4.dp).clip(MaterialTheme.shapes.extraLarge).background(gradient)) {
        Column(Modifier.padding(24.dp)) {
            Box(
                Modifier.size(52.dp).clip(MaterialTheme.shapes.medium).background(Color.White.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.shell_sparkle), null, tint = SparkColor, modifier = Modifier.size(30.dp)) }
            Spacer(Modifier.height(20.dp))
            Text("Welcome to QuickNote", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(
                "Say or type a thought and it's saved instantly. Claude tidies it up, sets a priority and puts dated things on your calendar.",
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f),
            )
            Spacer(Modifier.height(20.dp))
            listOf("Paste your Anthropic API key below", "Allow calendar access (optional)", "Start talking").forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(if (i == 0) SparkColor else Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = if (i == 0) Color(0xFF2B2A6B) else Color.White)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(s, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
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
