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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.em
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
import androidx.compose.material.icons.rounded.KeyboardArrowUp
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
    PINNED("Pinned"),
    INBOX("Just captured"),
    OVERDUE("Carried over"),
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    WEEK("This week"),
    HIGH("High priority"),
    LATER("Later"),
    ANYTIME("Anytime"),
    IDEAS("Ideas and notes"),
    DONE("Done"),
}

private fun sectionOf(n: Note, today: LocalDate): Section {
    if (n.done) return Section.DONE
    if (n.pinned) return Section.PINNED
    // Brand-new captures that Claude hasn't organized yet (re-runs of organized notes stay put).
    if (n.state != ProcessState.PROCESSED && n.title.isBlank() && n.error != NotesViewModel.NO_KEY) return Section.INBOX
    // Past its time today, or a reminder that went off and was never answered.
    if (n.isLate()) return Section.OVERDUE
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
    if (!n.isAction) return Section.IDEAS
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
    state: LazyListState = rememberLazyListState(),
    showFolder: Boolean = true,
    emptyTitle: String = "Nothing here yet",
    emptyBody: String = "Say or type a thought below. QuickNote tidies it up and files it for you.",
    /** A note to scroll to and open (from a reminder notification), or null. */
    openNoteId: String? = null,
    /** Shown after the last note, e.g. "12 more in All". */
    footer: (@Composable () -> Unit)? = null,
    /** Inside a folder: named groups of related notes, shown in place of the plain list. */
    clusters: List<Pair<String, List<Note>>>? = null,
) {
    val ld = LocalLayoutDirection.current
    val padding = PaddingValues(
        start = contentPadding.calculateStartPadding(ld) + 16.dp,
        end = contentPadding.calculateEndPadding(ld) + 16.dp,
        top = contentPadding.calculateTopPadding() + 4.dp,
        bottom = contentPadding.calculateBottomPadding() + 32.dp,
    )

    if (notes.isEmpty()) {
        if (footer == null) EmptyState(emptyTitle, emptyBody, modifier.fillMaxSize().padding(padding))
        else Column(modifier.fillMaxSize().padding(padding)) {
            EmptyState(emptyTitle, emptyBody, Modifier.weight(1f).fillMaxWidth())
            footer()
        }
        return
    }

    // The first batch of cards rises in with a short stagger; later changes use item animations.
    var intro by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(700); intro = false }

    var doneExpanded by rememberSaveable { mutableStateOf(false) }
    val today = remember(notes) { LocalDate.now() }
    val groups = remember(notes, grouped, today) { if (grouped) groupNotes(notes, today) else emptyList() }

    // Bring the note a reminder was about into view.
    LaunchedEffect(openNoteId, groups, grouped, clusters) {
        val id = openNoteId ?: return@LaunchedEffect
        var index = -1
        if (clusters != null) {
            var pos = 0
            for ((_, list) in clusters) {
                pos++ // header
                val i = list.indexOfFirst { it.id == id }
                if (i >= 0) { index = pos + i; break }
                pos += list.size
            }
        } else if (!grouped) index = notes.indexOfFirst { it.id == id }
        else {
            var pos = 0
            for ((section, list) in groups) {
                pos++ // header
                val shownHere = section != Section.DONE || doneExpanded
                val i = list.indexOfFirst { it.id == id }
                if (i >= 0) { if (shownHere) index = pos + i; break }
                if (shownHere) pos += list.size
            }
        }
        if (index >= 0) runCatching { state.animateScrollToItem(index) }
    }

    LazyColumn(modifier = modifier.fillMaxSize(), state = state, contentPadding = padding) {
        if (clusters != null) {
            var start = 0
            clusters.forEachIndexed { index, (title, list) ->
                item(key = "cluster_$index", contentType = "header") {
                    GroupHeader(
                        title, list.size, first = index == 0,
                        modifier = Modifier.animateItem(fadeInSpec = tween(220), placementSpec = Motion.placement, fadeOutSpec = tween(150)),
                    )
                }
                noteItems(list, vm, onEdit, showFolder, if (intro) start else -1, openNoteId)
                start += list.size + 1
            }
        } else if (!grouped) {
            noteItems(notes, vm, onEdit, showFolder, if (intro) 0 else -1, openNoteId)
        } else {
            var start = 0
            groups.forEachIndexed { index, (section, list) ->
                val collapsible = section == Section.DONE
                item(key = "header_${section.name}", contentType = "header") {
                    SectionHeader(
                        section = section,
                        count = list.size,
                        first = index == 0,
                        expanded = if (collapsible) doneExpanded else null,
                        onToggle = if (collapsible) ({ doneExpanded = !doneExpanded }) else null,
                        modifier = Modifier.animateItem(fadeInSpec = tween(220), placementSpec = Motion.placement, fadeOutSpec = tween(150)),
                    )
                }
                if (!collapsible || doneExpanded) noteItems(list, vm, onEdit, showFolder, if (intro) start else -1, openNoteId)
                start += list.size + 1
            }
        }
        if (footer != null) item(key = "footer", contentType = "footer") { footer() }
    }
}

/** [introStart] is the list position of the first item for the entrance stagger, or -1 for none. */
private fun LazyListScope.noteItems(list: List<Note>, vm: NotesViewModel, onEdit: (Note) -> Unit, showFolder: Boolean, introStart: Int, openNoteId: String? = null) {
    itemsIndexed(list, key = { _, n -> n.id }, contentType = { _, _ -> "note" }) { i, n ->
        val pos = if (introStart >= 0) introStart + i else -1
        val appear = remember { Animatable(if (pos in 0..10) 0f else 1f) }
        LaunchedEffect(Unit) {
            if (appear.value < 1f) { delay(pos * 40L); appear.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)) }
        }
        SwipeableNote(
            n = n, vm = vm, onEdit = { onEdit(n) }, showFolder = showFolder, openNow = n.id == openNoteId,
            modifier = Modifier
                .animateItem(fadeInSpec = tween(220), placementSpec = Motion.placement, fadeOutSpec = tween(150))
                .graphicsLayer {
                    alpha = appear.value
                    translationY = (1f - appear.value) * 28.dp.toPx()
                }
                .padding(vertical = 4.dp),
        )
    }
}

/** Backwards-compatible single card (no swipe). Prefer [NotesList]. */
@Composable
fun NoteCard(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    NoteItem(n, vm, onEdit, showFolder = true)
}

// ---------------------------------------------------------------------------------------------
// Section header and empty state
// ---------------------------------------------------------------------------------------------

/** The name of a group of related notes inside a folder. */
@Composable
private fun GroupHeader(title: String, count: Int, first: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(top = if (first) 4.dp else 20.dp, bottom = 4.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.08.em, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
    }
}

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
        Section.OVERDUE -> cs.tertiary
        Section.TODAY -> cs.primary
        else -> cs.onSurfaceVariant
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = if (first) 4.dp else 20.dp, bottom = 4.dp)
            .clip(MaterialTheme.shapes.small)
            .then(if (onToggle != null) Modifier.clickable(role = Role.Button, onClick = onToggle) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            section.title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.08.em,
            color = accent,
        )
        Spacer(Modifier.width(8.dp))
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
        Spacer(Modifier.weight(1f))
        if (expanded != null) {
            val rot by animateFloatAsState(if (expanded) 180f else 0f, Motion.soft(), label = "chevron")
            Icon(
                Icons.Rounded.KeyboardArrowDown, if (expanded) "Hide" else "Show",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotate(rot),
            )
        }
    }
}

@Composable
private fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val back = cs.surfaceContainerHigh
        val front = cs.surfaceContainerLowest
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
        Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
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
private fun SwipeableNote(n: Note, vm: NotesViewModel, onEdit: () -> Unit, showFolder: Boolean, modifier: Modifier = Modifier, openNow: Boolean = false) {
    val view = LocalView.current
    // Swiping left offers a new day instead of deleting: a slip of the thumb never loses a note.
    var moving by remember { mutableStateOf(false) }
    if (moving) {
        MoveLaterSheet(
            title = n.displayTitle,
            hasDate = n.dueDate != null || n.reminderAt != null,
            onPick = { days -> moving = false; vm.reschedule(n.id, days) },
            onNoDate = { moving = false; vm.unschedule(n.id) },
            onDismiss = { moving = false },
        )
    }
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    view.buzz(if (n.done) Buzz.UNDONE else Buzz.DONE)
                    vm.toggleDone(n.id)
                    false // snap back; the note moves to its new section
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    view.buzz(Buzz.THRESHOLD)
                    moving = true
                    false // snap back; the sheet asks when
                }
                SwipeToDismissBoxValue.Settled -> true
            }
        },
        positionalThreshold = { it * 0.35f },
    )
    val shape = MaterialTheme.shapes.large
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        // Ideas have nothing to tick off or postpone, so they don't swipe.
        enableDismissFromStartToEnd = n.isAction || n.done,
        enableDismissFromEndToStart = n.isAction && !n.done,
        backgroundContent = { SwipeBackground(state.dismissDirection, state.targetValue, n.done, shape) },
    ) {
        NoteItem(n, vm, onEdit, showFolder, openNow)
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
            SwipeToDismissBoxValue.EndToStart -> cs.tertiaryContainer
            SwipeToDismissBoxValue.Settled -> Color.Transparent
        },
        tween(150), label = "swipeBg",
    )
    val fg = when (direction) {
        SwipeToDismissBoxValue.EndToStart -> cs.onTertiaryContainer
        else -> cs.onPrimaryContainer
    }
    val armed = target != SwipeToDismissBoxValue.Settled
    val iconScale by animateFloatAsState(if (armed) 1.15f else 0.9f, tween(150), label = "swipeIcon")
    Box(
        Modifier.fillMaxSize().clip(shape).background(bg).padding(horizontal = 24.dp),
        contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        if (direction != SwipeToDismissBoxValue.Settled) {
            val isLater = direction == SwipeToDismissBoxValue.EndToStart
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLater) {
                    Text("Later", style = MaterialTheme.typography.labelLarge, color = fg)
                    Spacer(Modifier.width(8.dp))
                }
                Icon(
                    when {
                        isLater -> painterResource(R.drawable.list_ic_schedule)
                        done -> rememberVectorPainter(Icons.Rounded.Refresh)
                        else -> rememberVectorPainter(Icons.Rounded.Check)
                    },
                    null, tint = fg, modifier = Modifier.size(24.dp).scale(iconScale),
                )
                if (!isLater) {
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
private fun NoteItem(n: Note, vm: NotesViewModel, onEdit: () -> Unit, showFolder: Boolean, openNow: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var expanded by rememberSaveable(n.id) { mutableStateOf(false) }
    LaunchedEffect(openNow) { if (openNow) expanded = true }
    val interaction = remember { MutableInteractionSource() }

    // Show the check animate before the note moves to its new section.
    var checked by remember(n.id, n.done) { mutableStateOf(n.done) }
    val toggle: () -> Unit = {
        checked = !checked
        view.buzz(if (checked) Buzz.DONE else Buzz.UNDONE)
        scope.launch { delay(320); vm.toggleDone(n.id) }
    }

    // Without a Claude key a note is simply kept as written: no spinner and no warning.
    val unconnected = n.error == NotesViewModel.NO_KEY
    val organizing = n.state == ProcessState.PENDING && n.error == null
    val needsAttention = !unconnected && (n.state == ProcessState.FAILED || (n.state == ProcessState.PENDING && n.error != null))

    val elevation by animateDpAsState(if (expanded) 6.dp else 0.dp, Motion.soft(), label = "cardLift")
    val contentAlpha by animateFloatAsState(if (checked) 0.5f else 1f, tween(220), label = "doneAlpha")

    Surface(
        color = cs.surfaceContainerLowest,
        shape = MaterialTheme.shapes.large,
        shadowElevation = elevation,
        modifier = Modifier.fillMaxWidth().pressScale(interaction, 0.985f),
    ) {
        Column(
            Modifier
                .combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    // One tap opens the note. Holding it shows the quick actions in place.
                    onClick = { (view.context as? MainActivity)?.pageRequest?.value = n.id },
                    onLongClick = { view.buzz(Buzz.HOLD); expanded = !expanded },
                    onClickLabel = "Open",
                    onLongClickLabel = if (expanded) "Hide actions" else "Show actions",
                )
                .animateContentSize(Motion.size)
                .padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                if (n.isAction || checked) RoundCheck(checked = checked, high = n.priority == Priority.HIGH, onToggle = toggle)
                else Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    // Something to remember, not to do: a quiet mark of its kind instead of a tick circle.
                    Icon(categoryIcon(n.category), null, tint = cs.outline, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f).padding(top = 6.dp).alpha(contentAlpha)) {
                    Text(
                        n.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (checked) cs.onSurfaceVariant else cs.onSurface,
                        textDecoration = if (checked) TextDecoration.LineThrough else null,
                        maxLines = if (expanded) 6 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val body = n.displayBody.trim()
                    // Lines written as "- item" become a list that can be ticked right on the card.
                    val listItems = remember(n.displayBody, n.category, n.dueDate, n.reminderAt) { if (Checklist.tickable(n)) Checklist.items(n.displayBody) else emptyList() }
                    if (organizing && n.title.isBlank()) {
                        Spacer(Modifier.height(10.dp))
                        ShimmerBar(0.85f)
                        Spacer(Modifier.height(8.dp))
                        ShimmerBar(0.5f)
                    } else if (listItems.size >= 2) {
                        val prose = remember(n.displayBody) { Checklist.prose(n.displayBody) }
                        if (prose.isNotEmpty() && prose != n.displayTitle.trim()) {
                            Spacer(Modifier.height(3.dp))
                            Text(prose, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = if (expanded) 2 else 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(4.dp))
                        // Collapsed, a list is one quiet line of progress; the items show once the card is opened up.
                        if (expanded) ChecklistRows(listItems, max = Int.MAX_VALUE, onToggle = { line ->
                                view.buzz(if (listItems.firstOrNull { it.line == line }?.checked == true) Buzz.UNDONE else Buzz.DONE)
                                vm.toggleItem(n.id, line)
                            },
                        ) else Text(
                            "${listItems.count { it.checked }} of ${listItems.size} done",
                            style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                        )
                    } else if (body.isNotEmpty() && body != n.displayTitle.trim()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (n.photos.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            n.photos.take(3).forEach { name -> NotePhoto(name, Modifier.size(56.dp).clip(MaterialTheme.shapes.small), targetPx = 192) }
                            if (n.photos.size > 3) Text("+${n.photos.size - 3}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        }
                    }

                    when {
                        organizing -> {
                            Spacer(Modifier.height(10.dp))
                            OrganizingLabel()
                        }
                        needsAttention -> {
                            Spacer(Modifier.height(10.dp))
                            AttentionBanner(
                                message = readableError(n.error) ?: "Couldn't organize this note.",
                                onRetry = { vm.reprocess(n.id) },
                            )
                        }
                        else -> MetaLine(n, checked, showFolder || expanded)
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(Motion.size) + fadeIn(tween(220, delayMillis = 40)),
                exit = shrinkVertically(Motion.size) + fadeOut(tween(120)),
            ) {
                ExpandedPanel(n, vm, onEdit)
            }
        }
    }
}

/** Round checkbox. High-priority notes get a slightly bolder ring, never a red one, to keep the list calm. */
@Composable
private fun RoundCheck(checked: Boolean, high: Boolean, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (checked) cs.primary else Color.Transparent, tween(180), label = "checkFill")
    val border by animateColorAsState(
        when { checked -> cs.primary; high -> cs.onSurfaceVariant; else -> cs.outline }, tween(180), label = "checkRing")
    val pop by animateFloatAsState(if (checked) 1f else 0f, Motion.pop(), label = "checkPop")
    // A ring ripples out when something gets ticked off: a small, instant reward.
    val burst = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        if (checked && !seen && !Motion.reduced) { burst.snapTo(0f); burst.animateTo(1f, tween(520)) }
        seen = checked
    }
    val burstColor = cs.primary
    Box(
        Modifier
            .size(40.dp) // touch target
            .drawBehind {
                val b = burst.value
                if (b < 1f) drawCircle(
                    color = burstColor.copy(alpha = (1f - b) * 0.55f),
                    radius = 11.dp.toPx() + b * 9.dp.toPx(),
                    style = Stroke(width = (2.5f * (1f - b) + 0.5f).dp.toPx()),
                )
            }
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = if (checked) "Mark as not done" else "Mark as done" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .graphicsLayer { val s = 1f + 0.12f * pop * (1f - pop) * 4f; scaleX = s; scaleY = s }
                .clip(CircleShape)
                .background(fill)
                .border(if (checked) 0.dp else if (high) 2.25.dp else 1.75.dp, border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Check, null, tint = cs.onPrimary,
                modifier = Modifier.size(15.dp).graphicsLayer { alpha = pop.coerceIn(0f, 1f); scaleX = pop; scaleY = pop },
            )
        }
    }
}

/** One quiet line of context: when it's due, a reminder, the folder and a couple of tags. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaLine(n: Note, done: Boolean, showFolder: Boolean) {
    val cs = MaterialTheme.colorScheme
    val today = LocalDate.now()
    val nowMs = System.currentTimeMillis()
    val overdue = !done && (n.dueAtMillis?.let { it <= nowMs } ?: false)
    val due = dueLabel(n)
    val muted = cs.onSurfaceVariant
    val tags = n.tags.take(2)
    val repeat = if (done) null else Repeats.of(n)
    val hasAny = repeat != null || due != null || n.reminderAt != null || (showFolder && n.folder != null) || tags.isNotEmpty() || (n.pinned && !done)
    if (!hasAny) return
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (n.pinned && !done) MetaItem(painterResource(R.drawable.shell_pin), "Pinned", cs.primary)
        if (due != null) {
            val dueColor = when {
                done -> muted
                overdue -> cs.tertiary // carried over, not a red mark
                n.dueLocalDate == today -> cs.primary
                else -> muted
            }
            MetaItem(
                if (n.calendarEventId != null) painterResource(R.drawable.list_ic_event_available) else painterResource(R.drawable.list_ic_schedule),
                due, dueColor,
                contentDescription = if (n.calendarEventId != null) "On your calendar" else null,
            )
        }
        if (repeat != null) MetaItem(rememberVectorPainter(Icons.Rounded.Refresh), repeat.short, muted, contentDescription = "Repeats")
        n.reminderAt?.let { at ->
            val upcoming = at > nowMs
            val label = reminderLabel(at).replaceFirstChar { it.uppercase() }
            if (due != null) {
                // One time per card: the date already says when, so the reminder is just a small bell.
                if (upcoming && !done) Icon(
                    rememberVectorPainter(Icons.Outlined.Notifications), "Reminder $label",
                    tint = muted, modifier = Modifier.size(14.dp).align(Alignment.CenterVertically),
                )
            } else {
                MetaItem(
                    rememberVectorPainter(Icons.Outlined.Notifications), label,
                    if (done || upcoming) muted else cs.tertiary,
                    contentDescription = if (upcoming || done) "Reminder" else "Missed reminder",
                )
            }
        }
        if (showFolder) n.folder?.let { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderMark(f, size = 14.dp)
                Spacer(Modifier.width(4.dp))
                Text(f, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
            }
        }
        tags.forEach { Text("#$it", style = MaterialTheme.typography.labelMedium, color = muted.copy(alpha = 0.85f)) }
        if (n.tags.size > tags.size) Text("+${n.tags.size - tags.size}", style = MaterialTheme.typography.labelMedium, color = muted.copy(alpha = 0.7f))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandedPanel(n: Note, vm: NotesViewModel, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var moving by remember { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (adding) {
        AddToNoteDialog(n, autoSave = vm.prefs.autoSaveVoice, onDismiss = { adding = false }, onAdd = { vm.addToNote(n.id, it); adding = false })
    }
    if (moving) {
        val all by vm.notes.collectAsState()
        MoveToFolderDialog(
            current = n.folder, folders = vm.allFolders(all),
            onDismiss = { moving = false },
            onPick = { vm.moveToFolder(n.id, it); moving = false },
        )
    }
    if (reminding) {
        ReminderDialog(n, onDismiss = { reminding = false }, onSet = { vm.setReminder(n.id, it); reminding = false }, onRepeat = { vm.setRepeat(n.id, it) })
    }
    Column(Modifier.fillMaxWidth().padding(start = 46.dp, top = 14.dp)) {
        if (n.body.isNotBlank() && n.body.trim() != n.rawText.trim()) {
            // What you originally said, set off by a thin rule rather than another box.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(2.dp).fillMaxHeight().clip(CircleShape).background(cs.outlineVariant))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("You said", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        n.rawText,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (n.isLate()) {
            // Carried over: one tap gives it a new day, or lets it go (it waits in Trash).
            Text("This one slipped by. Move it to", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PillAction(painterResource(R.drawable.list_ic_schedule), "Later today", tint = cs.tertiary, onClick = { vm.reschedule(n.id, 0) })
                PillAction(painterResource(R.drawable.list_ic_schedule), "Tomorrow", tint = cs.tertiary, onClick = { vm.reschedule(n.id, 1) })
                PillAction(painterResource(R.drawable.list_ic_schedule), "Next week", tint = cs.tertiary, onClick = { vm.reschedule(n.id, 7) })
            }
            Spacer(Modifier.height(14.dp))
        }

        val everyNote by vm.notes.collectAsState()
        val related = remember(everyNote, n.id) { NoteLinks(everyNote).related(n) }
        if (related.isNotEmpty()) {
            Text("Connected ideas", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            related.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClickLabel = "Open connected note") { (ctx as? MainActivity)?.openNoteRequest?.value = r.id }
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (r.done) cs.outline else cs.primary))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        r.displayTitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    r.folder?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // The three things you reach for most sit right here; everything else is one tap away.
        var more by rememberSaveable(n.id) { mutableStateOf(false) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PillAction(painterResource(R.drawable.ic_mic), "Add to this", tint = cs.primary, onClick = { adding = true })
            PillAction(rememberVectorPainter(Icons.Outlined.Edit), "Open", onClick = { (ctx as? MainActivity)?.pageRequest?.value = n.id })
            PillAction(
                rememberVectorPainter(Icons.Outlined.Notifications), if (n.hasUpcomingReminder) "Reminder" else "Remind",
                tint = if (n.hasUpcomingReminder) cs.tertiary else cs.onSurfaceVariant,
                onClick = { reminding = true },
            )
            PillAction(rememberVectorPainter(Icons.Outlined.Delete), "Delete", tint = cs.error, onClick = { vm.delete(n.id) })
            PillAction(
                rememberVectorPainter(if (more) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown),
                if (more) "Less" else "More", onClick = { more = !more },
            )
        }
        AnimatedVisibility(
            visible = more,
            enter = expandVertically(Motion.size) + fadeIn(tween(200)),
            exit = shrinkVertically(Motion.size) + fadeOut(tween(120)),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Priority.entries.forEach { p ->
                        PriorityChip(p, selected = p == n.priority, onClick = { vm.setPriority(n.id, p) })
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        n.category.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!n.isAction && !n.done) PillAction(
                        rememberVectorPainter(Icons.Outlined.CheckCircle), "Make it a to-do",
                        onClick = { vm.makeAction(n.id) },
                    )
                    if (n.isAction && !n.done) PillAction(
                        painterResource(R.drawable.shell_clock), "Focus on this", onClick = { vm.focusOn(n.id) },
                    )
                    if (!n.done && !(n.state == ProcessState.PENDING && n.error == null)) PillAction(painterResource(R.drawable.list_ic_sparkle), "Break it down", onClick = { vm.breakDown(n.id) })
                    if (!n.done) PillAction(
                        painterResource(R.drawable.shell_pin), if (n.pinned) "Unpin" else "Pin",
                        tint = if (n.pinned) cs.primary else cs.onSurfaceVariant,
                        onClick = { vm.togglePin(n.id) },
                    )
                    if (n.pinned && !n.done) PillAction(
                        rememberVectorPainter(Icons.Outlined.Notifications),
                        if (n.inShade) "In notifications" else "Show in notifications",
                        tint = if (n.inShade) cs.primary else cs.onSurfaceVariant,
                        onClick = { vm.setInShade(n.id, !n.inShade) },
                    )
                    PillAction(rememberVectorPainter(Icons.Outlined.Info), "Details", onClick = onEdit)
                    PillAction(painterResource(R.drawable.ic_folder), if (n.folder == null) "Folder" else "Move", onClick = { moving = true })
                    if (n.dueLocalDate != null) {
                        if (n.calendarEventId == null) {
                            PillAction(painterResource(R.drawable.list_ic_event_add), "Calendar", onClick = { vm.addToCalendar(n.id) })
                        } else {
                            PillAction(painterResource(R.drawable.list_ic_event_busy), "Unschedule", onClick = { vm.removeFromCalendar(n.id) })
                        }
                    }
                    PillAction(painterResource(R.drawable.list_ic_sparkle), "Re-sort", onClick = { vm.reprocess(n.id) })
                    PillAction(rememberVectorPainter(Icons.Outlined.Share), "Share", onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, n.displayTitle + "\n\n" + n.displayBody)
                        }, "Share note"))
                    })
                }
            }
        }
    }
}

@Composable
private fun PriorityChip(p: Priority, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) p.color().copy(alpha = 0.16f) else cs.surfaceContainer, tween(160), label = "prioBg",
    )
    Row(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(p.color()))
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
fun PillAction(icon: Painter, label: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .pressScale(interaction, 0.94f)
            .height(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (tint == MaterialTheme.colorScheme.onSurfaceVariant) MaterialTheme.colorScheme.onSurface else tint, maxLines = 1)
    }
}
