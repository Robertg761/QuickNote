package com.quicknote.app

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quicknote.app.update.AppUpdater
import com.quicknote.app.update.UpdateSheet
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickNoteApp(vm: NotesViewModel, activity: MainActivity) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val briefing by vm.briefing.collectAsStateWithLifecycle()
    val organize by vm.organize.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var showSettings by rememberSaveable { mutableStateOf(vm.prefs.apiKey.isBlank()) }
    var editing by remember { mutableStateOf<Note?>(null) }

    // Ask for calendar access once, up front, so the organizer can file events.
    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        // Reminders are set automatically now, so notifications are asked for up front too.
        val wanted = buildList {
            if (!CalendarHelper.hasPermission(ctx) && vm.prefs.autoCalendar) {
                add(Manifest.permission.READ_CALENDAR); add(Manifest.permission.WRITE_CALENDAR)
            }
            if (android.os.Build.VERSION.SDK_INT >= 33 && !Reminders.canNotify(ctx) && (vm.prefs.autoReminder || vm.prefs.morningNudge)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (wanted.isNotEmpty()) calPerm.launch(wanted.toTypedArray())
    }

    // Sonder-style updates: offer a newer GitHub release once per version, and show its sheet on request.
    val updater = remember { AppUpdater.get(ctx) }
    val updates by updater.state.collectAsStateWithLifecycle()
    val updateSheet by updater.sheetOpen.collectAsStateWithLifecycle()
    LaunchedEffect(updates.available?.version) {
        val v = updates.available?.version ?: return@LaunchedEffect
        val r = snackbar.showSnackbar("QuickNote $v is available", actionLabel = "Update", withDismissAction = true, duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed) updater.showSheet()
    }

    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        vm.consumeMessage()
        if (m == "UNDO_DELETE") {
            val r = snackbar.showSnackbar("Note deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.finalizeDelete()
        } else snackbar.showSnackbar(m)
    }

    // Icons and text outside a Surface default to black, so set the page's content color once here
    // (otherwise top-bar icons vanish in dark mode).
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Settings slides over the home screen, which recedes a little underneath for a sense of depth.
        AnimatedContent(
            targetState = showSettings,
            transitionSpec = {
                val t = if (targetState) {
                    (slideInHorizontally(Motion.placement) { it / 3 } + fadeIn(tween(220))) togetherWith
                        (scaleOut(tween(260), targetScale = 0.94f) + fadeOut(tween(200)))
                } else {
                    (scaleIn(tween(260), initialScale = 0.94f) + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(Motion.placement) { it / 3 } + fadeOut(tween(180)))
                }
                t using SizeTransform(clip = false)
            },
            label = "screen",
        ) { settings ->
            if (settings) SettingsScreen(vm) { showSettings = false; vm.processPending() }
            else HomeScreen(vm, activity, notes, onEdit = { editing = it }, onSettings = { showSettings = true })
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = if (showSettings) 8.dp else 84.dp),
        ) { data -> QuickSnackbar(data) }
    }
    }

    if (updateSheet && updates.available != null) UpdateSheet(updater, onDismiss = { updater.hideSheet() })

    editing?.let { n -> EditDialog(n, onDismiss = { editing = null }, onSave = { vm.update(it); editing = null }) }

    if (organize.visible) {
        OrganizeSheet(
            plan = organize, notes = notes,
            onApply = { vm.applyOrganize(organize) },
            onRetry = { vm.organizeIdeas() },
            onDismiss = { vm.dismissOrganize() },
        )
    }

    if (briefing.loading || briefing.text != null || briefing.error != null) {
        BriefingSheet(
            briefing = briefing,
            onClose = { vm.dismissBriefing() },
            onSave = { text -> vm.addNote("Daily plan " + LocalDate.now() + ":\n" + text); vm.dismissBriefing() },
            onRetry = { vm.planDay() },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Home: a quiet header (date, folder title, one summary line), one row of view tabs, the list,
// and a floating composer docked at the bottom where your thumb already is.
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    vm: NotesViewModel,
    activity: MainActivity,
    notes: List<Note>,
    onEdit: (Note) -> Unit,
    onSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(Filter.NOW) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()

    var folderFilter by remember { mutableStateOf<FolderFilter>(FolderFilter.All) }
    var extra by remember { mutableStateOf(SearchFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    var showFolders by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var folderActions by remember { mutableStateOf<String?>(null) }
    var manageFolders by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showSweep by remember { mutableStateOf(false) }
    var showWeb by remember { mutableStateOf(false) }
    val trash by vm.trash.collectAsStateWithLifecycle()

    // Each view starts from its top.
    LaunchedEffect(filter) { runCatching { listState.scrollToItem(0) } }

    // A tapped reminder: show every note so the one it was about can be scrolled to and opened.
    val openNoteId by activity.openNoteRequest
    LaunchedEffect(openNoteId) {
        if (openNoteId != null) {
            filter = Filter.ALL; folderFilter = FolderFilter.All; searching = false; query = ""; extra = SearchFilters()
            kotlinx.coroutines.delay(2500)
            activity.openNoteRequest.value = null
        }
    }
    val ownFolders by vm.folderNames.collectAsStateWithLifecycle()

    val folders = remember(notes, ownFolders) { vm.allFolders(notes) }
    val folderCounts = remember(notes) { notes.filter { !it.done && it.folder != null }.groupingBy { it.folder!!.lowercase() }.eachCount() }
    val unfiledCount = remember(notes) { notes.count { !it.done && it.folder == null } }
    val totalOpen = remember(notes) { notes.count { !it.done } }
    val allTags = remember(notes) { notes.flatMap { it.tags }.map { it.lowercase() }.distinct().sorted() }
    // If the selected folder disappears (deleted or renamed), fall back to all notes.
    LaunchedEffect(folders) {
        val f = folderFilter
        if (f is FolderFilter.In && folders.none { it.equals(f.name, ignoreCase = true) }) folderFilter = FolderFilter.All
    }
    // Lowercased text per note, rebuilt only when notes change, so typing stays instant.
    val index = remember(notes) { Search.index(notes) }
    val inFolder = remember(notes, folderFilter, extra) { notes.filter { folderFilter.matches(it) && extra.matches(it) } }
    val shown = remember(notes, filter, query, folderFilter, extra, index) {
        NotesViewModel.filter(notes, filter, query, folderFilter, extra, index)
    }
    val today = LocalDate.now()
    val openCount = remember(inFolder) { inFolder.count { !it.done } }
    val dueToday = remember(inFolder) { inFolder.count { !it.done && it.dueLocalDate == today } }
    val overdue = remember(inFolder) { inFolder.count { it.isLate() } }
    val doneToday = remember(notes) { NotesViewModel.doneToday(notes) }
    val sweepCount = remember(notes) { NotesViewModel.sweepCandidates(notes).size }
    // How many open notes the Now view is leaving out, for its "more in All" line.
    val hiddenInNow = if (filter == Filter.NOW) (openCount - shown.size).coerceAtLeast(0) else 0
    val pendingCount = remember(notes) { notes.count { it.state != ProcessState.PROCESSED } }
    val title = when (val f = folderFilter) {
        FolderFilter.All -> "All notes"
        FolderFilter.Unfiled -> "Unfiled"
        is FolderFilter.In -> f.name
    }

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
            HomeHeader(
                state = scroll.state,
                scrolled = listState.canScrollBackward,
                title = title,
                summary = summaryLine(openCount, dueToday, overdue, doneToday),
                onTitle = { showFolders = true },
                searching = searching,
                query = query,
                onQuery = { query = it },
                onSearch = { searching = it; if (!it) { query = ""; extra = SearchFilters() } },
                filterCount = extra.count,
                onFilters = { showFilters = true },
                pendingCount = pendingCount,
                onPlanDay = { vm.planDay() },
                onExport = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "QuickNote export"); putExtra(Intent.EXTRA_TEXT, vm.exportMarkdown())
                    }, "Export notes"))
                },
                onRetry = { vm.processPending() },
                onClearDone = { vm.clearDone() },
                trashCount = trash.size,
                onTrash = { showTrash = true },
                sweepCount = sweepCount,
                onSweep = { showSweep = true },
                onWeb = { showWeb = true },
                onOrganize = { vm.organizeIdeas() },
                onSettings = onSettings,
            )

            FilterTabs(filter = filter, onSelect = { filter = it })

            AnimatedVisibility(
                searching && (query.isNotBlank() || !extra.isEmpty),
                enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
            ) {
                val what = if (query.isNotBlank()) " for “${query.trim()}”" else ""
                val withFilters = if (!extra.isEmpty) " · ${extra.count} filter${if (extra.count == 1) "" else "s"}" else ""
                Text(
                    "${shown.size} result${if (shown.size == 1) "" else "s"}$what$withFilters",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 2.dp),
                )
            }

            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            NotesList(
                notes = shown,
                grouped = filter == Filter.ALL,
                vm = vm,
                onEdit = onEdit,
                state = listState,
                showFolder = folderFilter == FolderFilter.All,
                emptyTitle = when {
                    searching && (query.isNotBlank() || !extra.isEmpty) -> "No matches"
                    notes.isEmpty() -> "Nothing here yet"
                    filter == Filter.NOW -> "Nothing needs you right now"
                    else -> "All clear"
                },
                emptyBody = when {
                    searching && (query.isNotBlank() || !extra.isEmpty) -> "Try a different word, #tag or filter."
                    notes.isEmpty() -> "Say or type a thought below. QuickNote tidies it up and files it for you."
                    filter == Filter.NOW && openCount > 0 -> "$openCount other note${if (openCount == 1) " is" else "s are"} resting in All. Capture a thought below any time."
                    else -> "Nothing in this view. Capture something new below."
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = navBottom + 96.dp),
                openNoteId = openNoteId,
                footer = if (filter == Filter.NOW && !searching && (hiddenInNow > 0 || sweepCount > 0)) ({
                    NowFooter(hiddenInNow, sweepCount, onShowAll = { filter = Filter.ALL }, onSweep = { showSweep = true })
                }) else null,
            )
        }

        // The list softly fades out under the composer instead of ending at a hard edge.
        val bg = MaterialTheme.colorScheme.background
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp)
                .background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.45f to bg.copy(alpha = 0.92f), 1f to bg)),
        )
        Composer(vm, activity, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding())
    }

    if (showFolders) {
        FolderSheet(
            folders = folders, counts = folderCounts, unfiled = unfiledCount, total = totalOpen, selected = folderFilter,
            onSelect = { folderFilter = it; showFolders = false },
            onFolderActions = { folderActions = it },
            onNew = { newFolder = true },
            onOrganize = { showFolders = false; vm.organizeIdeas() },
            onManage = { showFolders = false; manageFolders = true },
            onDismiss = { showFolders = false },
        )
    }
    if (showFilters) FilterSheet(extra, allTags, onChange = { extra = it }, onDismiss = { showFilters = false })
    if (newFolder) {
        TextInputDialog("New folder", placeholder = "e.g. App ideas", confirmLabel = "Create", onDismiss = { newFolder = false }) {
            vm.createFolder(it)?.let { f -> folderFilter = FolderFilter.In(f); showFolders = false }
            newFolder = false
        }
    }
    folderActions?.let { f ->
        FolderActionsDialog(
            folder = f, count = folderCounts[f.lowercase()] ?: 0,
            onDismiss = { folderActions = null },
            onRename = { vm.renameFolder(f, it); folderActions = null },
            onDelete = { vm.deleteFolder(f); folderActions = null },
        )
    }
    if (showSweep) {
        SweepSheet(
            candidates = remember { NotesViewModel.sweepCandidates(notes) },
            onKeep = { vm.keepInSweep(it) },
            onToday = { vm.reschedule(it, 0) },
            onLetGo = { vm.delete(it) },
            onDismiss = { showSweep = false },
        )
    }
    if (showWeb) {
        IdeaWeb(notes = notes, onOpen = { id -> showWeb = false; activity.openNoteRequest.value = id }, onDismiss = { showWeb = false })
    }
    if (showTrash) {
        TrashSheet(
            notes = trash,
            onRestore = { vm.restore(it) },
            onDeleteForever = { vm.deleteForever(it) },
            onEmpty = { vm.emptyTrash(); showTrash = false },
            onDismiss = { showTrash = false },
        )
    }
    if (manageFolders) ManageFoldersSheet(vm, folders, folderCounts, onDismiss = { manageFolders = false })
}

private fun summaryLine(open: Int, dueToday: Int, overdue: Int, doneToday: Int): String = buildList {
    add(if (open == 0) "All caught up" else "$open open")
    if (dueToday > 0) add("$dueToday due today")
    if (overdue > 0) add("$overdue carried over")
    if (doneToday > 0) add("$doneToday done today")
}.joinToString("  ·  ")

/** The quiet line under the Now list: how much is resting elsewhere, and the weekly sweep. */
@Composable
private fun NowFooter(hidden: Int, sweep: Int, onShowAll: () -> Unit, onSweep: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (hidden > 0) {
            TextButton(onClick = onShowAll) {
                Text("$hidden more resting in All", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            }
        }
        if (sweep > 0) {
            TextButton(onClick = onSweep) {
                Text("Sweep $sweep old note${if (sweep == 1) "" else "s"}", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
        }
    }
}

/**
 * Two-part header: a pinned 56dp action row, and a large title area (date, folder name, summary)
 * that folds away as the list scrolls. Once folded, the folder name moves into the action row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeHeader(
    state: TopAppBarState,
    scrolled: Boolean,
    title: String,
    summary: String,
    onTitle: () -> Unit,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearch: (Boolean) -> Unit,
    filterCount: Int,
    onFilters: () -> Unit,
    pendingCount: Int,
    onPlanDay: () -> Unit,
    onOrganize: () -> Unit,
    onExport: () -> Unit,
    onRetry: () -> Unit,
    onClearDone: () -> Unit,
    trashCount: Int,
    onTrash: () -> Unit,
    sweepCount: Int,
    onSweep: () -> Unit,
    onWeb: () -> Unit,
    onSettings: () -> Unit,
) {
    val collapsed = state.collapsedFraction
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(56.dp).padding(start = 8.dp, end = 4.dp), contentAlignment = Alignment.CenterStart) {
            AnimatedContent(
                targetState = searching,
                transitionSpec = {
                    (fadeIn(tween(220)) + scaleIn(Motion.soft(), initialScale = 0.94f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(150), targetScale = 0.98f))
                },
                label = "search",
            ) { isSearching ->
                if (isSearching) {
                    SearchPill(query, onQuery, onClose = { onSearch(false) }, filterCount, onFilters, Modifier.padding(start = 4.dp, end = 8.dp))
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        // The folder name slides up into the bar as the big title scrolls away.
                        Row(
                            Modifier.weight(1f).padding(start = 8.dp).clip(CircleShape).clickable(enabled = collapsed > 0.55f, onClick = onTitle)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .graphicsLayer {
                                    val t = ((collapsed - 0.55f) / 0.45f).coerceIn(0f, 1f)
                                    alpha = t
                                    translationY = (1f - t) * 12.dp.toPx()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onSearch(true) }) { Icon(Icons.Default.Search, "Search") }
                        IconButton(onClick = onPlanDay) {
                            Icon(painterResource(R.drawable.shell_sparkle), "Plan my day", tint = scheme.tertiary, modifier = Modifier.size(22.dp))
                        }
                        OverflowMenu(pendingCount, onPlanDay, onOrganize, onExport, onRetry, onClearDone, trashCount, onTrash, sweepCount, onSweep, onWeb, onSettings)
                    }
                }
            }
        }

        CollapsingArea(state) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
                    .graphicsLayer {
                        alpha = (1f - collapsed * 1.6f).coerceIn(0f, 1f)
                        val s = 1f - 0.04f * collapsed
                        scaleX = s; scaleY = s
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
                    },
            ) {
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
                Row(
                    Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Switch folder", role = Role.Button, onClick = onTitle)
                        .padding(start = 8.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = title,
                        transitionSpec = {
                            (fadeIn(tween(200, delayMillis = 60)) + slideInVertically(Motion.placement) { it / 2 }) togetherWith
                                (fadeOut(tween(120)) + slideOutVertically(Motion.placement) { -it / 2 }) using SizeTransform(clip = false)
                        },
                        label = "title",
                    ) { t ->
                        Text(t, style = MaterialTheme.typography.headlineLarge, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(scheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                }
                AnimatedContent(
                    targetState = summary,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                    label = "summary",
                ) { s ->
                    Text(s, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        // A hairline appears only once content scrolls under the header.
        val line by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "hairline")
        HorizontalDivider(Modifier.graphicsLayer { alpha = line }, thickness = 1.dp, color = scheme.outlineVariant)
    }
}

/** Lays out its content at full height but only shows the part left after the header's scroll offset. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsingArea(state: TopAppBarState, content: @Composable () -> Unit) {
    var measured by remember { mutableIntStateOf(0) }
    LaunchedEffect(measured) { if (measured > 0) state.heightOffsetLimit = -measured.toFloat() }
    Layout(content, Modifier.fillMaxWidth().clipToBounds()) { measurables, constraints ->
        val p = measurables.first().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        measured = p.height
        val offset = state.heightOffset.roundToInt().coerceIn(-p.height, 0)
        layout(p.width, p.height + offset) { p.placeRelative(0, offset) }
    }
}

@Composable
private fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
    filterCount: Int,
    onFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(scheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Search notes, #tags, folder:…", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        AnimatedVisibility(query.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
            IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Clear, "Clear search") }
        }
        IconButton(onClick = onFilters) {
            BadgedBox(badge = { if (filterCount > 0) Badge { Text(filterCount.toString()) } }) {
                Icon(Icons.Default.List, "Filters", tint = if (filterCount > 0) scheme.primary else scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OverflowMenu(
    pendingCount: Int,
    onPlanDay: () -> Unit,
    onOrganize: () -> Unit,
    onExport: () -> Unit,
    onRetry: () -> Unit,
    onClearDone: () -> Unit,
    trashCount: Int,
    onTrash: () -> Unit,
    sweepCount: Int,
    onSweep: () -> Unit,
    onWeb: () -> Unit,
    onSettings: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, "More") }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp, shadowElevation = 6.dp,
        ) {
            @Composable
            fun item(label: String, icon: @Composable () -> Unit, trailing: String? = null, action: () -> Unit) = DropdownMenuItem(
                text = { Text(label, style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = icon,
                trailingIcon = trailing?.let { { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                onClick = { open = false; action() },
                contentPadding = PaddingValues(horizontal = 16.dp),
            )
            item("Idea web", { Icon(Icons.Default.Share, null) }, action = onWeb)
            item("Sweep old notes", { Icon(Icons.Default.DateRange, null) }, trailing = sweepCount.takeIf { it > 0 }?.toString(), action = onSweep)
            item("Organize into folders", { Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.tertiary) }, action = onOrganize)
            item("Export as Markdown", { Icon(painterResource(R.drawable.shell_export), null) }, action = onExport)
            item("Retry unprocessed", { Icon(Icons.Default.Refresh, null) }, trailing = pendingCount.takeIf { it > 0 }?.toString(), action = onRetry)
            item("Clear completed", { Icon(painterResource(R.drawable.shell_sweep), null) }, action = onClearDone)
            item("Trash", { Icon(Icons.Default.Delete, null) }, trailing = trashCount.takeIf { it > 0 }?.toString(), action = onTrash)
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            item("Settings", { Icon(Icons.Default.Settings, null) }, action = onSettings)
        }
    }
}

/**
 * View tabs with a single pill that glides between them. The pill's position and width are
 * measured from the tabs themselves, so it fits any label length.
 */
@Composable
private fun FilterTabs(filter: Filter, onSelect: (Filter) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val bounds = remember { mutableStateMapOf<Filter, Pair<Int, Int>>() }
    val target = bounds[filter]
    val x by animateIntAsState(target?.first ?: 0, Motion.soft(), label = "tabX")
    val w by animateIntAsState(target?.second ?: 0, Motion.soft(), label = "tabW")
    Box(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
    ) {
        if (target != null) {
            Box(
                Modifier.offset { IntOffset(x, 0) }.width(with(density) { w.toDp() }).height(36.dp)
                    .clip(CircleShape).background(scheme.onSurface),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Filter.entries.forEach { f ->
                val selected = f == filter
                val fg by animateColorAsState(if (selected) scheme.surface else scheme.onSurfaceVariant, tween(180), label = "tabFg")
                Box(
                    Modifier.onPlaced { bounds[f] = it.positionInParent().x.roundToInt() to it.size.width }
                        .height(36.dp).clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                            role = Role.Tab, onClick = { onSelect(f) },
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(f.label, style = MaterialTheme.typography.labelLarge, color = fg) }
            }
        }
    }
}

@Composable
private fun QuickSnackbar(data: SnackbarData) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = scheme.inverseSurface,
        contentColor = scheme.inverseOnSurface,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
    ) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.inversePrimary)) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
