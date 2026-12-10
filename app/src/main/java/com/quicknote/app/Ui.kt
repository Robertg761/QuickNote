package com.quicknote.app

import android.Manifest
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.verticalScroll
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
    val briefing by vm.briefing.collectAsStateWithLifecycle()
    val organize by vm.organize.collectAsStateWithLifecycle()
    val tidy by vm.tidy.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // The app opens on capture even on day one; connecting Claude is offered, never demanded.
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Note?>(null) }

    // Ask for calendar access once, up front, so the organizer can file events.
    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.notificationPermissionAnswered() // shows notes pinned to the notifications, or says why it can't
    }
    val folderStyles by vm.folderStyles.collectAsStateWithLifecycle()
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

    // One collector for the app's short messages. It must not be keyed on the message itself:
    // clearing the message would restart the effect and take the snackbar down with it.
    LaunchedEffect(Unit) {
        vm.message.filterNotNull().collectLatest { m ->
            vm.consumeMessage()
            when {
                m == "UNDO_DELETE" -> {
                    val r = snackbar.showSnackbar("Note deleted", actionLabel = "Undo", duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.finalizeDelete()
                }
                m.startsWith(NotesViewModel.PINNED_MESSAGE) -> {
                    // A pinned note can also wait in the notification shade, one tap away from here.
                    val id = m.removePrefix(NotesViewModel.PINNED_MESSAGE)
                    val r = snackbar.showSnackbar("Pinned to the top of Now", actionLabel = "Also in notifications", duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) vm.setInShade(id, true)
                }
                m == NotesViewModel.RECEIPT -> vm.lastReceipt?.let { r ->
                    // What automatic filing just did, with a way to take it back or change it.
                    val res = snackbar.showSnackbar(ReceiptVisuals(r.text) {
                        // "View": straight to where it went. A filed note is shown in its folder.
                        if (r.filed) { activity.pageRequest.value = null; vm.showInFolderRequest.value = r.noteId }
                        else activity.pageRequest.value = r.noteId
                    })
                    if (res == SnackbarResult.ActionPerformed) vm.undoReceipt(r)
                }
                m == NotesViewModel.TIDY_READY -> {
                    val n = vm.tidy.value.merges.sumOf { it.from.size + 1 }
                    val r = snackbar.showSnackbar("$n folders look like duplicates", actionLabel = "Review", duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) vm.openTidy() else if (!vm.tidy.value.open) vm.dismissTidy()
                }
                m.startsWith(NotesViewModel.ROLLED_MESSAGE) -> {
                    val r = snackbar.showSnackbar(m.removePrefix(NotesViewModel.ROLLED_MESSAGE), actionLabel = "Undo", duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed) vm.undoRoll()
                }
                m == NotesViewModel.ASK_NOTIFICATIONS -> {
                    if (android.os.Build.VERSION.SDK_INT >= 33) calPerm.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    else vm.notificationPermissionAnswered()
                }
                else -> snackbar.showSnackbar(m)
            }
        }
    }

    // Icons and text outside a Surface default to black, so set the page's content color once here
    // (otherwise top-bar icons vanish in dark mode).
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, LocalFolderStyles provides folderStyles) {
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

        // A note's own page grows over the home screen.
        val pageId by activity.pageRequest
        AnimatedVisibility(
            visible = pageId != null && !showSettings,
            enter = scaleIn(Motion.soft(), initialScale = 0.92f) + fadeIn(tween(180)),
            exit = scaleOut(tween(160), targetScale = 0.96f) + fadeOut(tween(140)),
        ) {
            var last by remember { mutableStateOf(pageId) }
            if (pageId != null) last = pageId
            last?.let { id ->
                NotePage(
                    noteId = id, vm = vm,
                    onClose = { activity.pageRequest.value = null },
                    onDetails = { editing = it },
                    onOpen = { activity.pageRequest.value = it },
                )
            }
        }

        // Focus: one thing, full screen.
        val focusId by vm.focusRequest
        AnimatedVisibility(
            visible = focusId != null && !showSettings,
            enter = scaleIn(Motion.soft(), initialScale = 0.94f) + fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
        ) {
            var last by remember { mutableStateOf(focusId) }
            if (focusId != null) last = focusId
            last?.let { id -> FocusScreen(id, vm, onOpenPage = { activity.pageRequest.value = it }) }
        }

        val allClear by vm.allClear.collectAsStateWithLifecycle()
        AllClearMoment(allClear, Modifier.align(Alignment.Center))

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

    if (tidy.open) {
        FolderTidySheet(
            tidy = tidy,
            onApply = { vm.applyTidy(it) },
            onRetry = { vm.tidyFoldersNow() },
            onDismiss = { vm.dismissTidy() },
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
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) } // the app lands on everything; Now is one tap away
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    // While searching the big header is hidden, so it must not swallow the first part of a scroll.
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState(), canScroll = { !searching })
    val listState = rememberLazyListState()

    var folderFilter by remember { mutableStateOf<FolderFilter>(FolderFilter.All) }
    var extra by remember { mutableStateOf(SearchFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    // The sidebar: every folder, one tap away. A folder opens on all of its notes.
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun closeSidebar() { scope.launch { drawer.close() } }
    fun selectFolder(f: FolderFilter) {
        folderFilter = f
        filter = Filter.ALL
        extra = SearchFilters()
        closeSidebar()
    }
    BackHandler(enabled = drawer.isOpen) { closeSidebar() }
    // The keyboard steps aside while the sidebar is open.
    LaunchedEffect(drawer.isOpen) { if (drawer.isOpen) focusManager.clearFocus() }
    var newFolder by remember { mutableStateOf(false) }
    var folderActions by remember { mutableStateOf<String?>(null) }
    var manageFolders by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showSweep by remember { mutableStateOf(false) }
    var showWeb by remember { mutableStateOf(false) }
    var showTimeline by remember { mutableStateOf(false) }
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
    // "View" on the filing message: open the folder the note went to and bring the note into view.
    val showInFolder by vm.showInFolderRequest
    LaunchedEffect(showInFolder) {
        val id = showInFolder ?: return@LaunchedEffect
        val target = notes.firstOrNull { it.id == id }
        folderFilter = target?.folder?.let { FolderFilter.In(it) } ?: FolderFilter.All
        filter = Filter.ALL; searching = false; query = ""; extra = SearchFilters()
        kotlinx.coroutines.delay(2500)
        vm.showInFolderRequest.value = null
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
    // A search looks through every note, whichever view it started from (Now would cap it at three).
    val activeSearch = searching && (query.isNotBlank() || !extra.isEmpty)
    val view = if (activeSearch) Filter.ALL else filter
    // ...and every folder: the folder chip is hidden while searching, so nothing would say otherwise.
    val searchedFolder = if (activeSearch) FolderFilter.All else folderFilter
    val shown = remember(notes, view, query, searchedFolder, extra, index) {
        NotesViewModel.filter(notes, view, query, searchedFolder, extra, index)
    }
    // Inside a folder everything is shown, newest first, with related notes in groups of their own.
    val folderView = folderFilter != FolderFilter.All && view == Filter.ALL && !activeSearch
    val clusters = remember(shown, folderView) { if (folderView) RelatedGroups.of(shown) else null }
    val listed = remember(shown, folderView) { if (folderView) NotesViewModel.newestFirst(shown) else shown }
    val recentSearches by vm.recentSearches.collectAsStateWithLifecycle()
    val topTags = remember(notes) {
        notes.flatMap { it.tags }.map { it.lowercase() }.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(8).map { it.key }
    }
    fun closeSearch() {
        vm.rememberSearch(query)
        searching = false; query = ""; extra = SearchFilters()
    }
    BackHandler(enabled = searching) { closeSearch() }

    // Pull down past the top of the list to open search, the way you'd reach for it without looking.
    val hostView = LocalView.current
    val pullThreshold = with(LocalDensity.current) { 96.dp.toPx() }
    val pullToSearch = remember(pullThreshold) {
        object : NestedScrollConnection {
            private var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && consumed.y == 0f) pulled += available.y
                else if (consumed.y != 0f || available.y < 0f) pulled = 0f
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                val far = pulled >= pullThreshold
                pulled = 0f
                if (far && !searching) {
                    hostView.buzz(Buzz.THRESHOLD)
                    searching = true
                }
                return Velocity.Zero
            }
        }
    }
    val today = LocalDate.now()
    val openCount = remember(inFolder) { inFolder.count { !it.done } }
    // Only things to do count towards "caught up"; ideas are never a backlog.
    val openActions = remember(inFolder) { inFolder.count { !it.done && it.isAction } }
    val dueToday = remember(inFolder) { inFolder.count { !it.done && it.dueLocalDate == today } }
    val doneToday = remember(notes) { NotesViewModel.doneToday(notes) }
    val sweepCount = remember(notes) { NotesViewModel.sweepCandidates(notes).size }
    // How many open notes the Now view is leaving out, for its "more in All" line.
    val hiddenInNow = if (view == Filter.NOW) (openCount - shown.size).coerceAtLeast(0) else 0
    // One older idea a day comes back for a second look, under the Now list.
    var resurfaceDay by remember { mutableStateOf(vm.prefs.resurfaceHandledDay) }
    val resurfaced = remember(notes, resurfaceDay) {
        if (vm.prefs.resurfaceIdeas && resurfaceDay != today.toString()) NotesViewModel.resurface(notes) else null
    }
    fun resurfaceHandled() { vm.prefs.resurfaceHandledDay = today.toString(); resurfaceDay = today.toString() }
    val title = when (val f = folderFilter) {
        FolderFilter.All -> "All notes"
        FolderFilter.Unfiled -> "Unfiled"
        is FolderFilter.In -> f.name
    }
    // The big line greets you; a folder's name takes its place while you are inside one.
    val headline = if (folderFilter == FolderFilter.All) greeting() else title

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = !searching || drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                FolderSidebar(
                    folders = folders, counts = folderCounts, unfiled = unfiledCount, total = totalOpen, selected = folderFilter,
                    onSelect = { selectFolder(it) },
                    onFolderActions = { folderActions = it },
                    onNew = { newFolder = true },
                    onOrganize = { closeSidebar(); vm.organizeIdeas() },
                    onTidy = { closeSidebar(); vm.tidyFoldersNow() },
                    onManage = { closeSidebar(); manageFolders = true },
                )
            }
        },
    ) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Column(Modifier.fillMaxSize().nestedScroll(pullToSearch).nestedScroll(scroll.nestedScrollConnection)) {
            HomeHeader(
                state = scroll.state,
                scrolled = listState.canScrollBackward,
                title = title,
                headline = headline,
                folder = (folderFilter as? FolderFilter.In)?.name,
                summary = summaryLine(openActions, dueToday, doneToday),
                onTitle = { scope.launch { drawer.open() } },
                searching = searching,
                query = query,
                onQuery = { query = it },
                onSearch = { if (it) searching = true else closeSearch() },
                onSubmitSearch = { vm.rememberSearch(query) },
                filterCount = extra.count - (if (extra.folder != null) 1 else 0),
                onFilters = { showFilters = true },
                onPlanDay = { vm.planDay() },
                trashCount = trash.size,
                onTrash = { showTrash = true },
                sweepCount = sweepCount,
                onSweep = { showSweep = true },
                onWeb = { showWeb = true },
                onPick = { vm.pickForMe() },
                onTimeline = { showTimeline = true },
                onWrapUp = { vm.wrapUpRequest.value = true },
                onSettings = onSettings,
            )

            // While searching, the view tabs step aside: a search covers every note.
            AnimatedVisibility(
                !searching,
                enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { FilterTabs(filter = filter, onSelect = { filter = it }) }
                    // Inside a folder the list can be narrowed by kind, importance or tag.
                    if (folderFilter != FolderFilter.All) {
                        val on = !extra.isEmpty
                        Box(
                            Modifier.padding(end = 16.dp, top = 2.dp, bottom = 8.dp).height(36.dp).clip(CircleShape)
                                .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(role = Role.Button, onClickLabel = "Filter this folder") { showFilters = true }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (on) "Filter · ${extra.count}" else "Filter", style = MaterialTheme.typography.labelLarge,
                                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Day one: capture works straight away; tidying by Claude is an offer you can close for good.
            var setupHint by remember { mutableStateOf(vm.prefs.apiKey.isBlank() && !vm.prefs.setupHintDismissed) }
            AnimatedVisibility(
                setupHint && !searching,
                enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
                        Text("Your notes are safe as you write them", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Dates you type are understood on this phone. Connect Claude if you also want each note tidied and filed for you.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { vm.prefs.setupHintDismissed = true; setupHint = false }) { Text("No thanks") }
                            TextButton(onClick = onSettings) { Text("Connect Claude") }
                        }
                    }
                }
            }

            AnimatedVisibility(
                activeSearch,
                enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
            ) {
                val what = if (query.isNotBlank()) " for “${query.trim()}”" else ""
                val others = extra.count - (if (extra.folder != null) 1 else 0)
                val withFilters = if (others > 0) " · $others filter${if (others == 1) "" else "s"}" else ""
                Row(
                    Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${shown.size} result${if (shown.size == 1) "" else "s"}$what$withFilters",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    extra.folder?.let { f ->
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.height(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(onClickLabel = "Search every folder", role = Role.Button) { extra = extra.copy(folder = null) }
                                .padding(start = 8.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolderMark(f, size = 14.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(f, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                            Spacer(Modifier.width(2.dp))
                            Icon(Icons.Default.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            if (searching && !activeSearch) {
                // Nothing typed yet: offer things to tap instead of a blank page.
                SearchSuggestions(
                    recent = recentSearches,
                    folders = folders,
                    tags = topTags,
                    onQuery = { query = it },
                    onFolder = { extra = extra.copy(folder = it) },
                    onClearRecent = { vm.clearRecentSearches() },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    bottomPadding = navBottom + 96.dp,
                )
            } else NotesList(
                notes = listed,
                clusters = clusters,
                grouped = view == Filter.ALL && !activeSearch && !folderView,
                vm = vm,
                onEdit = onEdit,
                state = listState,
                showFolder = searchedFolder == FolderFilter.All,
                emptyTitle = when {
                    activeSearch -> "No matches"
                    notes.isEmpty() -> "Nothing here yet"
                    view == Filter.NOW -> "Nothing needs you right now"
                    else -> "All clear"
                },
                emptyBody = when {
                    activeSearch -> "Try a different word, #tag or filter."
                    notes.isEmpty() -> "Say or type a thought below. QuickNote tidies it up and files it for you."
                    view == Filter.NOW && openCount > 0 -> "$openCount other note${if (openCount == 1) " is" else "s are"} resting in All. Capture a thought below any time."
                    else -> "Nothing in this view. Capture something new below."
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = navBottom + 96.dp),
                openNoteId = openNoteId ?: showInFolder,
                footer = if (view == Filter.NOW && !searching && (hiddenInNow > 0 || sweepCount > 0 || resurfaced != null)) ({
                    Column {
                        resurfaced?.let { r ->
                            ResurfaceCard(
                                r,
                                onOpen = { vm.keepInSweep(r.id); resurfaceHandled(); activity.pageRequest.value = r.id },
                                onKeep = { vm.keepInSweep(r.id); resurfaceHandled() },
                                onLetGo = { vm.delete(r.id); resurfaceHandled() },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                        NowFooter(hiddenInNow, sweepCount, onShowAll = { filter = Filter.ALL }, onSweep = { showSweep = true })
                    }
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
    }

    if (showFilters) FilterSheet(extra, allTags, onChange = { extra = it }, onDismiss = { showFilters = false })
    if (newFolder) {
        TextInputDialog("New folder", placeholder = "e.g. App ideas", confirmLabel = "Create", onDismiss = { newFolder = false }) {
            vm.createFolder(it)?.let { f -> selectFolder(FolderFilter.In(f)) }
            newFolder = false
        }
    }
    folderActions?.let { f ->
        FolderActionsDialog(
            folder = f, count = folderCounts[f.lowercase()] ?: 0,
            onDismiss = { folderActions = null },
            onRename = { vm.renameFolder(f, it); folderActions = null },
            onDelete = { vm.deleteFolder(f); folderActions = null },
            onStyle = { vm.setFolderStyle(f, it) },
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
    if (showTimeline) TimelineSheet(notes, onOpen = { showTimeline = false; activity.pageRequest.value = it }, onDismiss = { showTimeline = false })
    if (vm.wrapUpRequest.value) WrapUpSheet(vm, onDismiss = { vm.wrapUpRequest.value = false })
    if (manageFolders) ManageFoldersSheet(vm, folders, folderCounts, onDismiss = { manageFolders = false })
}

/** One quiet line: what today holds and what's already done. No backlog counts, on purpose. */
private fun summaryLine(open: Int, dueToday: Int, doneToday: Int): String = buildList {
    add(when { open == 0 -> "All caught up"; dueToday > 0 -> "$dueToday for today"; else -> "No deadlines today" })
    if (doneToday > 0) add("$doneToday done today")
}.joinToString("  ·  ")

private fun greeting(hour: Int = java.time.LocalTime.now().hour): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

/** What search shows before anything is typed: recent searches, folders and common tags, all one tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSuggestions(
    recent: List<String>,
    folders: List<String>,
    tags: List<String>,
    onQuery: (String) -> Unit,
    onFolder: (String) -> Unit,
    onClearRecent: () -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = bottomPadding)) {
        @Composable
        fun label(text: String, action: String? = null, onAction: () -> Unit = {}) {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (action != null) TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(action, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        @Composable
        fun chip(text: String, onClick: () -> Unit, leading: (@Composable () -> Unit)? = null) {
            Row(
                Modifier.height(36.dp).clip(CircleShape).background(scheme.surfaceContainerHigh)
                    .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) { leading(); Spacer(Modifier.width(6.dp)) }
                Text(text, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
            }
        }
        if (recent.isEmpty() && folders.isEmpty() && tags.isEmpty()) {
            Text(
                "Type a word to look through every note. #word finds a tag.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        if (recent.isNotEmpty()) {
            label("Recent", action = "Clear", onAction = onClearRecent)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recent.forEach { q -> chip(q, onClick = { onQuery(q) }) }
            }
        }
        if (folders.isNotEmpty()) {
            label("Folders")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                folders.forEach { f -> chip(f, onClick = { onFolder(f) }, leading = { FolderMark(f, size = 16.dp) }) }
            }
        }
        if (tags.isNotEmpty()) {
            label("Tags")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { t -> chip("#$t", onClick = { onQuery("#$t") }) }
            }
        }
    }
}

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
 * Two-part header: a pinned 56dp action row, and a large area (date, greeting, one summary line and
 * three labelled chips: folder, idea web, plan my day) that folds away as the list scrolls. Once
 * folded, the folder name moves into the action row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeHeader(
    state: TopAppBarState,
    scrolled: Boolean,
    title: String,
    headline: String,
    /** The folder being shown, when it is a real one (so its colour or emoji can be shown). */
    folder: String?,
    summary: String,
    onTitle: () -> Unit,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearch: (Boolean) -> Unit,
    onSubmitSearch: () -> Unit,
    filterCount: Int,
    onFilters: () -> Unit,
    onPlanDay: () -> Unit,
    trashCount: Int,
    onTrash: () -> Unit,
    sweepCount: Int,
    onSweep: () -> Unit,
    onWeb: () -> Unit,
    onPick: () -> Unit,
    onTimeline: () -> Unit,
    onWrapUp: () -> Unit,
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
                    SearchPill(query, onQuery, onClose = { onSearch(false) }, onSubmitSearch, filterCount, onFilters, Modifier.padding(start = 4.dp, end = 8.dp))
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        // The folder name slides up into the bar as the big title scrolls away.
                        IconButton(onClick = onTitle) { Icon(Icons.Default.Menu, "Folders") }
                        Row(
                            Modifier.weight(1f).clip(CircleShape).clickable(enabled = collapsed > 0.55f, onClick = onTitle)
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
                        // Once the chips have scrolled away, their two destinations stay reachable up here.
                        if (collapsed > 0.55f) {
                            IconButton(onClick = onWeb) { Icon(painterResource(R.drawable.shell_web), "Idea web", modifier = Modifier.size(22.dp)) }
                            IconButton(onClick = onPlanDay) {
                                Icon(painterResource(R.drawable.shell_sparkle), "Plan my day", tint = scheme.tertiary, modifier = Modifier.size(22.dp))
                            }
                        }
                        IconButton(onClick = { onSearch(true) }) { Icon(Icons.Default.Search, "Search") }
                        OverflowMenu(trashCount, onTrash, sweepCount, onSweep, onSettings, onWrapUp)
                    }
                }
            }
        }

        // The greeting steps aside while searching, so results start right under the search box.
        AnimatedVisibility(
            !searching,
            enter = fadeIn(tween(180)) + expandVertically(Motion.size),
            exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
        ) {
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
                AnimatedContent(
                    targetState = headline,
                    transitionSpec = {
                        (fadeIn(tween(200, delayMillis = 60)) + slideInVertically(Motion.placement) { it / 2 }) togetherWith
                            (fadeOut(tween(120)) + slideOutVertically(Motion.placement) { -it / 2 }) using SizeTransform(clip = false)
                    },
                    label = "headline",
                ) { t ->
                    Text(
                        t, style = MaterialTheme.typography.headlineLarge, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    )
                }
                AnimatedContent(
                    targetState = summary,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                    label = "summary",
                ) { s ->
                    Text(s, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
                // Where you are and the two places worth a visit, each with its name on it.
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HeaderChip(title, onClick = onTitle, onClickLabel = "Switch folder", chevron = true) {
                        if (folder != null) FolderMark(folder, size = 18.dp)
                        else Icon(painterResource(R.drawable.ic_folder), null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    HeaderChip("Pick for me", onClick = onPick) {
                        Icon(Icons.Default.PlayArrow, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                    }
                    HeaderChip("Timeline", onClick = onTimeline) {
                        Icon(painterResource(R.drawable.shell_clock), null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    HeaderChip("Idea web", onClick = onWeb) {
                        Icon(painterResource(R.drawable.shell_web), null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                    }
                    HeaderChip("Plan my day", onClick = onPlanDay) {
                        Icon(painterResource(R.drawable.shell_sparkle), null, tint = scheme.tertiary, modifier = Modifier.size(18.dp))
                    }
                }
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

/** A small labelled pill in the header: an icon, a name, and a chevron when it opens a picker. */
@Composable
private fun HeaderChip(
    label: String,
    onClick: () -> Unit,
    onClickLabel: String? = null,
    chevron: Boolean = false,
    leading: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(interaction, 0.96f).height(44.dp).clip(CircleShape).background(scheme.surfaceContainerHigh)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .padding(start = 12.dp, end = if (chevron) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(6.dp))
        Text(
            label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp),
        )
        if (chevron) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
    onSubmit: () -> Unit,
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
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSubmit() }),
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

/** Only the housekeeping lives here now: the sweep, Trash and Settings. */
@Composable
private fun OverflowMenu(
    trashCount: Int,
    onTrash: () -> Unit,
    sweepCount: Int,
    onSweep: () -> Unit,
    onSettings: () -> Unit,
    onWrapUp: () -> Unit,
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
            item("Wrap up the day", { Icon(painterResource(R.drawable.shell_clock), null) }, action = onWrapUp)
            item("Sweep old notes", { Icon(painterResource(R.drawable.shell_sweep), null) }, trailing = sweepCount.takeIf { it > 0 }?.toString(), action = onSweep)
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

/** The receipt for automatic filing: "Undo" is the snackbar's action and "View" goes to where the note went. */
private class ReceiptVisuals(override val message: String, val onView: () -> Unit) : SnackbarVisuals {
    override val actionLabel = "Undo"
    override val withDismissAction = false
    override val duration = SnackbarDuration.Long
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
            (data.visuals as? ReceiptVisuals)?.let { r ->
                TextButton(onClick = { r.onView(); data.dismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.inverseOnSurface)) {
                    Text("View", style = MaterialTheme.typography.labelLarge)
                }
            }
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.inversePrimary)) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
