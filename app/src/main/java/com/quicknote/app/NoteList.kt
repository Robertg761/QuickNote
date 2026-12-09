package com.quicknote.app

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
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

// ---------------------------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------------------------

private enum class Section(val title: String) {
    INBOX("Just captured"),
    OVERDUE("Overdue"),
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    WEEK("This week"),
    HIGH("High priority"),
    LATER("Later"),
    ANYTIME("Anytime"),
    DONE("Done"),
}

private fun sectionOf(n: Note, today: LocalDate): Section {
    if (n.done) return Section.DONE
    // Brand-new captures that Claude hasn't organized yet (re-runs of organized notes stay put).
    if (n.state != ProcessState.PROCESSED && n.title.isBlank()) return Section.INBOX
    val d = n.dueLocalDate
    if (d != null) {
        val days = ChronoUnit.DAYS.between(today, d)
        return when {
            days < 0 -> Section.OVERDUE
            days == 0L -> Section.TODAY
            days == 1L -> Section.TOMORROW
            days <= 6 -> Section.WEEK
            else -> Section.LATER
        }
    }
    return if (n.priority == Priority.HIGH) Section.HIGH else Section.ANYTIME
}

private val datedSections = setOf(Section.OVERDUE, Section.TODAY, Section.TOMORROW, Section.WEEK, Section.LATER)

private fun groupNotes(notes: List<Note>, today: LocalDate): List<Pair<Section, List<Note>>> {
    val bySection = notes.groupBy { sectionOf(it, today) }
    return Section.entries.mapNotNull { s ->
        val list = bySection[s] ?: return@mapNotNull null
        val ordered = if (s in datedSections) list.sortedWith(
            compareBy<Note> { it.dueLocalDate }
                .thenBy(nullsLast()) { it.dueLocalTime }
                .thenBy { it.priority.ordinal }
        ) else list // keep NotesViewModel ordering
        s to ordered
    }
}

// ---------------------------------------------------------------------------------------------
// Public list
// ---------------------------------------------------------------------------------------------

/**
 * The notes list. `notes` are already filtered and sorted. Adds its own 16dp side gutter on top
 * of [contentPadding] (use contentPadding for insets / room for FABs, etc.).
 */
@Composable
fun NotesList(
    notes: List<Note>,
    grouped: Boolean,
    vm: NotesViewModel,
    onEdit: (Note) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val ld = LocalLayoutDirection.current
    val padding = PaddingValues(
        start = contentPadding.calculateStartPadding(ld) + 16.dp,
        end = contentPadding.calculateEndPadding(ld) + 16.dp,
        top = contentPadding.calculateTopPadding() + 4.dp,
        bottom = contentPadding.calculateBottomPadding() + 32.dp,
    )

    if (notes.isEmpty()) {
        EmptyState(modifier.fillMaxSize().padding(padding))
        return
    }

    var doneExpanded by rememberSaveable { mutableStateOf(false) }
    val today = remember(notes) { LocalDate.now() }
    val groups = remember(notes, grouped, today) { if (grouped) groupNotes(notes, today) else emptyList() }

    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = padding) {
        if (!grouped) {
            noteItems(notes, vm, onEdit)
        } else {
            groups.forEachIndexed { index, (section, list) ->
                val collapsible = section == Section.DONE
                item(key = "header_${section.name}", contentType = "header") {
                    SectionHeader(
                        section = section,
                        count = list.size,
                        first = index == 0,
                        expanded = if (collapsible) doneExpanded else null,
                        onToggle = if (collapsible) ({ doneExpanded = !doneExpanded }) else null,
                        modifier = Modifier.animateItem(),
                    )
                }
                if (!collapsible || doneExpanded) noteItems(list, vm, onEdit)
            }
        }
    }
}

private fun LazyListScope.noteItems(list: List<Note>, vm: NotesViewModel, onEdit: (Note) -> Unit) {
    items(list, key = { it.id }, contentType = { "note" }) { n ->
        SwipeableNote(
            n = n, vm = vm, onEdit = { onEdit(n) },
            modifier = Modifier.animateItem().padding(vertical = 4.dp),
        )
    }
}

/** Backwards-compatible single card (no swipe). Prefer [NotesList]. */
@Composable
fun NoteCard(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    NoteItem(n, vm, onEdit)
}

// ---------------------------------------------------------------------------------------------
// Section header and empty state
// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionHeader(
    section: Section,
    count: Int,
    first: Boolean,
    expanded: Boolean?,
    onToggle: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val accent = when (section) {
        Section.OVERDUE -> cs.error
        Section.TODAY -> cs.primary
        Section.HIGH -> HighColor
        Section.INBOX -> cs.tertiary
        else -> cs.onSurface
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = if (first) 8.dp else 24.dp, bottom = 6.dp)
            .clip(MaterialTheme.shapes.small)
            .then(if (onToggle != null) Modifier.clickable(role = Role.Button, onClick = onToggle) else Modifier)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (section == Section.OVERDUE || section == Section.TODAY || section == Section.HIGH) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            section.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier
                .clip(CircleShape)
                .background(cs.surfaceContainerHigh)
                .padding(horizontal = 8.dp, vertical = 1.dp),
        )
        Spacer(Modifier.weight(1f))
        if (expanded != null) {
            val rot by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "chevron")
            Text(
                if (expanded) "Hide" else "Show",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown, null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotate(rot),
            )
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val back = cs.surfaceContainerHigh
        val front = cs.surfaceContainerHighest
        val line = cs.outlineVariant
        val badge = cs.primaryContainer
        val tick = cs.onPrimaryContainer
        Canvas(Modifier.size(width = 148.dp, height = 112.dp)) {
            val r = CornerRadius(16.dp.toPx())
            // back card, tilted feel via offset
            drawRoundRect(back, topLeft = Offset(size.width * 0.16f, 0f), size = Size(size.width * 0.68f, size.height * 0.62f), cornerRadius = r)
            // front card
            val fx = size.width * 0.06f; val fy = size.height * 0.2f
            val fw = size.width * 0.76f; val fh = size.height * 0.66f
            drawRoundRect(front, topLeft = Offset(fx, fy), size = Size(fw, fh), cornerRadius = r)
            val lh = 6.dp.toPx(); val lr = CornerRadius(lh / 2)
            drawRoundRect(line, Offset(fx + 18.dp.toPx(), fy + 18.dp.toPx()), Size(fw * 0.55f, lh), lr)
            drawRoundRect(line, Offset(fx + 18.dp.toPx(), fy + 32.dp.toPx()), Size(fw * 0.7f, lh), lr)
            drawRoundRect(line, Offset(fx + 18.dp.toPx(), fy + 46.dp.toPx()), Size(fw * 0.4f, lh), lr)
            // check badge
            val c = Offset(size.width * 0.8f, size.height * 0.78f)
            val br = 20.dp.toPx()
            drawCircle(badge, br, c)
            val s = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - br * 0.4f, c.y + br * 0.02f)
                lineTo(c.x - br * 0.1f, c.y + br * 0.32f)
                lineTo(c.x + br * 0.42f, c.y - br * 0.28f)
            }
            drawPath(p, tick, style = s)
        }
        Spacer(Modifier.height(24.dp))
        Text("Nothing here yet", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            "Say or type a thought. Claude will tidy it up, file it in a folder, and put dates on your calendar.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 300.dp),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Swipe wrapper
// ---------------------------------------------------------------------------------------------

@Composable
private fun SwipeableNote(n: Note, vm: NotesViewModel, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    var deleted by remember { mutableStateOf(false) }
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.toggleDone(n.id)
                    false // snap back; the note moves to its new section
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    if (!deleted) {
                        deleted = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.delete(n.id) // shell shows an Undo snackbar
                    }
                    true
                }
                SwipeToDismissBoxValue.Settled -> true
            }
        },
        positionalThreshold = { it * 0.35f },
    )
    val shape = MaterialTheme.shapes.extraLarge
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        backgroundContent = { SwipeBackground(state.dismissDirection, state.targetValue, n.done, shape) },
    ) {
        NoteItem(n, vm, onEdit)
    }
}

@Composable
private fun SwipeBackground(
    direction: SwipeToDismissBoxValue,
    target: SwipeToDismissBoxValue,
    done: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when (direction) {
            SwipeToDismissBoxValue.StartToEnd -> cs.primaryContainer
            SwipeToDismissBoxValue.EndToStart -> cs.errorContainer
            SwipeToDismissBoxValue.Settled -> Color.Transparent
        },
        tween(150), label = "swipeBg",
    )
    val fg = when (direction) {
        SwipeToDismissBoxValue.EndToStart -> cs.onErrorContainer
        else -> cs.onPrimaryContainer
    }
    val armed = target != SwipeToDismissBoxValue.Settled
    val iconScale by animateFloatAsState(if (armed) 1.15f else 0.9f, tween(150), label = "swipeIcon")
    Box(
        Modifier.fillMaxSize().clip(shape).background(bg).padding(horizontal = 24.dp),
        contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        if (direction != SwipeToDismissBoxValue.Settled) {
            val isDelete = direction == SwipeToDismissBoxValue.EndToStart
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isDelete) {
                    Text("Delete", style = MaterialTheme.typography.labelLarge, color = fg)
                    Spacer(Modifier.width(8.dp))
                }
                Icon(
                    when {
                        isDelete -> Icons.Rounded.Delete
                        done -> Icons.Rounded.Refresh
                        else -> Icons.Rounded.Check
                    },
                    null, tint = fg, modifier = Modifier.scale(iconScale),
                )
                if (!isDelete) {
                    Spacer(Modifier.width(8.dp))
                    Text(if (done) "Reopen" else "Complete", style = MaterialTheme.typography.labelLarge, color = fg)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The card
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteItem(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var expanded by rememberSaveable(n.id) { mutableStateOf(false) }

    // Show the check animate before the note moves to its new section.
    var checked by remember(n.id, n.done) { mutableStateOf(n.done) }
    val toggle: () -> Unit = {
        checked = !checked
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { delay(260); vm.toggleDone(n.id) }
    }

    val organizing = n.state == ProcessState.PENDING && n.error == null
    val needsAttention = n.state == ProcessState.FAILED || (n.state == ProcessState.PENDING && n.error != null)

    val container by animateColorAsState(
        if (expanded) cs.surfaceContainer else cs.surfaceContainerLow, tween(200), label = "card",
    )
    val contentAlpha by animateFloatAsState(if (checked) 0.6f else 1f, tween(200), label = "doneAlpha")

    Surface(
        color = container,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .combinedClickable(
                    onClick = { expanded = !expanded },
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onEdit() },
                    onClickLabel = if (expanded) "Collapse" else "Show actions",
                    onLongClickLabel = "Edit",
                )
                .padding(start = 14.dp, end = 18.dp, top = 16.dp, bottom = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                RoundCheck(checked = checked, ring = n.priority.color(), onToggle = toggle)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).alpha(contentAlpha)) {
                    Text(
                        n.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (checked) cs.onSurfaceVariant else cs.onSurface,
                        textDecoration = if (checked) TextDecoration.LineThrough else null,
                        maxLines = if (expanded) 6 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val body = n.displayBody.trim()
                    if (organizing && n.title.isBlank()) {
                        Spacer(Modifier.height(10.dp))
                        ShimmerBar(0.85f)
                        Spacer(Modifier.height(8.dp))
                        ShimmerBar(0.5f)
                    } else if (body.isNotEmpty() && body != n.displayTitle.trim()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    when {
                        organizing -> {
                            Spacer(Modifier.height(10.dp))
                            OrganizingLabel()
                        }
                        needsAttention -> {
                            Spacer(Modifier.height(10.dp))
                            AttentionBanner(
                                message = n.error ?: "Couldn't organize this note.",
                                onRetry = { vm.reprocess(n.id) },
                            )
                        }
                        else -> MetaLine(n, checked)
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
            ) {
                ExpandedPanel(n, vm, onEdit)
            }
        }
    }
}

@Composable
private fun RoundCheck(checked: Boolean, ring: Color, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (checked) cs.primary else Color.Transparent, tween(180), label = "checkFill")
    val border by animateColorAsState(if (checked) cs.primary else ring, tween(180), label = "checkRing")
    Box(
        Modifier
            .size(36.dp) // touch target
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = if (checked) "Mark as not done" else "Mark as done" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(fill)
                .border(2.dp, border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(checked, enter = scaleIn(tween(160)) + fadeIn(tween(160)), exit = scaleOut(tween(120)) + fadeOut(tween(120))) {
                Icon(Icons.Rounded.Check, null, tint = cs.onPrimary, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaLine(n: Note, done: Boolean) {
    val cs = MaterialTheme.colorScheme
    val overdue = !done && n.dueLocalDate?.isBefore(LocalDate.now()) == true
    val due = dueLabel(n)
    val muted = cs.onSurfaceVariant
    Spacer(Modifier.height(10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MetaItem(categoryIcon(n.category), n.category.replaceFirstChar { it.uppercase() }, muted)
        if (due != null) {
            MetaItem(
                if (n.calendarEventId != null) painterResource(R.drawable.list_ic_event_available) else painterResource(R.drawable.list_ic_schedule),
                due,
                if (overdue) cs.error else if (n.calendarEventId != null) cs.primary else muted,
                contentDescription = if (n.calendarEventId != null) "On your calendar" else null,
            )
        }
        if (n.priority == Priority.HIGH && !done) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(HighColor))
                Spacer(Modifier.width(5.dp))
                Text("High", style = MaterialTheme.typography.labelMedium, color = muted)
            }
        }
        n.folder?.let { MetaItem(painterResource(R.drawable.ic_folder), it, muted) }
        n.reminderAt?.let { at ->
            val upcoming = at > System.currentTimeMillis()
            MetaItem(
                rememberVectorPainter(Icons.Outlined.Notifications),
                reminderLabel(at).replaceFirstChar { it.uppercase() },
                if (upcoming && !done) cs.tertiary else muted,
                contentDescription = "Reminder",
            )
        }
        val shown = n.tags.take(3)
        shown.forEach { Text("#$it", style = MaterialTheme.typography.labelMedium, color = cs.primary.copy(alpha = 0.85f)) }
        if (n.tags.size > shown.size) Text("+${n.tags.size - shown.size}", style = MaterialTheme.typography.labelMedium, color = muted)
    }
}

@Composable
private fun MetaItem(icon: Painter, text: String, color: Color, contentDescription: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
private fun categoryIcon(category: String): Painter = when (category.lowercase()) {
    "task" -> rememberVectorPainter(Icons.Outlined.CheckCircle)
    "event" -> rememberVectorPainter(Icons.Outlined.DateRange)
    "reminder" -> rememberVectorPainter(Icons.Outlined.Notifications)
    "shopping" -> rememberVectorPainter(Icons.Outlined.ShoppingCart)
    "idea" -> painterResource(R.drawable.list_ic_idea)
    "journal" -> painterResource(R.drawable.list_ic_journal)
    else -> painterResource(R.drawable.list_ic_note)
}

// ---------------------------------------------------------------------------------------------
// Processing states
// ---------------------------------------------------------------------------------------------

@Composable
private fun ShimmerBar(fraction: Float, height: Dp = 10.dp) {
    val cs = MaterialTheme.colorScheme
    val base = cs.surfaceContainerHighest
    val highlight = cs.surfaceContainerLow
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "shimmerX",
    )
    Box(
        Modifier
            .fillMaxWidth(fraction)
            .height(height)
            .clip(CircleShape)
            .drawBehind {
                val w = size.width
                drawRect(
                    Brush.linearGradient(
                        listOf(base, highlight, base),
                        start = Offset(x * w - w * 0.4f, 0f),
                        end = Offset(x * w + w * 0.4f, 0f),
                    )
                )
            },
    )
}

@Composable
private fun OrganizingLabel() {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "organizing")
    val a by t.animateFloat(
        initialValue = 0.45f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "organizingAlpha",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.list_ic_sparkle), null, tint = cs.primary, modifier = Modifier.size(14.dp).alpha(a))
        Spacer(Modifier.width(6.dp))
        Text("Organizing…", style = MaterialTheme.typography.labelMedium, color = cs.primary)
    }
}

@Composable
private fun AttentionBanner(message: String, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(cs.errorContainer.copy(alpha = 0.45f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Info, null, tint = cs.error, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurface,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
        )
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

// ---------------------------------------------------------------------------------------------
// Expanded actions
// ---------------------------------------------------------------------------------------------

@Composable
private fun ExpandedPanel(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var moving by remember { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    if (moving) {
        val all by vm.notes.collectAsState()
        MoveToFolderDialog(
            current = n.folder, folders = vm.allFolders(all),
            onDismiss = { moving = false },
            onPick = { vm.moveToFolder(n.id, it); moving = false },
        )
    }
    if (reminding) {
        ReminderDialog(n, onDismiss = { reminding = false }, onSet = { vm.setReminder(n.id, it); reminding = false })
    }
    Column(Modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, top = 14.dp)) {
        if (n.body.isNotBlank() && n.body.trim() != n.rawText.trim()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(cs.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("You said", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                Text(
                    "“${n.rawText}”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        Text("Priority", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Priority.entries.forEach { p ->
                PriorityChip(p, selected = p == n.priority, onClick = { vm.setPriority(n.id, p) })
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceEvenly) {
        ActionButton(rememberVectorPainter(Icons.Outlined.Edit), "Edit", onClick = onEdit)
        ActionButton(painterResource(R.drawable.ic_folder), if (n.folder == null) "Folder" else "Move", onClick = { moving = true })
        ActionButton(
            rememberVectorPainter(Icons.Outlined.Notifications), if (n.hasUpcomingReminder) "Reminder" else "Remind",
            tint = if (n.hasUpcomingReminder) cs.tertiary else cs.onSurfaceVariant,
            onClick = { reminding = true },
        )
        ActionButton(painterResource(R.drawable.list_ic_sparkle), "Re-sort", onClick = { vm.reprocess(n.id) })
        if (n.dueLocalDate != null) {
            if (n.calendarEventId == null) {
                ActionButton(painterResource(R.drawable.list_ic_event_add), "Calendar", onClick = { vm.addToCalendar(n.id) })
            } else {
                ActionButton(painterResource(R.drawable.list_ic_event_busy), "Unschedule", onClick = { vm.removeFromCalendar(n.id) })
            }
        }
        ActionButton(rememberVectorPainter(Icons.Outlined.Share), "Share", onClick = {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, n.displayTitle + "\n\n" + n.displayBody)
            }, "Share note"))
        })
        ActionButton(rememberVectorPainter(Icons.Outlined.Delete), "Delete", tint = cs.error, onClick = { vm.delete(n.id) })
    }
    }
}

@Composable
private fun PriorityChip(p: Priority, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) p.color().copy(alpha = 0.18f) else cs.surfaceContainerHigh, tween(150), label = "prioBg",
    )
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(p.color()))
        Spacer(Modifier.width(6.dp))
        Text(
            p.name.lowercase().replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) cs.onSurface else cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActionButton(icon: Painter, label: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .widthIn(min = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}
