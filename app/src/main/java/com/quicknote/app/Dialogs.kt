package com.quicknote.app

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

private val sheetDateFmt = DateTimeFormatter.ofPattern("EEE, MMM d")

private fun friendlyDate(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> d.format(if (d.year == today.year) sheetDateFmt else DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }
}

// ---------------------------------------------------------------------------------------------
// Edit note sheet
// ---------------------------------------------------------------------------------------------

/** Edit sheet for a note. Name kept from the old dialog so callers don't change. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditDialog(n: Note, onDismiss: () -> Unit, onSave: (Note) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme

    var title by remember { mutableStateOf(n.displayTitle) }
    var body by remember { mutableStateOf(n.displayBody) }
    var priority by remember { mutableStateOf(n.priority) }
    var date by remember { mutableStateOf(n.dueLocalDate) }
    var time by remember { mutableStateOf(n.dueLocalTime) }
    val tags = remember { mutableStateListOf<String>().apply { addAll(n.tags) } }
    var tagInput by remember { mutableStateOf("") }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val is24h = remember { DateFormat.is24HourFormat(ctx) }
    val timeFmt = remember(is24h) { DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a") }

    fun commitTagInput() {
        tagInput.split(",").map { it.trim().trimStart('#').lowercase() }.filter { it.isNotEmpty() && it !in tags }.forEach { tags.add(it) }
        tagInput = ""
    }

    fun close(after: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { after() }
    }

    fun save() {
        commitTagInput()
        val edited = n.copy(
            title = title.trim(), body = body.trim(), priority = priority,
            dueDate = date?.toString(), dueTime = time?.format(DateTimeFormatter.ofPattern("HH:mm")),
            tags = tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct(),
        )
        close { onSave(edited) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp), bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp)),
        containerColor = scheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Edit note", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { close(onDismiss) }) { Text("Cancel") }
                Spacer(Modifier.width(4.dp))
                Button(onClick = { save() }, shape = CircleShape, contentPadding = PaddingValues(horizontal = 20.dp)) { Text("Save") }
            }
            Spacer(Modifier.height(12.dp))

            // Title and body, borderless like a document
            PlainField(
                value = title, onValueChange = { title = it }, placeholder = "Title",
                style = MaterialTheme.typography.headlineSmall,
                capitalization = KeyboardCapitalization.Sentences,
            )
            Spacer(Modifier.height(10.dp))
            PlainField(
                value = body, onValueChange = { body = it }, placeholder = "Add details…",
                style = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurfaceVariant),
                capitalization = KeyboardCapitalization.Sentences,
                singleLine = false,
                modifier = Modifier.heightIn(min = 72.dp),
            )

            SectionLabel("Priority")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Priority.entries.forEachIndexed { i, p ->
                    SegmentedButton(
                        selected = priority == p,
                        onClick = { priority = p },
                        shape = SegmentedButtonDefaults.itemShape(i, Priority.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = p.color().copy(alpha = 0.16f),
                            activeContentColor = scheme.onSurface,
                            activeBorderColor = p.color().copy(alpha = 0.6f),
                            inactiveContainerColor = Color.Transparent,
                            inactiveContentColor = scheme.onSurfaceVariant,
                            inactiveBorderColor = scheme.outlineVariant,
                        ),
                        icon = { Box(Modifier.size(10.dp).clip(CircleShape).background(p.color())) },
                    ) { Text(p.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge) }
                }
            }

            SectionLabel("When")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetChip(
                    label = date?.let { friendlyDate(it) } ?: "Add date",
                    selected = date != null,
                    leading = { Icon(Icons.Default.DateRange, null, Modifier.size(18.dp)) },
                    onClick = { pickDate = true },
                )
                SheetChip(
                    label = time?.format(timeFmt) ?: "Add time",
                    selected = time != null,
                    leading = { Icon(painterResource(R.drawable.shell_clock), null, Modifier.size(18.dp)) },
                    onClick = { pickTime = true },
                )
                if (date != null || time != null) {
                    SheetChip(label = "Clear", selected = false, leading = { Icon(Icons.Default.Clear, null, Modifier.size(18.dp)) }) {
                        date = null; time = null
                    }
                }
            }
            AnimatedVisibility(date == null) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val today = LocalDate.now()
                    QuickDate("Today") { date = today }
                    QuickDate("Tomorrow") { date = today.plusDays(1) }
                    QuickDate("Next week") { date = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) }
                }
            }

            SectionLabel("Tags")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.animateContentSize(tween(180)),
            ) {
                tags.forEach { t ->
                    InputChip(
                        selected = false,
                        onClick = { tags.remove(t) },
                        label = { Text("#$t") },
                        trailingIcon = { Icon(Icons.Default.Close, "Remove $t", Modifier.size(16.dp)) },
                        shape = CircleShape,
                        colors = InputChipDefaults.inputChipColors(containerColor = scheme.secondaryContainer, labelColor = scheme.onSecondaryContainer, trailingIconColor = scheme.onSecondaryContainer),
                        border = null,
                    )
                }
                Row(
                    Modifier.height(32.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(start = 10.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.shell_tag), null, Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.widthIn(min = 72.dp, max = 200.dp), contentAlignment = Alignment.CenterStart) {
                        if (tagInput.isEmpty()) Text("Add tag", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                        BasicTextField(
                            value = tagInput,
                            onValueChange = { v -> if (v.endsWith(",") || v.endsWith(" ")) { tagInput = v; commitTagInput() } else tagInput = v },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.labelLarge.copy(color = scheme.onSurface),
                            cursorBrush = SolidColor(scheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { commitTagInput() }),
                            modifier = Modifier.width(IntrinsicSize.Min).widthIn(min = 72.dp),
                        )
                    }
                }
            }

            if (n.body.isNotBlank() && n.rawText != n.body) {
                SectionLabel("Original")
                Text("“${n.rawText}”", style = MaterialTheme.typography.bodyMedium, color = scheme.outline)
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
            shape = MaterialTheme.shapes.extraLarge,
        ) { DatePicker(state, showModeToggle = false) }
    }

    if (pickTime) {
        val t = time ?: LocalTime.of(9, 0)
        val state = rememberTimePickerState(initialHour = t.hour, initialMinute = t.minute, is24Hour = is24h)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = scheme.surfaceContainerLow,
            title = { Text("Set time", style = MaterialTheme.typography.titleMedium) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
            confirmButton = {
                TextButton(onClick = {
                    time = LocalTime.of(state.hour, state.minute)
                    if (date == null) date = LocalDate.now()
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    capitalization: KeyboardCapitalization,
    singleLine: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val textStyle = if (style.color == Color.Unspecified) style.copy(color = scheme.onSurface) else style
    BasicTextField(
        value = value, onValueChange = onValueChange, singleLine = singleLine,
        textStyle = textStyle,
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = capitalization),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = textStyle.copy(color = scheme.onSurfaceVariant.copy(alpha = 0.6f)))
                inner()
            }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
    )
}

@Composable
private fun SheetChip(label: String, selected: Boolean, leading: @Composable () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
    ) {
        Row(Modifier.height(36.dp).padding(start = 12.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun QuickDate(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Plan my day sheet
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingSheet(briefing: Briefing, onClose: () -> Unit, onSave: (String) -> Unit, onRetry: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    fun close(after: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { after() } }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        containerColor = scheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(scheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.shell_sparkle), null, tint = scheme.tertiary, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Your day", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))

            val stateKey = when { briefing.loading -> 0; briefing.error != null -> 1; else -> 2 }
            AnimatedContent(stateKey, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) }, label = "briefing") { k ->
                when (k) {
                    0 -> BriefingLoading()
                    1 -> Surface(shape = MaterialTheme.shapes.medium, color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Default.Warning, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(briefing.error.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    else -> Column(
                        Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    ) { BriefingText(briefing.text.orEmpty()) }
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { close(onClose) }, shape = CircleShape, modifier = Modifier.weight(1f).height(48.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
                ) { Text("Close") }
                when {
                    briefing.text != null -> Button(
                        onClick = { val t = briefing.text; close { onSave(t) } },
                        shape = CircleShape, modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Save as note") }
                    briefing.error != null -> Button(onClick = onRetry, shape = CircleShape, modifier = Modifier.weight(1f).height(48.dp)) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun BriefingLoading() {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.35f, 0.8f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha",
    )
    val bar = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(10.dp))
            Text("Looking at your calendar and notes…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(20.dp))
        listOf(0.35f, 0.9f, 0.75f, 0f, 0.3f, 0.85f, 0.6f).forEach { w ->
            if (w == 0f) Spacer(Modifier.height(14.dp))
            else Box(
                Modifier.padding(vertical = 5.dp).fillMaxWidth(w).height(12.dp).clip(CircleShape)
                    .graphicsLayer { alpha = pulse }.background(bar)
            )
        }
    }
}

/** Renders the briefing's plain text: label lines become section headers, "- " lines become bullets. */
@Composable
private fun BriefingText(text: String) {
    val scheme = MaterialTheme.colorScheme
    val lines = text.lines().map { it.trimEnd() }
    var first = true
    lines.forEach { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                Row(Modifier.padding(vertical = 4.dp)) {
                    Box(Modifier.padding(top = 9.dp).size(6.dp).clip(CircleShape).background(scheme.primary.copy(alpha = 0.7f)))
                    Spacer(Modifier.width(12.dp))
                    Text(inlineBold(line.drop(2).trim()), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                }
            }
            line.removePrefix("#").trim().let { it.length <= 48 && !it.endsWith(".") } && !line.first().isDigit() -> {
                Text(
                    line.trimStart('#', ' ').removeSuffix(":"),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.primary,
                    modifier = Modifier.padding(top = if (first) 0.dp else 18.dp, bottom = 4.dp),
                )
            }
            else -> Text(inlineBold(line), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface, modifier = Modifier.padding(vertical = 4.dp))
        }
        if (line.isNotEmpty()) first = false
    }
}

private fun inlineBold(s: String): AnnotatedString = buildAnnotatedString {
    val parts = s.split("**")
    parts.forEachIndexed { i, p -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(p) } else append(p) }
}
