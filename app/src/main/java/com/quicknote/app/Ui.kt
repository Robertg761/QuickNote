package com.quicknote.app

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quicknote.app.update.AppUpdater
import com.quicknote.app.update.UpdateSheet
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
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
        if (!CalendarHelper.hasPermission(ctx) && vm.prefs.autoCalendar) {
            calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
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

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = showSettings,
            transitionSpec = {
                if (targetState) (slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(220))) togetherWith fadeOut(tween(150))
                else fadeIn(tween(220)) togetherWith (slideOutHorizontally(tween(220)) { it / 6 } + fadeOut(tween(180)))
            },
            label = "screen",
        ) { settings ->
            if (settings) SettingsScreen(vm) { showSettings = false; vm.processPending() }
            else HomeScreen(vm, activity, notes, onEdit = { editing = it }, onSettings = { showSettings = true })
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
        ) { data -> QuickSnackbar(data) }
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
// Home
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
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    var folderFilter by remember { mutableStateOf<FolderFilter>(FolderFilter.All) }
    var extra by remember { mutableStateOf(SearchFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var folderActions by remember { mutableStateOf<String?>(null) }
    var manageFolders by remember { mutableStateOf(false) }
    val ownFolders by vm.folderNames.collectAsStateWithLifecycle()

    val folders = remember(notes, ownFolders) { vm.allFolders(notes) }
    val folderCounts = remember(notes) { notes.filter { !it.done && it.folder != null }.groupingBy { it.folder!!.lowercase() }.eachCount() }
    val unfiledCount = remember(notes) { notes.count { !it.done && it.folder == null } }
    val allTags = remember(notes) { notes.flatMap { it.tags }.map { it.lowercase() }.distinct().sorted() }
    // If the selected folder disappears (deleted or renamed), fall back to all notes.
    LaunchedEffect(folders) {
        val f = folderFilter
        if (f is FolderFilter.In && folders.none { it.equals(f.name, ignoreCase = true) }) folderFilter = FolderFilter.All
    }
    // Lowercased text per note, rebuilt only when notes change, so typing stays instant.
    val index = remember(notes) { Search.index(notes) }
    val inFolder = remember(notes, folderFilter, extra) { notes.filter { folderFilter.matches(it) && extra.matches(it) } }
    val counts = remember(inFolder) { Filter.entries.associateWith { NotesViewModel.filter(inFolder, it, "").size } }
    val shown = remember(notes, filter, query, folderFilter, extra, index) {
        NotesViewModel.filter(notes, filter, query, folderFilter, extra, index)
    }
    val today = LocalDate.now()
    val openCount = counts[Filter.OPEN] ?: 0
    val dueToday = remember(notes) { notes.count { !it.done && it.dueLocalDate == today } }
    val pendingCount = remember(notes) { notes.count { it.state != ProcessState.PROCESSED } }

    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scroll.nestedScrollConnection)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        HomeHeader(
            state = scroll.state,
            searching = searching,
            query = query,
            onQuery = { query = it },
            onSearch = { searching = it; if (!it) { query = ""; extra = SearchFilters() } },
            filterCount = extra.count,
            onFilters = { showFilters = true },
            openCount = openCount,
            dueToday = dueToday,
            pendingCount = pendingCount,
            onPlanDay = { vm.planDay() },
            onExport = {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "QuickNote export"); putExtra(Intent.EXTRA_TEXT, vm.exportMarkdown())
                }, "Export notes"))
            },
            onRetry = { vm.processPending() },
            onClearDone = { vm.clearDone() },
            onOrganize = { vm.organizeIdeas() },
            onSettings = onSettings,
        )

        CaptureCard(vm, activity)

        FolderRow(
            folders = folders, counts = folderCounts, unfiled = unfiledCount, selected = folderFilter,
            onSelect = { folderFilter = it },
            onLongPress = { folderActions = it },
            onNew = { newFolder = true },
            onOrganize = { vm.organizeIdeas() },
            onManage = { manageFolders = true },
        )

        FilterRow(filter = filter, counts = counts, onSelect = { filter = it })

        AnimatedVisibility(searching && (query.isNotBlank() || !extra.isEmpty)) {
            val what = if (query.isNotBlank()) " for “${query.trim()}”" else ""
            val withFilters = if (!extra.isEmpty) " · ${extra.count} filter${if (extra.count == 1) "" else "s"}" else ""
            Text(
                "${shown.size} result${if (shown.size == 1) "" else "s"}$what$withFilters",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
            )
        }

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        NotesList(
            notes = shown,
            grouped = filter == Filter.ALL || filter == Filter.OPEN,
            vm = vm,
            onEdit = onEdit,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = navBottom + 48.dp),
        )
    }

    if (showFilters) FilterSheet(extra, allTags, onChange = { extra = it }, onDismiss = { showFilters = false })
    if (newFolder) {
        TextInputDialog("New folder", placeholder = "e.g. App ideas", confirmLabel = "Create", onDismiss = { newFolder = false }) {
            vm.createFolder(it)?.let { f -> folderFilter = FolderFilter.In(f) }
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
    if (manageFolders) ManageFoldersSheet(vm, folders, folderCounts, onDismiss = { manageFolders = false })
}

private fun greeting(now: LocalTime = LocalTime.now()) = when (now.hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Good night"
}

/**
 * Two-part header: a pinned 56dp action row, and a collapsing area (date, greeting, Plan-my-day card)
 * that folds away as the notes list scrolls, driven by an exit-until-collapsed scroll behavior.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeHeader(
    state: TopAppBarState,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearch: (Boolean) -> Unit,
    filterCount: Int,
    onFilters: () -> Unit,
    openCount: Int,
    dueToday: Int,
    pendingCount: Int,
    onPlanDay: () -> Unit,
    onOrganize: () -> Unit,
    onExport: () -> Unit,
    onRetry: () -> Unit,
    onClearDone: () -> Unit,
    onSettings: () -> Unit,
) {
    val collapsed = state.collapsedFraction
    val hello = greeting()
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(60.dp).padding(start = 8.dp, end = 4.dp), contentAlignment = Alignment.CenterStart) {
            AnimatedContent(
                targetState = searching,
                transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.96f)) togetherWith fadeOut(tween(120)) },
                label = "search",
            ) { isSearching ->
                if (isSearching) {
                    SearchPill(query, onQuery, onClose = { onSearch(false) }, filterCount, onFilters, Modifier.padding(start = 8.dp, end = 12.dp))
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).padding(start = 12.dp)) {
                            // Brand mark while expanded, greeting once collapsed.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.graphicsLayer { alpha = (1f - collapsed * 2f).coerceIn(0f, 1f) },
                            ) {
                                Icon(painterResource(R.drawable.shell_sparkle), null, tint = SparkColor, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("QuickNote", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                hello, style = MaterialTheme.typography.titleLarge, maxLines = 1,
                                modifier = Modifier.graphicsLayer { alpha = ((collapsed - 0.5f) * 2f).coerceIn(0f, 1f) },
                            )
                        }
                        AnimatedVisibility(collapsed > 0.6f, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                            IconButton(onClick = onPlanDay) {
                                Icon(painterResource(R.drawable.shell_sparkle), "Plan my day", tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        IconButton(onClick = { onSearch(true) }) { Icon(Icons.Default.Search, "Search") }
                        OverflowMenu(pendingCount, onPlanDay, onOrganize, onExport, onRetry, onClearDone, onSettings)
                    }
                }
            }
        }

        CollapsingArea(state) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp)
                    .graphicsLayer { alpha = (1f - collapsed * 1.6f).coerceIn(0f, 1f) },
            ) {
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Spacer(Modifier.height(2.dp))
                Text(hello, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.height(14.dp))
                PlanDayCard(openCount, dueToday, onPlanDay)
            }
        }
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
private fun PlanDayCard(openCount: Int, dueToday: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(scheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.shell_sparkle), null, tint = scheme.tertiary, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Plan my day", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                val sub = when {
                    openCount == 0 -> "Claude lines up your calendar and tasks"
                    dueToday > 0 -> "$openCount open · $dueToday due today"
                    else -> "$openCount open · Claude lines them up with your calendar"
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = scheme.onSurfaceVariant)
        }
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
            item("Plan my day", { Icon(painterResource(R.drawable.shell_sparkle), null, tint = MaterialTheme.colorScheme.tertiary) }, action = onPlanDay)
            item("Organize into folders", { Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.tertiary) }, action = onOrganize)
            item("Export as Markdown", { Icon(painterResource(R.drawable.shell_export), null) }, action = onExport)
            item("Retry unprocessed", { Icon(Icons.Default.Refresh, null) }, trailing = pendingCount.takeIf { it > 0 }?.toString(), action = onRetry)
            item("Clear completed", { Icon(painterResource(R.drawable.shell_sweep), null) }, action = onClearDone)
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            item("Settings", { Icon(Icons.Default.Settings, null) }, action = onSettings)
        }
    }
}

@Composable
private fun FilterRow(filter: Filter, counts: Map<Filter, Int>, onSelect: (Filter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(Filter.entries) { f -> FilterPill(f.label, counts[f] ?: 0, selected = f == filter) { onSelect(f) } }
    }
}

@Composable
private fun FilterPill(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) scheme.primary else scheme.surfaceContainerHigh, tween(200), label = "pillBg")
    val fg by animateColorAsState(if (selected) scheme.onPrimary else scheme.onSurfaceVariant, tween(200), label = "pillFg")
    Row(
        Modifier.height(36.dp).clip(CircleShape).background(bg).clickable(onClick = onClick).padding(start = 14.dp, end = if (count > 0) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.defaultMinSize(minWidth = 24.dp).height(24.dp).clip(CircleShape)
                    .background(if (selected) scheme.onPrimary.copy(alpha = 0.18f) else scheme.surfaceContainerLowest)
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) { Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = fg) }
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
