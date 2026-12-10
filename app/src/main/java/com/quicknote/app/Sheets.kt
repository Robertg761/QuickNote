package com.quicknote.app

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

// ---------------------------------------------------------------------------------------------
// Folder switcher: opened from the home title. Holds every folder action that used to crowd the
// home screen (new folder, AI organize, folders & rules).
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FolderSidebar(
    folders: List<String>,
    counts: Map<String, Int>,
    unfiled: Int,
    total: Int,
    selected: FolderFilter,
    onSelect: (FolderFilter) -> Unit,
    onFolderActions: (String) -> Unit,
    onNew: () -> Unit,
    onOrganize: () -> Unit,
    onManage: () -> Unit,
    onTidy: () -> Unit = {},
    onPick: () -> Unit = {},
    onPlanDay: () -> Unit = {},
    onTimeline: () -> Unit = {},
    onWeb: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    run {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(top = 16.dp, bottom = 16.dp)) {
            // The shortcuts that used to crowd the top of the home screen live here, above the folders.
            SidebarLabel("Go to")
            SheetAction(rememberVectorPainter(Icons.Default.PlayArrow), "Pick for me", tint = scheme.primary, onClick = onPick)
            SheetAction(painterResource(R.drawable.shell_sparkle), "Plan my day", tint = scheme.tertiary, onClick = onPlanDay)
            SheetAction(painterResource(R.drawable.shell_clock), "Timeline", onClick = onTimeline)
            SheetAction(painterResource(R.drawable.shell_web), "Idea web", tint = scheme.primary, onClick = onWeb)
            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = scheme.outlineVariant)
            SidebarLabel("Folders")
            FolderOption(rememberVectorPainter(Icons.Default.Home), "All notes", total, selected == FolderFilter.All) { onSelect(FolderFilter.All) }
            if (folders.isNotEmpty()) {
                FolderOption(painterResource(R.drawable.list_ic_note), "Unfiled", unfiled, selected == FolderFilter.Unfiled) { onSelect(FolderFilter.Unfiled) }
            }
            folders.forEach { f ->
                val isSel = selected is FolderFilter.In && selected.name.equals(f, ignoreCase = true)
                FolderOption(
                    painterResource(R.drawable.ic_folder), f, counts[f.lowercase()] ?: 0, isSel,
                    onLongClick = { onFolderActions(f) },
                    folder = f,
                ) { onSelect(FolderFilter.In(f)) }
            }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = scheme.outlineVariant)
            SheetAction(rememberVectorPainter(Icons.Default.Add), "New folder", onClick = onNew)
            SheetAction(painterResource(R.drawable.shell_sparkle), "Organize with AI", tint = scheme.tertiary, onClick = onOrganize)
            if (folders.size >= 2) SheetAction(painterResource(R.drawable.ic_folder), "Tidy folders", tint = scheme.tertiary, onClick = onTidy)
            if (folders.isNotEmpty()) SheetAction(rememberVectorPainter(Icons.Default.Settings), "Folders & rules", onClick = onManage)
        }
    }
}

@Composable
private fun SidebarLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderOption(
    icon: androidx.compose.ui.graphics.painter.Painter,
    label: String,
    count: Int,
    selected: Boolean,
    onLongClick: (() -> Unit)? = null,
    /** A real folder's name, so its colour or emoji is shown in place of the plain icon. */
    folder: String? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg by androidx.compose.animation.animateColorAsState(
        if (selected) scheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent, label = "folderBg")
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(MaterialTheme.shapes.medium).background(bg)
            .combinedClickable(onClick = onClick, onClickLabel = "Show $label", onLongClick = onLongClick, onLongClickLabel = onLongClick?.let { "Rename or delete" })
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folder != null) {
            val styles = LocalFolderStyles.current
            if (folderStyleOf(folder, styles).emoji != null) FolderMark(folder, size = 20.dp)
            else Icon(icon, null, Modifier.size(20.dp), tint = folderColorOf(folder, styles))
        } else {
            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Text(
            label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        if (onLongClick != null) {
            IconButton(onClick = onLongClick, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.MoreVert, "Folder options for $label", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.painter.Painter,
    label: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

// ---------------------------------------------------------------------------------------------
// "Later": what a left swipe on a note opens. One tap gives the note a new day.
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveLaterSheet(title: String, hasDate: Boolean, onPick: (Long) -> Unit, onNoDate: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Text("Move to", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 12.dp))
            Text(
                title, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp),
            )
            val clock = painterResource(R.drawable.list_ic_schedule)
            SheetAction(clock, "Later today", tint = scheme.tertiary) { onPick(0) }
            SheetAction(clock, "Tomorrow", tint = scheme.tertiary) { onPick(1) }
            SheetAction(clock, "Next week", tint = scheme.tertiary) { onPick(7) }
            if (hasDate) SheetAction(rememberVectorPainter(Icons.Default.Close), "No date, just keep it") { onNoDate() }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Small dialogs
// ---------------------------------------------------------------------------------------------

@Composable
fun TextInputDialog(
    title: String,
    initial: String = "",
    placeholder: String = "",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true,
                placeholder = { Text(placeholder) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Long-press a folder: give it a colour or an emoji, rename it or delete it. */
@Composable
fun FolderActionsDialog(
    folder: String,
    count: Int,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onStyle: (FolderStyle) -> Unit = {},
) {
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        TextInputDialog("Rename folder", initial = folder, onDismiss = onDismiss) { onRename(it) }
        return
    }
    val scheme = MaterialTheme.colorScheme
    val styles = LocalFolderStyles.current
    val style = folderStyleOf(folder, styles)
    val current = folderColorOf(folder, styles)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            if (style.emoji != null) FolderMark(folder, size = 26.dp)
            else Icon(painterResource(R.drawable.ic_folder), null, tint = current)
        },
        title = { Text(folder) },
        text = {
            Column {
                Text("Colour", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                // Two rows of four, so every swatch is a comfortable 44dp target.
                val names = listOf("Indigo", "Blue", "Green", "Olive", "Orange", "Red", "Pink", "Purple")
                FolderPalette.indices.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEach { i ->
                            val c = FolderPalette[i]
                            val picked = c == current
                            Box(
                                Modifier.size(44.dp).clip(CircleShape)
                                    .background(if (picked) c.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .selectable(selected = picked, role = androidx.compose.ui.semantics.Role.RadioButton) { onStyle(style.copy(color = i)) }
                                    .semantics { contentDescription = names.getOrElse(i) { "Colour ${i + 1}" } },
                                contentAlignment = Alignment.Center,
                            ) { Box(Modifier.size(if (picked) 22.dp else 26.dp).clip(CircleShape).background(c)) }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Emoji", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    var emoji by remember(folder) { mutableStateOf(style.emoji ?: "") }
                    OutlinedTextField(
                        value = emoji,
                        onValueChange = { v ->
                            emoji = if (v.isBlank()) "" else NotesViewModel.lastGrapheme(v.trim())
                            onStyle(style.copy(emoji = emoji.ifBlank { null }))
                        },
                        singleLine = true,
                        placeholder = { Text("None") },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.width(96.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Optional. Shown in place of the coloured dot.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "$count note${if (count == 1) "" else "s"}. Deleting the folder keeps its notes; they just become unfiled.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
                TextButton(onClick = { renaming = true }) { Text("Rename") }
            }
        },
    )
}

/** Pick a folder for one note. */
@Composable
fun MoveToFolderDialog(current: String?, folders: List<String>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("New folder", placeholder = "e.g. App ideas", confirmLabel = "Create & move", onDismiss = onDismiss) { onPick(it) }
        return
    }
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("Move to folder", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                @Composable
                fun row(label: String, selected: Boolean, icon: androidx.compose.ui.graphics.painter.Painter, onClick: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, null, tint = if (selected) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (selected) Icon(Icons.Default.Check, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
                folders.forEach { f -> row(f, f.equals(current, ignoreCase = true), painterResource(R.drawable.ic_folder)) { onPick(f) } }
                row("No folder", current == null, rememberVectorPainter(Icons.Default.Clear)) { onPick(null) }
                row("New folder…", false, rememberVectorPainter(Icons.Default.Add)) { creating = true }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------------------------------------
// Reminders
// ---------------------------------------------------------------------------------------------

private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Quick reminder choices plus a date and time picker. Asks for notification permission first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(n: Note, onDismiss: () -> Unit, onSet: (Long?) -> Unit, onRepeat: ((Repeat?) -> Unit)? = null) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var pickDate by remember { mutableStateOf(false) }
    var pickTimeFor by remember { mutableStateOf<LocalDate?>(null) }
    var pendingAt by remember { mutableStateOf<Long?>(null) }
    val is24h = remember { DateFormat.is24HourFormat(ctx) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingAt?.let(onSet)
    }
    fun choose(at: Long) {
        if (!Reminders.canNotify(ctx) && Build.VERSION.SDK_INT >= 33) {
            pendingAt = at
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else onSet(at)
    }

    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val options = buildList {
        n.dueLocalDate?.let { d ->
            val t = n.dueLocalTime
            val at = if (t != null) d.atTime(t).minusMinutes(15) else d.atTime(9, 0)
            if (at.isAfter(now)) add((if (t != null) "15 min before it's due" else "Morning it's due (9 AM)") to at)
        }
        add("In 1 hour" to now.plusHours(1).withSecond(0).withNano(0))
        val evening = today.atTime(18, 0)
        if (evening.isAfter(now.plusMinutes(30))) add("This evening (6 PM)" to evening)
        add("Tomorrow morning (9 AM)" to today.plusDays(1).atTime(9, 0))
        add("Next Monday (9 AM)" to today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(9, 0))
    }

    if (!pickDate && pickTimeFor == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            shape = MaterialTheme.shapes.extraLarge,
            icon = { Icon(Icons.Default.Notifications, null) },
            title = { Text("Remind me", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    n.reminderAt?.let {
                        Text(
                            "Currently: ${reminderLabel(it)}",
                            style = MaterialTheme.typography.bodyMedium, color = scheme.primary,
                            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                        )
                    }
                    options.forEach { (label, at) ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { choose(at.millis()) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(reminderLabel(at.millis()), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { pickDate = true }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.DateRange, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text("Pick date & time…", style = MaterialTheme.typography.bodyLarge)
                    }
                    if (onRepeat != null) {
                        // Comes back by itself after it's ticked off: no need to write it down again.
                        val current = Repeats.of(n)
                        Text(
                            "Repeat", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp),
                        )
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf<Repeat?>(null) + Repeat.entries).forEach { r ->
                                val selected = r == current
                                Box(
                                    Modifier.height(44.dp).clip(CircleShape)
                                        .background(if (selected) scheme.primary.copy(alpha = 0.14f) else scheme.surfaceContainerHighest)
                                        .selectable(selected = selected, role = Role.RadioButton) { onRepeat(r) }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(r?.short ?: "Never", style = MaterialTheme.typography.labelLarge, color = if (selected) scheme.primary else scheme.onSurface)
                                }
                            }
                        }
                        if (current != null) Text(
                            "When you tick it off it comes back: ${current.label.lowercase()}." + (if (n.dueDate != null && n.reminderAt == null) " It starts " + (dueLabel(n)?.lowercase() ?: "today") + "." else ""),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, top = 6.dp),
                        )
                    }
                    if (!Reminders.canNotify(ctx) && Build.VERSION.SDK_INT >= 33) {
                        Text(
                            "QuickNote will ask to send notifications so it can remind you.",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                if (n.reminderAt != null) {
                    TextButton(onClick = { onSet(null) }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text("Remove reminder") }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (n.dueLocalDate ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { pickTimeFor = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Back") } },
            shape = MaterialTheme.shapes.extraLarge,
        ) { DatePicker(state, showModeToggle = false) }
    }

    pickTimeFor?.let { day ->
        val t = n.dueLocalTime ?: LocalTime.of(9, 0)
        val state = rememberTimePickerState(initialHour = t.hour, initialMinute = t.minute, is24Hour = is24h)
        AlertDialog(
            onDismissRequest = { pickTimeFor = null },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("Time", style = MaterialTheme.typography.titleMedium) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
            confirmButton = {
                TextButton(onClick = {
                    val at = day.atTime(state.hour, state.minute)
                    pickTimeFor = null
                    if (at.isAfter(LocalDateTime.now())) choose(at.millis())
                }) { Text("Set reminder") }
            },
            dismissButton = { TextButton(onClick = { pickTimeFor = null }) { Text("Back") } },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Search filters
// ---------------------------------------------------------------------------------------------

private val categoryChoices = listOf("task", "event", "reminder", "idea", "note", "shopping", "journal")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(filters: SearchFilters, allTags: List<String>, onChange: (SearchFilters) -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (!filters.isEmpty) TextButton(onClick = { onChange(SearchFilters()) }) { Text("Clear all") }
            }

            @Composable
            fun label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

            label("Show only")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filters.withReminder, { onChange(filters.copy(withReminder = !filters.withReminder)) },
                    label = { Text("Has reminder") }, leadingIcon = { Icon(Icons.Default.Notifications, null, Modifier.size(18.dp)) })
                FilterChip(filters.withDate, { onChange(filters.copy(withDate = !filters.withDate)) },
                    label = { Text("Has a date") }, leadingIcon = { Icon(Icons.Default.DateRange, null, Modifier.size(18.dp)) })
            }

            label("Priority")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Priority.entries.forEach { p ->
                    val on = p in filters.priorities
                    FilterChip(on, { onChange(filters.copy(priorities = if (on) filters.priorities - p else filters.priorities + p)) },
                        label = { Text(p.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(p.color())) })
                }
            }

            label("Type")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categoryChoices.forEach { c ->
                    val on = c in filters.categories
                    FilterChip(on, { onChange(filters.copy(categories = if (on) filters.categories - c else filters.categories + c)) },
                        label = { Text(c.replaceFirstChar { it.uppercase() }) })
                }
            }

            if (allTags.isNotEmpty()) {
                label("Tags")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allTags.forEach { t ->
                        val on = t in filters.tags
                        FilterChip(on, { onChange(filters.copy(tags = if (on) filters.tags - t else filters.tags + t)) },
                            label = { Text("#$t") })
                    }
                }
            }

            Text(
                "Search tips: every word must match. #idea matches a tag, folder:work searches one folder.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// AI organize: review the plan before anything moves
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeSheet(plan: OrganizePlan, notes: List<Note>, onApply: () -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val byId = remember(notes) { notes.associateBy { it.id } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.shell_sparkle), null, tint = scheme.tertiary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Organize with AI", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(12.dp))
            when {
                plan.loading -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 24.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("Claude is sorting your unfiled notes into folders…", style = MaterialTheme.typography.bodyMedium)
                }
                plan.error != null -> {
                    Text(plan.error, style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("Close") }
                        Button(onClick = onRetry, shape = CircleShape) { Text("Try again") }
                    }
                }
                else -> {
                    val total = plan.groups.values.sumOf { it.size }
                    Text(
                        "Here's the plan for $total note${if (total == 1) "" else "s"}. Nothing moves until you tap Apply.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                    Column(Modifier.weight(1f, fill = false).heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
                        plan.groups.forEach { (folder, ids) ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) {
                                Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(18.dp), tint = scheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(folder, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (folder in plan.newFolders) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "NEW", style = MaterialTheme.typography.labelSmall, color = scheme.onTertiaryContainer,
                                        modifier = Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            ids.mapNotNull { byId[it] }.forEach { n ->
                                Text(
                                    "• ${n.displayTitle}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 26.dp, top = 2.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onApply, shape = CircleShape) { Text("Apply") }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Folder tidy: merge look-alike folders, each one ticked off by the user first
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderTidySheet(tidy: FolderTidy, onApply: (List<FolderMerge>) -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // Every suggestion starts ticked; untick the ones that should stay apart.
    var kept by remember(tidy.merges) { mutableStateOf(tidy.merges.indices.toSet()) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_folder), null, tint = scheme.tertiary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Tidy folders", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(12.dp))
            when {
                tidy.loading -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 24.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("Looking for folders that mean the same thing…", style = MaterialTheme.typography.bodyMedium)
                }
                tidy.error != null -> {
                    Text(tidy.error, style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("Close") }
                        Button(onClick = onRetry, shape = CircleShape) { Text("Try again") }
                    }
                }
                tidy.merges.isEmpty() -> {
                    Text("Your folders are already tidy. Nothing to merge.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = onDismiss, shape = CircleShape) { Text("Done") }
                    }
                }
                else -> {
                    Text(
                        "These folders look like they belong together. Untick any you want to keep apart. Nothing moves until you tap Merge.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                    Column(Modifier.weight(1f, fill = false).heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                        tidy.merges.forEachIndexed { i, m ->
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                    .clickable { kept = if (i in kept) kept - i else kept + i }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Checkbox(checked = i in kept, onCheckedChange = { kept = if (it) kept + i else kept - i })
                                Spacer(Modifier.width(4.dp))
                                Column(Modifier.weight(1f).padding(top = 10.dp)) {
                                    Text(
                                        m.from.joinToString(", ") + "  →  " + m.into,
                                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                    )
                                    if (m.why.isNotBlank()) Text(m.why, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text("Not now") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onApply(tidy.merges.filterIndexed { i, _ -> i in kept }) },
                            enabled = kept.isNotEmpty(), shape = CircleShape,
                        ) { Text("Merge") }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Manage folders and keyword rules
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageFoldersSheet(vm: NotesViewModel, folders: List<String>, counts: Map<String, Int>, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val rules by vm.rules.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var keyword by remember { mutableStateOf("") }
    var ruleFolder by remember { mutableStateOf(folders.firstOrNull() ?: "") }
    var folderMenu by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Folders", style = MaterialTheme.typography.titleLarge)
            Text("Tap a folder to rename or delete it.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            folders.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { editing = f }.padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(20.dp), tint = scheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(f, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${counts[f.lowercase()] ?: 0}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(20.dp))
            Text("Auto-file rules", style = MaterialTheme.typography.titleLarge)
            Text(
                "New notes that mention a word go straight into a folder. No AI involved. Use #tag to match a tag.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            rules.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("“${r.keyword}”", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text("  →  ", color = scheme.onSurfaceVariant)
                    Text(r.folder, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { vm.removeRule(r) }) { Icon(Icons.Default.Close, "Remove rule", tint = scheme.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    keyword, { keyword = it }, singleLine = true, placeholder = { Text("Word or #tag") },
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f),
                )
                Text("  →  ", color = scheme.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { folderMenu = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Text(ruleFolder.ifBlank { "Folder" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(folderMenu, { folderMenu = false }) {
                        folders.forEach { f -> DropdownMenuItem(text = { Text(f) }, onClick = { ruleFolder = f; folderMenu = false }) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = keyword.isNotBlank() && ruleFolder.isNotBlank(),
                onClick = { vm.addRule(keyword, ruleFolder); keyword = ""; vm.applyRulesToUnfiled() },
                shape = CircleShape, modifier = Modifier.align(Alignment.End),
            ) { Text("Add rule") }
        }
    }

    editing?.let { f ->
        FolderActionsDialog(
            folder = f, count = counts[f.lowercase()] ?: 0,
            onDismiss = { editing = null },
            onRename = { vm.renameFolder(f, it); editing = null },
            onDelete = { vm.deleteFolder(f); editing = null },
            onStyle = { vm.setFolderStyle(f, it) },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Trash: deleted notes wait here for 30 days, so deleting is never a decision to worry about.
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashSheet(
    notes: List<Note>,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onEmpty: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var confirmEmpty by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Trash", style = MaterialTheme.typography.titleLarge)
            Text(
                "Deleted notes stay here for ${NotesViewModel.TRASH_DAYS} days, then go for good.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (notes.isEmpty()) {
                Text(
                    "Nothing in Trash.", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            notes.forEach { n ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(n.displayTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val days = n.deletedAt?.let { ((System.currentTimeMillis() - it) / (24L * 60 * 60 * 1000)).toInt() } ?: 0
                        val left = (NotesViewModel.TRASH_DAYS - days).coerceAtLeast(1)
                        Text(
                            "$left day${if (left == 1) "" else "s"} left",
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onRestore(n.id) }) { Text("Restore") }
                    IconButton(onClick = { onDeleteForever(n.id) }) { Icon(Icons.Default.Close, "Delete forever", tint = scheme.onSurfaceVariant) }
                }
            }
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { confirmEmpty = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    modifier = Modifier.align(Alignment.End),
                ) { Text("Empty Trash") }
            }
        }
    }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("Empty Trash?") },
            text = { Text("${notes.size} note${if (notes.size == 1) "" else "s"} will be deleted for good. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmEmpty = false; onEmpty() }) { Text("Delete for good", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Keep") } },
        )
    }
}
