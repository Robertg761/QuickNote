package com.quicknote.app

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** The tickable rows of a list note. Used on the note's card and on its page. */
@Composable
fun ChecklistRows(items: List<Checklist.Item>, max: Int, onToggle: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val box = RoundedCornerShape(6.dp)
    Column(modifier) {
        items.take(max).forEach { item ->
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .toggleable(value = item.checked, role = Role.Checkbox, onValueChange = { onToggle(item.line) })
                    .heightIn(min = 44.dp).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(20.dp).clip(box).background(if (item.checked) cs.primary else Color.Transparent)
                        .border(1.5.dp, if (item.checked) cs.primary else cs.outline, box),
                    contentAlignment = Alignment.Center,
                ) { if (item.checked) Icon(Icons.Default.Check, null, tint = cs.onPrimary, modifier = Modifier.size(14.dp)) }
                Spacer(Modifier.width(12.dp))
                Text(
                    item.text, style = MaterialTheme.typography.bodyMedium,
                    color = if (item.checked) cs.onSurfaceVariant else cs.onSurface,
                    textDecoration = if (item.checked) TextDecoration.LineThrough else null,
                )
            }
        }
        val done = items.count { it.checked }
        val hidden = items.size - max
        Text(
            (if (hidden > 0) "$hidden more  ·  " else "") + "$done of ${items.size} done",
            style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * A whole page for one note: its title and text are edited in place and saved by themselves, a
 * list can be ticked and added to, and connected notes are one tap away.
 */
@Composable
fun NotePage(noteId: String, vm: NotesViewModel, onClose: () -> Unit, onDetails: (Note) -> Unit, onOpen: (String) -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val n = notes.firstOrNull { it.id == noteId }
    if (n == null) {
        // Deleted while open (or already gone): nothing to show.
        LaunchedEffect(noteId) { onClose() }
        return
    }
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(noteId) { focusManager.clearFocus() } // the capture bar lets go of the keyboard

    var title by remember(noteId) { mutableStateOf(n.displayTitle) }
    // A one-line note is its own title; don't show the same sentence twice.
    var body by remember(noteId) { mutableStateOf(n.displayBody.takeIf { it.trim() != n.displayTitle.trim() }.orEmpty()) }
    // The text as last saved from here, and the note's stored text at that moment, to tell a change
    // made elsewhere (Claude finishing its tidy-up) from our own.
    var baseTitle by remember(noteId) { mutableStateOf(title) }
    var baseBody by remember(noteId) { mutableStateOf(body) }
    var seenTitle by remember(noteId) { mutableStateOf(n.title) }
    var seenBody by remember(noteId) { mutableStateOf(n.body) }
    val dirty = title != baseTitle || body != baseBody

    fun saveNow() {
        if (title == baseTitle && body == baseBody) return
        vm.saveText(noteId, title, body)
        baseTitle = title; baseBody = body; seenTitle = title; seenBody = body
    }
    LaunchedEffect(n.title, n.body) {
        if ((n.title != seenTitle || n.body != seenBody) && title == baseTitle && body == baseBody) {
            title = n.displayTitle; body = n.displayBody.takeIf { it.trim() != n.displayTitle.trim() }.orEmpty()
            baseTitle = title; baseBody = body; seenTitle = n.title; seenBody = n.body
        }
    }
    // Saved a moment after you stop typing, and always on the way out.
    LaunchedEffect(title, body) { if (title != baseTitle || body != baseBody) { delay(600); saveNow() } }
    DisposableEffect(noteId) { onDispose { saveNow() } }
    BackHandler { saveNow(); onClose() }

    // While Claude is tidying this note or working an addition into it, the words wait: typing
    // into a text that is about to be replaced is how words get lost.
    val busy = n.state == ProcessState.PENDING && n.error == null

    val allItems = remember(body) { Checklist.items(body) }
    val tickable = allItems.size >= 2 && Checklist.tickable(n.copy(body = body, edited = true))
    val items = if (tickable) allItems else emptyList()
    val isList = items.size >= 2
    var asText by remember(noteId) { mutableStateOf(false) }
    var newItem by remember(noteId) { mutableStateOf("") }

    var reminding by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var showWeb by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addPhoto(noteId, uri)
    }
    viewing?.let { name ->
        PhotoViewer(name, onRemove = { viewing = null; vm.removePhoto(noteId, name) }, onDismiss = { viewing = null })
    }
    if (reminding) ReminderDialog(n, onDismiss = { reminding = false }, onSet = { vm.setReminder(n.id, it); reminding = false }, onRepeat = { vm.setRepeat(n.id, it) })
    if (moving) MoveToFolderDialog(
        current = n.folder, folders = vm.allFolders(notes),
        onDismiss = { moving = false }, onPick = { vm.moveToFolder(n.id, it); moving = false },
    )
    if (adding) AddToNoteDialog(n, autoSave = vm.prefs.autoSaveVoice, onDismiss = { adding = false }, onAdd = { saveNow(); vm.addToNote(n.id, it); adding = false })
    if (showWeb) IdeaWeb(notes, onOpen = { showWeb = false; saveNow(); onOpen(it) }, onDismiss = { showWeb = false }, focusId = noteId)

    val titleStyle = MaterialTheme.typography.headlineSmall.copy(color = cs.onSurface)
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface)

    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { saveNow(); onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                Text(if (busy) "Claude is tidying this…" else if (dirty) "Saving…" else "Saved", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
            }

            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                PageField(title, { title = it.replace("\n", " ") }, "Title", titleStyle, singleLine = false, readOnly = busy)
                val facts = listOfNotNull(
                    dueLabel(n),
                    n.reminderAt?.takeIf { it > System.currentTimeMillis() && n.dueLocalDate == null }?.let { "Reminder " + reminderLabel(it) },
                    n.folder,
                    if (n.pinned) "Pinned" else null,
                    if (n.done) "Done" else null,
                )
                if (facts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(18.dp))

                if (n.photos.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        n.photos.forEach { name ->
                            NotePhoto(name, Modifier.size(112.dp).clip(MaterialTheme.shapes.medium), onClick = { viewing = name })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (isList && !asText) {
                    val prose = remember(body) { Checklist.prose(body) }
                    if (prose.isNotEmpty() && prose != title.trim()) {
                        Text(
                            prose, style = bodyStyle,
                            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Edit as text") { asText = true },
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    ChecklistRows(items, max = Int.MAX_VALUE, onToggle = { if (!busy) body = Checklist.toggle(body, it) })
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Add, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        fun addItem() { if (newItem.isNotBlank()) { body = Checklist.add(body, newItem); newItem = "" } }
                        Box(Modifier.weight(1f)) {
                            PageField(
                                newItem, { newItem = it }, "Add an item", MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                                singleLine = true, imeAction = ImeAction.Done, onDone = { addItem() },
                            )
                        }
                        if (newItem.isNotBlank()) TextButton(onClick = { addItem() }) { Text("Add") }
                    }
                    TextButton(onClick = { asText = true }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Edit as text") }
                } else {
                    PageField(body, { body = it }, "Write here…", bodyStyle, singleLine = false, modifier = Modifier.heightIn(min = if (body.isBlank()) 160.dp else 0.dp), readOnly = busy)
                    if (isList) TextButton(onClick = { asText = false }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Show as a checklist") }
                    else if (allItems.size >= 2 && !busy) TextButton(
                        onClick = { body = Checklist.makeTickable(body); asText = false }, contentPadding = PaddingValues(horizontal = 0.dp),
                    ) { Text("Make this a checklist") }
                    else if (body.isBlank()) Text(
                        "Start lines with \"- \" to make a list you can tick off.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                val related = remember(notes, noteId) { NoteLinks(notes).related(n) }
                if (related.isNotEmpty()) {
                    // Right under the words, set apart by a hairline, so it reads as part of this note.
                    Spacer(Modifier.height(20.dp))
                    HorizontalDivider(color = cs.outlineVariant)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Connected", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showWeb = true }) { Text("See web") }
                    }
                    related.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button, onClickLabel = "Open connected note") { saveNow(); onOpen(r.id) }
                                .heightIn(min = 44.dp).padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(r.folder?.let { folderColorOf(it, LocalFolderStyles.current) } ?: cs.outline))
                            Spacer(Modifier.width(12.dp))
                            Text(r.displayTitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            r.folder?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }

            // Two everyday actions that always fit, and everything else one tap away under More.
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillAction(painterResource(R.drawable.ic_mic), "Add to this", tint = cs.primary, onClick = { adding = true }, modifier = Modifier.weight(1f))
                PillAction(
                    rememberVectorPainter(Icons.Outlined.Notifications), if (n.hasUpcomingReminder) "Reminder" else "Remind",
                    tint = if (n.hasUpcomingReminder) cs.tertiary else cs.onSurfaceVariant, onClick = { reminding = true },
                    modifier = Modifier.weight(1f),
                )
                var more by remember { mutableStateOf(false) }
                Box {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainer)
                            .clickable(role = Role.Button) { more = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.MoreVert, "More actions", tint = cs.onSurface) }
                    DropdownMenu(
                        expanded = more, onDismissRequest = { more = false },
                        shape = MaterialTheme.shapes.medium,
                        containerColor = cs.surfaceContainerLow,
                        tonalElevation = 2.dp, shadowElevation = 6.dp,
                    ) {
                        @Composable
                        fun item(label: String, icon: androidx.compose.ui.graphics.painter.Painter, tint: Color = cs.onSurfaceVariant, action: () -> Unit) = DropdownMenuItem(
                            text = { Text(label, style = MaterialTheme.typography.bodyLarge, color = if (tint == cs.error) cs.error else cs.onSurface) },
                            leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) },
                            onClick = { more = false; action() },
                            contentPadding = PaddingValues(horizontal = 16.dp),
                        )
                        item("Add photo", rememberVectorPainter(Icons.Default.Add)) {
                            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        if (!n.done && !busy) item("Break it down", painterResource(R.drawable.list_ic_sparkle), tint = cs.tertiary) { saveNow(); vm.breakDown(n.id) }
                        item(if (n.folder == null) "Put in a folder" else "Move to folder", painterResource(R.drawable.ic_folder)) { moving = true }
                        if (!n.done) item(if (n.pinned) "Unpin" else "Pin", painterResource(R.drawable.shell_pin), tint = if (n.pinned) cs.primary else cs.onSurfaceVariant) { vm.togglePin(n.id) }
                        item("Share", rememberVectorPainter(Icons.Outlined.Share)) {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, title + "\n\n" + body)
                            }, "Share note"))
                        }
                        item("Details", rememberVectorPainter(Icons.Outlined.Info)) { saveNow(); onDetails(n.copy(title = title, body = body)) }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = cs.outlineVariant)
                        item("Delete", rememberVectorPainter(Icons.Outlined.Delete), tint = cs.error) { onClose(); vm.delete(n.id) }
                    }
                }
            }
        }
    }
}

/** One picture, as large as the screen allows, with a way to take it off the note. */
@Composable
private fun PhotoViewer(name: String, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Remove this photo?") },
        text = { Text("It comes off the note and can't be brought back. The original in your gallery isn't touched.") },
        confirmButton = { TextButton(onClick = { asking = false; onRemove() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep") } },
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            NotePhoto(name, Modifier.fillMaxSize(), targetPx = 1600, crop = false)
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().systemBarsPadding().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { asking = true }) { Text("Remove photo", color = Color.White) }
            }
        }
    }
}

/** A borderless text field that reads like the page itself. */
@Composable
private fun PageField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Default,
    onDone: () -> Unit = {},
    readOnly: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    BasicTextField(
        value = value, onValueChange = onValueChange, textStyle = style, singleLine = singleLine, readOnly = readOnly,
        cursorBrush = SolidColor(cs.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = style.copy(color = cs.onSurfaceVariant.copy(alpha = 0.7f)))
                inner()
            }
        },
    )
}
