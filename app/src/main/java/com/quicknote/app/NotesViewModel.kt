package com.quicknote.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Filter(val label: String) { NOW("Now"), ALL("All"), UPCOMING("Upcoming"), DONE("Done") }

/** The AI's proposed filing: folder -> note ids. [newFolders] are folders that don't exist yet. */
data class OrganizePlan(
    val loading: Boolean = false,
    val groups: Map<String, List<String>> = emptyMap(),
    val newFolders: Set<String> = emptySet(),
    val error: String? = null,
) {
    val visible: Boolean get() = loading || error != null || groups.isNotEmpty()
}

/** The weekly folder tidy: folders that look like duplicates, waiting for the user's OK. */
data class FolderTidy(
    val loading: Boolean = false,
    val merges: List<FolderMerge> = emptyList(),
    val error: String? = null,
    /** Shown because the user asked (vs. found by the weekly check). Only then are "all tidy" and errors shown. */
    val asked: Boolean = false,
    val open: Boolean = false,
)

data class Briefing(val loading: Boolean = false, val text: String? = null, val error: String? = null)

data class AskState(
    val query: String = "",
    val loading: Boolean = false,
    val answer: String? = null,
    val noteIds: List<String> = emptyList(),
    val error: String? = null,
) {
    val visible: Boolean get() = loading || answer != null || error != null
}

class NotesViewModel(app: Application) : AndroidViewModel(app) {
    private val store = NoteStore(app)
    val prefs = Prefs(app)
    private val ctx get() = getApplication<Application>()
    private val writeLock = Mutex()
    private val inFlight = mutableSetOf<String>()

    private fun organizer(key: String) = ClaudeOrganizer(key, prefs.model) { i, o, cr, cw ->
        prefs.recordUsage(i, o, cr, cw)
    }

    /** Every note on disk, including the ones in Trash. */
    private val _notes = MutableStateFlow(purgeOldTrash(store.load()))
    /** The notes the app shows: everything that isn't in Trash. */
    val notes: StateFlow<List<Note>> = _notes.map { l -> l.filter { !it.inTrash } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _notes.value.filter { !it.inTrash })
    /** Deleted notes, newest first. They are removed for good after [TRASH_DAYS] days. */
    val trash: StateFlow<List<Note>> = _notes.map { l -> l.filter { it.inTrash }.sortedByDescending { it.deletedAt } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** The note whose full page is open, or null. Kept here so it survives a rotation or a theme change. */
    val pageRequest = androidx.compose.runtime.mutableStateOf<String?>(null)
    /** A note to show where it was filed: the home screen opens its folder and brings it into view. */
    val showInFolderRequest = androidx.compose.runtime.mutableStateOf<String?>(null)

    /** Counts up each time the Now list is emptied, to play the "all clear" moment once. */
    private val _allClear = MutableStateFlow(0)
    val allClear: StateFlow<Int> = _allClear

    private val active: List<Note> get() = _notes.value.filter { !it.inTrash }

    private fun purgeOldTrash(list: List<Note>): List<Note> {
        val cutoff = System.currentTimeMillis() - TRASH_DAYS * 24L * 60 * 60 * 1000
        val old = list.filter { n -> n.deletedAt?.let { it < cutoff } ?: false }
        val pictures = old.flatMap { it.photos }
        if (pictures.isNotEmpty()) Thread { Photos.delete(getApplication(), pictures) }.start()
        return list - old.toSet()
    }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _briefing = MutableStateFlow(Briefing())
    val briefing: StateFlow<Briefing> = _briefing.asStateFlow()

    private val _ask = MutableStateFlow(AskState())
    val ask: StateFlow<AskState> = _ask.asStateFlow()

    private val _folderList = MutableStateFlow(prefs.folders)
    private val _rules = MutableStateFlow(prefs.folderRules)
    val rules: StateFlow<List<FolderRule>> = _rules.asStateFlow()

    private val _folderStyles = MutableStateFlow(prefs.folderStyles)
    /** Colour and emoji per folder, keyed by lowercase folder name. */
    val folderStyles: StateFlow<Map<String, FolderStyle>> = _folderStyles.asStateFlow()

    private val _recentSearches = MutableStateFlow(prefs.recentSearches)
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _organize = MutableStateFlow(OrganizePlan())
    val organize: StateFlow<OrganizePlan> = _organize.asStateFlow()

    private val _tidy = MutableStateFlow(FolderTidy())
    val tidy: StateFlow<FolderTidy> = _tidy.asStateFlow()

    private var lastDeleted: Note? = null

    init {
        processPending()
        Reminders.rescheduleAll(ctx, _notes.value)
        Reminders.scheduleMorning(ctx, prefs)
        Reminders.scheduleEvening(ctx, prefs)
        Reminders.syncPinned(ctx, _notes.value)
        // The reminder notification's Done / Snooze buttons edit notes on disk; pick those up.
        NotesBus.listener = { viewModelScope.launch { reload() } }
        weeklyTidyCheck()
    }

    override fun onCleared() { NotesBus.listener = null }

    /** Re-read notes from disk (after a reminder action changed them while the app was open). */
    suspend fun reload() = writeLock.withLock {
        _notes.value = withContext(Dispatchers.IO) { store.load() }
        Reminders.syncPinned(ctx, _notes.value)
    }

    fun reloadAsync() { viewModelScope.launch { reload() } }

    // ---- Folders ------------------------------------------------------------------------------

    /** Folders the user made plus any that notes are filed in, in the user's order. */
    fun allFolders(notes: List<Note>): List<String> {
        val own = _folderList.value
        val extra = notes.mapNotNull { it.folder }.distinctBy { it.lowercase() }
            .filter { f -> own.none { it.equals(f, ignoreCase = true) } }.sortedBy { it.lowercase() }
        return own + extra
    }

    val folderNames: StateFlow<List<String>> = _folderList.asStateFlow()

    private fun saveFolders(list: List<String>) {
        val clean = list.map { cleanFolderName(it) }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        _folderList.value = clean
        prefs.folders = clean
    }

    fun createFolder(name: String): String? {
        val n = cleanFolderName(name)
        if (n.isEmpty()) return null
        val existing = allFolders(active).firstOrNull { it.equals(n, ignoreCase = true) }
        if (existing != null) return existing
        saveFolders(_folderList.value + n)
        return n
    }

    fun renameFolder(old: String, new: String) = viewModelScope.launch {
        val n = cleanFolderName(new)
        if (n.isEmpty() || n == old) return@launch
        val folders = allFolders(active)
        saveFolders(folders.map { if (it.equals(old, ignoreCase = true)) n else it })
        _rules.value = _rules.value.map { if (it.folder.equals(old, ignoreCase = true)) it.copy(folder = n) else it }
        prefs.folderRules = _rules.value
        _folderStyles.value[old.lowercase()]?.let { style ->
            saveFolderStyles(_folderStyles.value - old.lowercase() + (n.lowercase() to style))
        }
        mutate { list -> list.map { if (it.folder.equals(old, ignoreCase = true)) it.copy(folder = n) else it } }
    }

    /** Deletes the folder only; its notes become unfiled. */
    fun deleteFolder(name: String) = viewModelScope.launch {
        saveFolders(allFolders(active).filterNot { it.equals(name, ignoreCase = true) })
        _rules.value = _rules.value.filterNot { it.folder.equals(name, ignoreCase = true) }
        prefs.folderRules = _rules.value
        saveFolderStyles(_folderStyles.value - name.lowercase())
        mutate { list -> list.map { if (it.folder.equals(name, ignoreCase = true)) it.copy(folder = null) else it } }
    }

    /** Takes the named folders (lowercase) off the folder list. A folder a keyword rule files into is kept. */
    private fun dropFolders(names: Set<String>) {
        if (names.isEmpty()) return
        val ruled = _rules.value.map { it.folder.lowercase() }.toSet()
        val kept = _folderList.value.filterNot { it.lowercase() in names && it.lowercase() !in ruled }
        if (kept.size != _folderList.value.size) saveFolders(kept)
    }

    /** "Remove empty folders" was just switched on: clear out the ones that are empty right now. */
    fun removeEmptyFoldersNow() {
        val used = active.mapNotNull { it.folder?.lowercase() }.toSet()
        dropFolders(_folderList.value.map { it.lowercase() }.filter { it !in used }.toSet())
    }

    private fun saveFolderStyles(styles: Map<String, FolderStyle>) {
        _folderStyles.value = styles
        prefs.folderStyles = styles
    }

    /** Gives a folder a colour (an index into [FolderPalette], or null for the automatic one) and an emoji. */
    fun setFolderStyle(name: String, style: FolderStyle) {
        val key = name.lowercase()
        val emoji = style.emoji?.trim()?.takeIf { it.isNotEmpty() }?.let { lastGrapheme(it) }
        val clean = FolderStyle(style.color?.takeIf { it in FolderPalette.indices }, emoji)
        saveFolderStyles(if (clean == FolderStyle()) _folderStyles.value - key else _folderStyles.value + (key to clean))
    }

    /** Remembers a search so it can be offered again (newest first, no repeats). */
    fun rememberSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        val next = (listOf(q) + _recentSearches.value.filterNot { it.equals(q, ignoreCase = true) }).take(6)
        _recentSearches.value = next
        prefs.recentSearches = next
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        prefs.recentSearches = emptyList()
    }

    fun moveToFolder(id: String, folder: String?) = viewModelScope.launch {
        val f = folder?.let { createFolder(it) }
        // A hand move is a lesson for automatic filing: similar notes go there next time.
        val n = get(id)
        if (f != null && n != null && n.state == ProcessState.PROCESSED && !f.equals(n.folder, ignoreCase = true)) {
            prefs.filingLessons = Filing.remember(prefs.filingLessons, Filing.lesson(n.displayTitle, n.folder, f))
        }
        mutate { list -> list.map { if (it.id == id) it.copy(folder = f) else it } }
    }

    fun addRule(keyword: String, folder: String) {
        val k = keyword.trim()
        val f = createFolder(folder) ?: return
        if (k.isEmpty()) return
        _rules.value = _rules.value.filterNot { it.keyword.equals(k, ignoreCase = true) } + FolderRule(k, f)
        prefs.folderRules = _rules.value
    }

    fun removeRule(rule: FolderRule) {
        _rules.value = _rules.value - rule
        prefs.folderRules = _rules.value
    }

    /** File every unfiled note that matches a rule (used right after adding a rule). */
    fun applyRulesToUnfiled() = viewModelScope.launch {
        val rules = _rules.value
        var count = 0
        mutate { list -> list.map { n -> FolderRules.apply(n, rules).also { if (it.folder != n.folder) count++ } } }
        if (count > 0) _message.value = "Filed $count note${if (count == 1) "" else "s"}"
    }

    // ---- AI: organize ideas into folders ------------------------------------------------------

    fun organizeIdeas(includeFiled: Boolean = false) {
        val key = prefs.apiKey
        if (key.isBlank()) { _organize.value = OrganizePlan(error = "Add your Claude API key in Settings first."); return }
        val candidates = active.filter { !it.done && (includeFiled || it.folder == null) }
        if (candidates.isEmpty()) {
            _message.value = if (includeFiled) "No open notes to organize." else "Everything is already in a folder."
            return
        }
        _organize.value = OrganizePlan(loading = true)
        viewModelScope.launch {
            _organize.value = try {
                val existing = allFolders(active)
                val groups = withContext(Dispatchers.IO) { organizer(key).organizeFolders(candidates, existing) }
                if (groups.isEmpty()) OrganizePlan(error = "Claude couldn't find a way to group these notes.")
                else OrganizePlan(
                    groups = groups,
                    newFolders = groups.keys.filter { g -> existing.none { it.equals(g, ignoreCase = true) } }.toSet(),
                )
            } catch (e: Exception) {
                OrganizePlan(error = e.message ?: "Something went wrong")
            }
        }
    }

    fun applyOrganize(plan: OrganizePlan) = viewModelScope.launch {
        val target = mutableMapOf<String, String>()
        plan.groups.forEach { (folder, ids) -> val f = createFolder(folder) ?: folder; ids.forEach { target[it] = f } }
        mutate { list -> list.map { n -> target[n.id]?.let { n.copy(folder = it) } ?: n } }
        _organize.value = OrganizePlan()
        val newCount = plan.newFolders.size
        _message.value = "Filed ${target.size} note${if (target.size == 1) "" else "s"}" +
            if (newCount > 0) " into $newCount new folder${if (newCount == 1) "" else "s"}" else ""
    }

    fun dismissOrganize() { _organize.value = OrganizePlan() }

    // ---- AI: weekly folder tidy ---------------------------------------------------------------

    /** Once a week, quietly look for duplicate folders; if there are any, a message offers to review them. */
    private fun weeklyTidyCheck() {
        if (!prefs.weeklyTidy || prefs.apiKey.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastTidyCheck < TIDY_EVERY_MS) return
        if (allFolders(active).size < 4) return
        prefs.lastTidyCheck = now
        runTidy(asked = false)
    }

    /** "Tidy folders" in the sidebar. */
    fun tidyFoldersNow() {
        if (prefs.apiKey.isBlank()) { _tidy.value = FolderTidy(error = "Add your Claude API key in Settings first.", asked = true, open = true); return }
        if (allFolders(active).size < 2) { _message.value = "There's nothing to tidy yet."; return }
        prefs.lastTidyCheck = System.currentTimeMillis()
        runTidy(asked = true)
    }

    private fun runTidy(asked: Boolean) {
        _tidy.value = FolderTidy(loading = true, asked = asked, open = asked)
        viewModelScope.launch {
            val result = try {
                val notesNow = active
                val info = Filing.folderInfo(allFolders(notesNow), notesNow, perFolder = 4)
                val merges = withContext(Dispatchers.IO) { organizer(prefs.apiKey).suggestFolderMerges(info) }
                FolderTidy(merges = merges, asked = asked, open = asked)
            } catch (e: Exception) {
                FolderTidy(error = e.message ?: "Something went wrong", asked = asked, open = asked)
            }
            if (asked) { _tidy.value = result; return@launch }
            // Found by the weekly check: say so quietly, and only when there is something to tidy.
            _tidy.value = if (result.merges.isEmpty()) FolderTidy() else result
            if (result.merges.isNotEmpty()) _message.value = TIDY_READY
        }
    }

    /** Shows the tidy sheet with ready-made suggestions (screenshots only). */
    internal fun previewTidy(merges: List<FolderMerge>) { _tidy.value = FolderTidy(merges = merges, asked = true, open = true) }

    fun openTidy() { _tidy.value = _tidy.value.copy(open = true) }
    fun dismissTidy() { _tidy.value = FolderTidy() }

    /** Applies the merges the user kept ticked: every note moves into the kept folder, the others go away. */
    fun applyTidy(merges: List<FolderMerge>) = viewModelScope.launch {
        _tidy.value = FolderTidy()
        if (merges.isEmpty()) return@launch
        var moved = 0
        merges.forEach { m -> moved += mergeFolders(m.from, m.into) }
        val n = merges.sumOf { it.from.size }
        _message.value = "Merged $n folder${if (n == 1) "" else "s"} · moved $moved note${if (moved == 1) "" else "s"}"
    }

    /** Moves every note (and keyword rule) from [from] into [into], then removes [from]. Returns how many notes moved. */
    private suspend fun mergeFolders(from: List<String>, into: String): Int {
        val target = createFolder(into) ?: return 0
        val gone = from.map { it.lowercase() }.filter { it != target.lowercase() }.toSet()
        if (gone.isEmpty()) return 0
        var moved = 0
        mutate { list -> list.map { if (it.folder?.lowercase() in gone) { moved++; it.copy(folder = target) } else it } }
        saveFolders(allFolders(active).filterNot { it.lowercase() in gone })
        _rules.value = _rules.value.map { if (it.folder.lowercase() in gone) it.copy(folder = target) else it }
        prefs.folderRules = _rules.value
        // The kept folder keeps its own look; a merged folder's look goes with it.
        saveFolderStyles(_folderStyles.value - gone)
        // Past hand moves now point at the kept folder.
        prefs.filingLessons = prefs.filingLessons.map { l ->
            val dest = l.substringAfter(" belongs in ").substringBefore(" (not ")
            if (dest.lowercase() in gone) Filing.lesson(l.substringBefore(" belongs in ").trim('"'), null, target) else l
        }
        return moved
    }

    // ---- Reminders ----------------------------------------------------------------------------

    fun setReminder(id: String, at: Long?) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(reminderAt = at, reminderAuto = false) else it } }
        val n = get(id) ?: return@launch
        if (at == null) Reminders.cancel(ctx, id) else Reminders.schedule(ctx, n)
        _message.value = if (at == null) "Reminder removed" else "Reminder set for ${reminderLabel(at)}"
    }

    fun consumeMessage() { _message.value = null }

    private suspend fun mutate(block: (List<Note>) -> List<Note>) = writeLock.withLock {
        val before = _notes.value
        _notes.update(block)
        withContext(Dispatchers.IO) { store.save(_notes.value) }
        if (prefs.autoRemoveEmptyFolders) dropFolders(emptiedFolders(before, _notes.value))
        // Keep the lasting "pinned" notifications in step with the notes they show.
        if (before.any { it.inShade } || _notes.value.any { it.inShade }) Reminders.syncPinned(ctx, _notes.value)
    }

    private fun get(id: String) = _notes.value.firstOrNull { it.id == id }

    /**
     * Saves a new note. [spotted] is the date the capture bar showed as understood: the note has it
     * (and its reminder) from the first moment, with or without Claude.
     */
    fun addNote(text: String, spotted: DateSpotter.Spotted? = null, noDate: Boolean = false, photos: List<String> = emptyList()) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && photos.isEmpty()) return
        var note = FolderRules.apply(
            Note(rawText = trimmed, dueDate = spotted?.dueDate, dueTime = spotted?.dueTime, noDate = noDate && spotted == null, photos = photos),
            _rules.value,
        )
        if (spotted != null && prefs.autoReminder) autoReminderAt(note)?.let { note = note.copy(reminderAt = it, reminderAuto = true) }
        viewModelScope.launch {
            mutate { listOf(note) + it }
            if (note.hasUpcomingReminder) Reminders.schedule(ctx, note)
            if (prefs.apiKey.isNotBlank()) PendingSyncWorker.enqueue(ctx)
            process(note.id)
        }
    }

    /** What automatic filing just did to a note, so it can be shown and taken back. */
    data class Receipt(
        val noteId: String, val text: String, val filed: Boolean, val reminded: Boolean,
        /** The extra notes a split brain dump made, and the dump's full words, so Undo can put it back together. */
        val splitIds: List<String> = emptyList(), val fullText: String? = null,
        /** Smart list append undo: the original captured note and the target's body/rawText before appending. */
        val appendedFrom: Note? = null, val previousTargetBody: String? = null, val previousTargetRaw: String? = null,
    )
    @Volatile var lastReceipt: Receipt? = null
        private set

    /** Takes back what the receipt describes: the note leaves the folder and loses the reminder it was given. */
    fun undoReceipt(r: Receipt) = viewModelScope.launch {
        if (r.splitIds.isNotEmpty()) { unsplit(r); return@launch }
        if (r.appendedFrom != null) {
            val restored = r.appendedFrom.copy(keepWhole = true, state = ProcessState.PENDING, error = null)
            mutate { list ->
                listOf(restored) + list.map { n ->
                    if (n.id != r.noteId) n
                    else n.copy(
                        body = r.previousTargetBody ?: n.body,
                        rawText = r.previousTargetRaw ?: n.rawText,
                    )
                }
            }
            process(restored.id, force = true)
            return@launch
        }
        mutate { list ->
            list.map {
                if (it.id != r.noteId) it
                else it.copy(
                    folder = if (r.filed) null else it.folder,
                    reminderAt = if (r.reminded) null else it.reminderAt, reminderAuto = if (r.reminded) false else it.reminderAuto,
                )
            }
        }
        if (r.reminded) Reminders.cancel(ctx, r.noteId)
    }

    /**
     * Undo for a split brain dump: the extra notes go away and the first note gets the whole dump
     * back, tidied again as one note that is never split again.
     */
    private suspend fun unsplit(r: Receipt) {
        val gone = _notes.value.filter { it.id in r.splitIds }
        gone.forEach { n ->
            Reminders.cancel(ctx, n.id)
            n.calendarEventId?.let { ev -> withContext(Dispatchers.IO) { runCatching { CalendarHelper.deleteEvent(ctx, ev) } } }
        }
        val ids = r.splitIds.toSet()
        mutate { list ->
            list.filter { it.id !in ids }.map {
                if (it.id != r.noteId) it.copy(links = it.links.filterNot { l -> l in ids })
                else it.copy(
                    rawText = r.fullText ?: it.rawText, keepWhole = true, state = ProcessState.PENDING, error = null,
                    links = it.links.filterNot { l -> l in ids }, folder = if (r.filed) null else it.folder,
                )
            }
        }
        process(r.noteId, force = true)
    }

    /**
     * "Add to this idea": more words for an existing note. Claude folds them into the note, or, when
     * they are really a separate thought, they become a new note linked to it. If Claude can't be
     * reached the words are still kept, appended to the note exactly as given.
     */
    fun addToNote(id: String, addition: String) {
        val extra = addition.trim()
        if (extra.isEmpty()) return
        viewModelScope.launch {
            val original = get(id) ?: return@launch
            fun asWritten(n: Note) = n.copy(
                title = n.displayTitle, body = (n.displayBody.trim() + "\n" + extra).trim(),
                rawText = (n.rawText.trim() + "\n" + extra).trim(), state = ProcessState.PROCESSED, error = null,
            )
            val key = prefs.apiKey
            if (key.isBlank()) {
                mutate { list -> list.map { if (it.id == id) asWritten(it) else it } }
                _message.value = "Added as written. Add your Claude API key in Settings for tidy merging."
                return@launch
            }
            synchronized(inFlight) { if (!inFlight.add(id)) return@launch }
            var childId: String? = null
            try {
                // Shows the note as "organizing" while Claude decides.
                mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = null) else it } }
                val r = withContext(Dispatchers.IO) { organizer(key).addTo(original, extra) }
                if (r.separate || r.body.isBlank()) {
                    val child = Note(rawText = extra, links = listOf(id), folder = original.folder)
                    childId = child.id
                    mutate { list -> listOf(child) + list.map { if (it.id == id) it.copy(state = ProcessState.PROCESSED, error = null) else it } }
                    _message.value = "Saved as a new note linked to “${original.displayTitle.take(40)}”"
                } else {
                    mutate { list ->
                        list.map { n ->
                            if (n.id != id) n
                            // The note was changed by hand while Claude was thinking: keep those words, add these as written.
                            else if (n.title != original.title || n.body != original.body) asWritten(n).copy(edited = n.edited)
                            else {
                                val merged = n.copy(
                                    title = r.title.ifBlank { n.displayTitle }, body = r.body,
                                    rawText = (n.rawText.trim() + "\n" + extra).trim(),
                                    dueDate = r.dueDate ?: n.dueDate, dueTime = r.dueTime ?: n.dueTime,
                                    state = ProcessState.PROCESSED, error = null,
                                )
                                // A new date from the addition moves the reminder with it.
                                val dateChanged = merged.dueDate != n.dueDate || merged.dueTime != n.dueTime
                                if (dateChanged && prefs.autoReminder && !n.done) merged.copy(reminderAt = autoReminderAt(merged) ?: n.reminderAt) else merged
                            }
                        }
                    }
                    get(id)?.let { if (it.hasUpcomingReminder) Reminders.schedule(ctx, it) }
                    _message.value = "Added to “${original.displayTitle.take(40)}”"
                }
            } catch (e: Exception) {
                mutate { list -> list.map { if (it.id == id) asWritten(it) else it } }
                _message.value = "Added as written. " + (e.message ?: "Claude couldn't be reached.")
            } finally {
                synchronized(inFlight) { inFlight.remove(id) }
            }
            childId?.let { process(it) }
        }
    }

    /** Retry everything that hasn't been organized yet (e.g. captured offline or before the key was set). */
    fun processPending() {
        viewModelScope.launch {
            val waiting = active.filter { it.state != ProcessState.PROCESSED }
            if (waiting.size <= 1) { waiting.forEach { process(it.id) }; return@launch }
            // Many at once (Claude was just connected, or the phone came back online): one summary
            // at the end instead of a receipt per note chasing the last one off the screen.
            bulkFiled.set(0)
            bulk = true
            try { waiting.forEach { process(it.id) } } finally { bulk = false }
            val n = bulkFiled.get()
            if (n > 0) _message.value = "Tidied your waiting notes and filed $n into folders"
        }
    }
    @Volatile private var bulk = false
    private val bulkFiled = java.util.concurrent.atomic.AtomicInteger(0)

    fun reprocess(id: String) {
        viewModelScope.launch {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = null) else it } }
            process(id, force = true)
        }
    }

    private suspend fun process(id: String, force: Boolean = false) {
        val key = prefs.apiKey
        if (key.isBlank()) {
            // Not an error: the note is kept exactly as written and tidied later if Claude is ever connected.
            if (get(id)?.error != NO_KEY) mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = NO_KEY) else it } }
            return
        }
        synchronized(inFlight) { if (!inFlight.add(id)) return }
        try {
            // A note edited by hand is tidied from the words as they are now, not from the first draft.
            val note = (get(id) ?: return).let { if (it.edited) it.copy(rawText = (it.title + "\n" + it.body).trim()) else it }
            if (note.state == ProcessState.PROCESSED && !force) return
            if (note.rawText.isBlank() && note.photos.isEmpty()) return
            // Only a fresh capture is split; a retry, a hand-edited note, a photo note or an undone split stays one note.
            val allowSplit = prefs.splitDumps && !force && !note.edited && !note.keepWhole && note.photos.isEmpty() && Filing.mightHoldSeveral(note.rawText)
            val parts = withContext(Dispatchers.IO) {
                val events = if (prefs.calendarContext && CalendarHelper.hasPermission(ctx)) {
                    val today = LocalDate.now()
                    CalendarHelper.describe(CalendarHelper.eventsBetween(ctx, today, today.plusDays(7)))
                } else null
                val notesNow = active
                val images = note.photos.mapNotNull { Photos.readBase64Jpeg(ctx, it) }
                organizer(key).organize(
                    note, events,
                    folders = Filing.folderInfo(allFolders(notesNow), notesNow),
                    linkCandidates = NoteLinks(notesNow).candidates(note),
                    tags = Filing.topTags(notesNow),
                    lessons = prefs.filingLessons,
                    allowSplit = allowSplit,
                    base64Images = images,
                )
            }
            val current = get(id)
            // Words changed by hand while Claude was working win, and then the note stays whole.
            val changedByHand = current != null && (current.title != note.title || current.body != note.body || (current.edited && !note.edited))
            val split = parts.size > 1 && !changedByHand && current?.inTrash != true

            // Smart list append: if Claude recognized this capture as adding item(s) to an existing open list,
            // fold the items into that list directly and offer Undo to turn it back into its own note.
            val firstPart = parts.first()
            val appendTarget = if (!split && !force && !changedByHand && !note.keepWhole && note.photos.isEmpty() &&
                firstPart.appendTargetId != null && firstPart.appendItems.isNotEmpty() && current?.inTrash != true
            ) get(firstPart.appendTargetId)?.takeIf { !it.done && !it.inTrash && it.id != id } else null
            if (appendTarget != null) {
                val bullets = firstPart.appendItems.joinToString("\n") { "- $it" }
                val prevBody = appendTarget.body
                val prevRaw = appendTarget.rawText
                val nextBody = (appendTarget.displayBody.trim() + "\n" + bullets).trim()
                val nextRaw = (appendTarget.rawText.trim() + "\n" + note.rawText).trim()
                Reminders.cancel(ctx, id)
                mutate { list ->
                    list.filterNot { it.id == id }.map { n ->
                        if (n.id != appendTarget.id) n
                        else n.copy(body = nextBody, rawText = nextRaw)
                    }
                }
                if (!bulk) {
                    lastReceipt = Receipt(
                        noteId = appendTarget.id,
                        text = "Added to “${appendTarget.displayTitle.take(36)}”",
                        filed = false,
                        reminded = false,
                        appendedFrom = note,
                        previousTargetBody = prevBody,
                        previousTargetRaw = prevRaw,
                    )
                    _message.value = RECEIPT
                }
                return
            }

            val siblings = if (split) parts.map { it.id } else emptyList()
            fun withoutDate(n: Note) = n.copy(dueDate = null, dueTime = null, wantsCalendar = false)
            val organized = firstPart.let { o ->
                // A date the capture bar already showed is kept unless Claude read a different one
                // (after a split, Claude's reading per thought is the better one).
                when {
                    note.noDate -> withoutDate(o) // "Don't set a date" still stands
                    !split && o.dueDate == null && note.dueDate != null -> o.copy(dueDate = note.dueDate, dueTime = note.dueTime)
                    else -> o
                }
            }.let { if (split) it.copy(links = (it.links + siblings - it.id).distinct()) else it.copy(rawText = note.rawText) }
            var final = organized
            if (prefs.autoCalendar && organized.wantsCalendar && organized.calendarEventId == null) {
                val evId = withContext(Dispatchers.IO) { CalendarHelper.addEvent(ctx, prefs, organized) }
                if (evId != null) {
                    final = organized.copy(calendarEventId = evId)
                    _message.value = "Added to calendar: ${organized.displayTitle}"
                }
            }
            val rules = _rules.value
            // Auto-filing: the user's own folder wins, then a keyword rule, then Claude's pick
            // (which may be a brand-new folder).
            val byRule = FolderRules.apply(final.copy(folder = current?.folder), rules).folder
            val autoFolder = when {
                current?.folder != null -> current?.folder
                byRule != null -> byRule
                prefs.autoFolder -> final.suggestedFolder?.let { createFolder(it) }
                else -> null
            }
            // A note with a date gets its reminder without anyone having to remember to set one.
            // A reminder given at capture follows the date if Claude corrected it; one the user set is left alone.
            val wasAuto = current?.reminderAt != null && current.reminderAuto
            val autoAt = if (prefs.autoReminder && (current?.reminderAt == null || wasAuto) && current?.done != true) autoReminderAt(final) else null

            // The other thoughts of a split brain dump become notes of their own, filed the same way.
            val extras = if (!split) emptyList() else parts.drop(1).map { p ->
                var e = (if (note.noDate) withoutDate(p) else p).copy(links = (p.links + siblings - p.id).distinct())
                if (prefs.autoCalendar && e.wantsCalendar) {
                    withContext(Dispatchers.IO) { CalendarHelper.addEvent(ctx, prefs, e) }?.let { e = e.copy(calendarEventId = it) }
                }
                val folder = FolderRules.apply(e.copy(folder = null), rules).folder
                    ?: if (prefs.autoFolder) e.suggestedFolder?.let { createFolder(it) } else null
                val at = if (prefs.autoReminder) autoReminderAt(e) else null
                e.copy(folder = folder, reminderAt = at, reminderAuto = at != null, suggestedFolder = null, appendTargetId = null, appendItems = emptyList())
            }

            mutate { list ->
                extras + list.map {
                    // Keep what the user set while Claude was working (done, reminder, trash).
                    if (it.id != id) it else {
                        val follow = wasAuto && it.reminderAt == current?.reminderAt && !it.done && (autoAt != null || split)
                        val at = if (follow) autoAt else it.reminderAt ?: autoAt
                        val merged = final.copy(
                            done = it.done, doneAt = it.doneAt, folder = it.folder ?: autoFolder,
                            reminderAt = at, reminderAuto = when { at == null -> false; at == autoAt -> true; else -> it.reminderAuto },
                            pinned = it.pinned, inShade = it.inShade, photos = it.photos,
                            repeat = it.repeat ?: final.repeat,
                            deletedAt = it.deletedAt, suggestedFolder = null,
                            appendTargetId = null, appendItems = emptyList(),
                            edited = false, keepWhole = it.keepWhole,
                        )
                        if (it.title != note.title || it.body != note.body || (it.edited && !note.edited))
                            merged.copy(title = it.title, body = it.body, rawText = it.rawText, edited = it.edited)
                        else merged
                    }
                }
            }
            val saved = get(id)
            val reminded = autoAt != null && saved?.reminderAt == autoAt
            if (saved != null) Reminders.schedule(ctx, saved) // also clears an alarm that no longer applies
            extras.forEach { if (it.hasUpcomingReminder) Reminders.schedule(ctx, it) }
            val filed = current?.folder == null && byRule == null && autoFolder != null
            val parts2 = if (split) {
                val where = (listOfNotNull(saved?.folder) + extras.mapNotNull { it.folder }).distinctBy { it.lowercase() }
                listOfNotNull(
                    "Split into ${extras.size + 1} notes",
                    if (where.isNotEmpty()) "filed in " + where.take(3).joinToString(", ") + (if (where.size > 3) "…" else "") else null,
                )
            } else listOfNotNull(
                if (filed) "Filed in $autoFolder" else null,
                if (reminded) (if (filed) "reminder " else "Reminder set for ") + reminderLabel(autoAt!!) else null,
                saved?.repeat?.let { r -> Repeat.entries.firstOrNull { it.name == r }?.short }
                    ?.takeIf { current?.repeat == null },
            )
            if (bulk) { if (filed) bulkFiled.incrementAndGet(); bulkFiled.addAndGet(extras.count { it.folder != null }) }
            else if (parts2.isNotEmpty()) {
                lastReceipt = Receipt(
                    id, parts2.joinToString(" · "), filed = filed, reminded = reminded,
                    splitIds = extras.map { it.id }, fullText = if (split) note.rawText else null,
                )
                _message.value = RECEIPT
            }
        } catch (e: OrganizerException) {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.FAILED, error = e.message) else it } }
            if (e.message?.contains("No connection", ignoreCase = true) == true) PendingSyncWorker.enqueue(ctx)
        } catch (e: Exception) {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.FAILED, error = e.message ?: e.javaClass.simpleName) else it } }
            PendingSyncWorker.enqueue(ctx)
        } finally {
            synchronized(inFlight) { inFlight.remove(id) }
        }
    }

    fun toggleDone(id: String) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val hadNow = pickNow(active).isNotEmpty()
        // Finishing a note also unpins it; a pin is for things still waiting.
        var rolled: Note? = null
        mutate { list ->
            list.flatMap {
                if (it.id != id) listOf(it)
                else if (it.done) listOf(it.copy(done = false, doneAt = null))
                else {
                    // A repeating note moves on to its next day; this round is kept as a finished copy.
                    val roll = Repeats.roll(it, now)
                    if (roll != null) { rolled = roll.first; lastRoll = it to roll.second.id; listOf(roll.first, roll.second) }
                    else listOf(it.copy(done = true, doneAt = now, pinned = false, inShade = false))
                }
            }
        }
        val n = get(id) ?: return@launch
        if (rolled != null) Reminders.cancel(ctx, id) // today's notification goes; its Done button must not roll it again
        Reminders.schedule(ctx, n) // cancels when done, re-arms when reopened
        val back = rolled?.dueLocalDate
        // A small pat on the back when the last thing on the Now list is finished.
        if ((n.done || back != null) && hadNow && pickNow(active).isEmpty()) {
            _allClear.value += 1
            _message.value = "That's everything for now. Nice work."
        } else if (back != null) {
            _message.value = ROLLED_MESSAGE + "Done. Next one: " + DateSpotter.Spotted(back, null, emptyList()).label()
        }
    }

    /** "Break it down": asks Claude for a few small first steps and adds them to the note as a checklist. */
    fun breakDown(id: String) {
        val key = prefs.apiKey
        if (key.isBlank()) { _message.value = "Breaking a task into steps needs Claude. Connect it in Settings."; return }
        viewModelScope.launch {
            val before = get(id) ?: return@launch
            synchronized(inFlight) { if (!inFlight.add(id)) return@launch }
            try {
                // Shown as busy while Claude thinks, so the words can't be changed underneath it.
                mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = null) else it } }
                val steps = withContext(Dispatchers.IO) { organizer(key).breakDown(before) }
                mutate { list ->
                    list.map { n ->
                        if (n.id != id) n
                        else if (steps.isEmpty()) n.copy(state = before.state, error = before.error)
                        else {
                            val text = n.displayBody.trim().takeIf { it != n.displayTitle.trim() }.orEmpty()
                            val added = steps.joinToString("\n") { "- [ ] $it" }
                            n.copy(
                                title = n.displayTitle, body = listOf(text, added).filter { it.isNotBlank() }.joinToString("\n"),
                                category = if (n.isAction) n.category else "task",
                                edited = true, state = ProcessState.PROCESSED, error = null,
                            )
                        }
                    }
                }
                _message.value = if (steps.isEmpty()) "Claude had no steps to add for this one." else "Added ${steps.size} small steps"
            } catch (e: Exception) {
                mutate { list -> list.map { if (it.id == id) it.copy(state = before.state, error = before.error) else it } }
                _message.value = "Couldn't break it down. " + (e.message ?: "Claude couldn't be reached.")
            } finally {
                synchronized(inFlight) { inFlight.remove(id) }
            }
        }
    }

    /** Attaches a picked picture to a note (it is copied into the app, so it stays even if the original goes). */
    fun addPhoto(id: String, uri: android.net.Uri) = viewModelScope.launch {
        val name = withContext(Dispatchers.IO) { Photos.import(ctx, uri) }
        if (name == null) { _message.value = "That picture couldn't be opened."; return@launch }
        mutate { list -> list.map { if (it.id == id) it.copy(photos = it.photos + name) else it } }
        if (get(id)?.photos?.contains(name) != true) withContext(Dispatchers.IO) { Photos.delete(ctx, listOf(name)) } // the note went away meanwhile
    }

    fun removePhoto(id: String, name: String) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(photos = it.photos - name) else it } }
        withContext(Dispatchers.IO) { Photos.delete(ctx, listOf(name)) }
    }

    /** The last repeating note that was ticked: how it was before, and the id of the finished copy made for it. */
    private var lastRoll: Pair<Note, String>? = null

    /** Takes back the tick on a repeating note: it returns to how it was and the finished copy goes. */
    fun undoRoll() = viewModelScope.launch {
        val (before, finishedId) = lastRoll ?: return@launch
        lastRoll = null
        mutate { list -> list.filterNot { it.id == finishedId }.map { if (it.id == before.id) before else it } }
        Reminders.schedule(ctx, before)
    }

    /** Makes a note come back after it is ticked off ([repeat] null stops that). A repeating note needs a day to start from. */
    fun setRepeat(id: String, repeat: Repeat?) = viewModelScope.launch {
        mutate { list ->
            list.map {
                if (it.id != id) it
                else it.copy(repeat = repeat?.name, dueDate = it.dueDate ?: if (repeat != null && it.reminderAt == null) LocalDate.now().toString() else null)
            }
        }
    }

    // ---- Focus: one thing, an optional timer --------------------------------------------------

    /** The evening wrap-up sheet is asked for (from its notification or the menu). */
    val wrapUpRequest = androidx.compose.runtime.mutableStateOf(false)

    /** The note being focused on, or null. */
    val focusRequest = androidx.compose.runtime.mutableStateOf<String?>(null)
    /** When the running focus timer ends (epoch millis), or null when none is running. */
    val focusEndsAt = androidx.compose.runtime.mutableStateOf<Long?>(null)
    /** The length chosen for the focus timer, and whether it has just run out. Here so a rotation keeps them. */
    val focusMinutes = androidx.compose.runtime.mutableIntStateOf(25)
    val focusFinished = androidx.compose.runtime.mutableStateOf(false)
    /** Notes already offered by "Pick for me" this time round, so "Another one" moves on. */
    private val offered = mutableSetOf<String>()

    /** Chooses one thing to do and opens it in Focus. False when there is nothing to pick. */
    fun pickForMe(another: Boolean = false): Boolean {
        if (!another) offered.clear()
        var pick = pickOne(active, offered)
        if (pick == null && offered.isNotEmpty()) { offered.clear(); pick = pickOne(active, offered) } // went all the way round
        if (pick == null) { _message.value = "Nothing waiting to be done. Enjoy it."; return false }
        offered.add(pick.id)
        stopFocusTimer()
        focusFinished.value = false
        focusRequest.value = pick.id
        return true
    }

    fun focusOn(id: String) { offered.clear(); stopFocusTimer(); focusRequest.value = id }

    fun startFocusTimer(minutes: Int, title: String) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        focusMinutes.intValue = minutes
        focusFinished.value = false
        focusEndsAt.value = at
        Reminders.scheduleFocusEnd(ctx, at, title)
    }

    fun stopFocusTimer() {
        Reminders.cancelFocusEnd(ctx) // the alarm and any "Time's up" notification already showing
        focusEndsAt.value = null
    }

    /** The timer ran out while the screen was showing it: the screen says so, no notification needed. */
    fun focusTimerRanOut() { stopFocusTimer(); focusFinished.value = true }

    fun closeFocus() { stopFocusTimer(); focusFinished.value = false; focusRequest.value = null }

    /** Gives a note a fresh date ([days] from today, same time of day) and a matching reminder. */
    fun reschedule(id: String, days: Long) = viewModelScope.launch {
        val date = LocalDate.now().plusDays(days)
        mutate { list ->
            list.map { n ->
                if (n.id != id) n else {
                    // A time that has already gone by today is dropped rather than kept as "late" again.
                    val keepTime = n.dueLocalTime?.let { days > 0 || it.isAfter(java.time.LocalTime.now()) } ?: false
                    val moved = n.copy(dueDate = date.toString(), dueTime = if (keepTime) n.dueTime else null, reviewedAt = System.currentTimeMillis())
                    // With automatic reminders off, a reminder set by hand moves to the new day at its own time.
                    val byHand = n.reminderAt?.let {
                        java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                            .let { t -> date.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
                    }?.takeIf { it > System.currentTimeMillis() }
                    moved.copy(reminderAt = if (prefs.autoReminder) autoReminderAt(moved) ?: byHand else byHand)
                }
            }
        }
        get(id)?.let { n ->
            Reminders.schedule(ctx, n)
            _message.value = "Moved to " + (dueLabel(n)?.replaceFirstChar { it.lowercase() } ?: "a new day")
        }
    }

    /** Takes the date and reminder off a note, so it rests in All until it is wanted again. */
    fun unschedule(id: String) = viewModelScope.launch {
        // Its calendar event goes too: without a date there would be no way left to remove it.
        get(id)?.calendarEventId?.let { evId -> withContext(Dispatchers.IO) { CalendarHelper.deleteEvent(ctx, evId) } }
        mutate { list ->
            list.map {
                if (it.id == id) it.copy(dueDate = null, dueTime = null, reminderAt = null, calendarEventId = null, wantsCalendar = false, reviewedAt = System.currentTimeMillis())
                else it
            }
        }
        Reminders.cancel(ctx, id)
        _message.value = "Date removed. It's resting in All."
    }

    /** Turns an idea or plain note into something to do: it gets a tick circle and can show up in Now. */
    fun makeAction(id: String) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(category = "task") else it } }
        _message.value = "It's a to-do now"
    }

    /** Pins a note to the top of Now, or lets it go back to its usual place. */
    fun togglePin(id: String) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(pinned = !it.pinned, inShade = false) else it } }
        val n = get(id) ?: return@launch
        _message.value = if (n.pinned) PINNED_MESSAGE + id else "Unpinned"
    }

    /** Keeps a pinned note in the notification shade until it is done or unpinned, or takes it out again. */
    fun setInShade(id: String, on: Boolean) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(inShade = on && it.pinned && !it.done) else it } }
        // Without permission nothing would show, so ask; the answer comes back to notificationPermissionAnswered.
        if (on && !Reminders.canNotify(ctx)) _message.value = ASK_NOTIFICATIONS
    }

    /** After the notification permission prompt: show the pinned notes, or undo the request and say why. */
    fun notificationPermissionAnswered() = viewModelScope.launch {
        if (Reminders.canNotify(ctx)) { reload(); return@launch }
        if (_notes.value.none { it.inShade }) return@launch
        mutate { list -> list.map { if (it.inShade) it.copy(inShade = false) else it } }
        _message.value = "Allow notifications for QuickNote in your phone's settings to keep notes there."
    }

    /** Weekly sweep: keep an old note as it is and don't ask about it again for a while. */
    fun keepInSweep(id: String) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        mutate { list -> list.map { if (it.id == id) it.copy(reviewedAt = now) else it } }
    }

    /** The note page's autosave: only the words change, everything else about the note is left alone. */
    fun saveText(id: String, title: String, body: String) = viewModelScope.launch {
        mutate { list ->
            list.map { if (it.id == id) it.copy(title = title, body = body, edited = true, state = ProcessState.PROCESSED, error = null) else it }
        }
    }

    /** Ticks or unticks one line of a list note. */
    fun toggleItem(id: String, line: Int) = viewModelScope.launch {
        mutate { list ->
            list.map {
                if (it.id == id) it.copy(
                    title = it.displayTitle, body = Checklist.toggle(it.displayBody, line),
                    edited = true, state = ProcessState.PROCESSED, error = null,
                ) else it
            }
        }
    }

    fun update(edited: Note) = viewModelScope.launch {
        // Saved by hand in the details sheet: these words stand, and Claude won't rewrite them later.
        val kept = edited.copy(edited = true, state = ProcessState.PROCESSED, error = null)
        mutate { list -> list.map { if (it.id == kept.id) kept else it } }
        Reminders.schedule(ctx, kept)
    }

    fun setPriority(id: String, p: Priority) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(priority = p) else it } }
    }

    fun addToCalendar(id: String) = viewModelScope.launch {
        val n = get(id) ?: return@launch
        if (n.dueLocalDate == null) { _message.value = "This note has no date — edit it to add one."; return@launch }
        if (!CalendarHelper.hasPermission(ctx)) { _message.value = "Calendar permission needed (Settings)."; return@launch }
        val evId = withContext(Dispatchers.IO) { CalendarHelper.addEvent(ctx, prefs, n) }
        if (evId == null) { _message.value = "Couldn't add to calendar."; return@launch }
        mutate { list -> list.map { if (it.id == id) it.copy(calendarEventId = evId, wantsCalendar = true) else it } }
        _message.value = "Added to calendar"
    }

    fun removeFromCalendar(id: String) = viewModelScope.launch {
        val n = get(id) ?: return@launch
        n.calendarEventId?.let { evId -> withContext(Dispatchers.IO) { CalendarHelper.deleteEvent(ctx, evId) } }
        mutate { list -> list.map { if (it.id == id) it.copy(calendarEventId = null) else it } }
        _message.value = "Removed from calendar"
    }

    /** Moves a note to Trash. Nothing is lost: it can be restored for [TRASH_DAYS] days. */
    fun delete(id: String) = viewModelScope.launch {
        lastDeleted = get(id)
        Reminders.cancel(ctx, id)
        val now = System.currentTimeMillis()
        mutate { list -> list.map { if (it.id == id) it.copy(deletedAt = now) else it } }
        _message.value = "UNDO_DELETE"
    }

    fun undoDelete() = viewModelScope.launch {
        val n = lastDeleted ?: return@launch
        lastDeleted = null
        restoreNow(n.id)
    }

    /** Calendar events are only removed once a delete has settled (snackbar dismissed). */
    fun finalizeDelete() {
        val n = lastDeleted ?: return
        lastDeleted = null
        val evId = n.calendarEventId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CalendarHelper.deleteEvent(ctx, evId) }
            mutate { list -> list.map { if (it.id == n.id) it.copy(calendarEventId = null) else it } }
        }
    }

    private suspend fun restoreNow(id: String) {
        mutate { list -> list.map { if (it.id == id) it.copy(deletedAt = null) else it } }
        get(id)?.let { Reminders.schedule(ctx, it) }
    }

    fun restore(id: String) = viewModelScope.launch {
        restoreNow(id)
        _message.value = "Note restored"
    }

    fun deleteForever(id: String) = viewModelScope.launch {
        val n = get(id) ?: return@launch
        if (!n.inTrash) return@launch
        n.calendarEventId?.let { evId -> withContext(Dispatchers.IO) { CalendarHelper.deleteEvent(ctx, evId) } }
        mutate { list -> list.filterNot { it.id == id } }
        withContext(Dispatchers.IO) { Photos.delete(ctx, n.photos) }
    }

    fun emptyTrash() = viewModelScope.launch {
        val gone = _notes.value.filter { it.inTrash }
        withContext(Dispatchers.IO) { gone.forEach { n -> n.calendarEventId?.let { CalendarHelper.deleteEvent(ctx, it) } } }
        mutate { list -> list.filterNot { it.inTrash } }
        withContext(Dispatchers.IO) { Photos.delete(ctx, gone.flatMap { it.photos }) }
        _message.value = "Trash emptied"
    }

    /** Finished notes go to Trash, so a stray tap never loses anything. */
    fun clearDone() = viewModelScope.launch {
        val done = active.filter { it.done }
        if (done.isEmpty()) { _message.value = "No finished notes to clear."; return@launch }
        done.forEach { Reminders.cancel(ctx, it.id) }
        val now = System.currentTimeMillis()
        mutate { list -> list.map { if (it.done && !it.inTrash) it.copy(deletedAt = now) else it } }
        _message.value = "Moved ${done.size} finished note${if (done.size == 1) "" else "s"} to Trash"
    }

    fun planDay() {
        val key = prefs.apiKey
        if (key.isBlank()) { _briefing.value = Briefing(error = "Add your Claude API key in Settings first."); return }
        _briefing.value = Briefing(loading = true)
        viewModelScope.launch {
            _briefing.value = try {
                val text = withContext(Dispatchers.IO) {
                    val today = LocalDate.now()
                    val events = CalendarHelper.describe(CalendarHelper.eventsBetween(ctx, today, today.plusDays(1)))
                    val open = sorted(active.filter { !it.done })
                    organizer(key).planDay(events, open)
                }
                Briefing(text = text)
            } catch (e: Exception) {
                Briefing(error = e.message ?: "Something went wrong")
            }
        }
    }

    fun dismissBriefing() { _briefing.value = Briefing() }

    /** "Ask my notes": natural-language question answered by Claude with clickable note citations. */
    fun askNotes(question: String) {
        val q = question.trim()
        if (q.isEmpty()) return
        val key = prefs.apiKey
        if (key.isBlank()) {
            _ask.value = AskState(query = q, error = "Add your Claude API key in Settings to ask questions across your notes.")
            return
        }
        _ask.value = AskState(query = q, loading = true)
        viewModelScope.launch {
            _ask.value = try {
                val res = withContext(Dispatchers.IO) { organizer(key).askNotes(q, active) }
                AskState(query = q, answer = res.answer, noteIds = res.noteIds)
            } catch (e: Exception) {
                AskState(query = q, error = e.message ?: "Couldn't reach Claude right now.")
            }
        }
    }

    fun clearAsk() { _ask.value = AskState() }

    /** Saves a full .zip backup (notes, photos, folders, rules, styles, lessons) to a user-picked file. */
    fun exportBackup(uri: android.net.Uri) = viewModelScope.launch {
        try {
            val snapshot = _notes.value
            val summary = withContext(Dispatchers.IO) { Backup.exportToUri(ctx, uri, snapshot, prefs) }
            val pics = if (summary.photos > 0) " and ${summary.photos} photo${if (summary.photos == 1) "" else "s"}" else ""
            _message.value = "Backed up ${summary.notes} note${if (summary.notes == 1) "" else "s"}$pics"
        } catch (e: Exception) {
            _message.value = "Backup failed: " + (e.message ?: "couldn't write file")
        }
    }

    /** Restores a full .zip backup and refreshes notes, folders, reminders and widget. */
    fun importBackup(uri: android.net.Uri) = viewModelScope.launch {
        try {
            val summary = writeLock.withLock {
                val s = withContext(Dispatchers.IO) { Backup.importFromUri(ctx, uri, store, prefs) }
                val loaded = purgeOldTrash(store.load())
                _notes.value = loaded
                _folderList.value = prefs.folders
                _rules.value = prefs.folderRules
                _folderStyles.value = prefs.folderStyles
                Reminders.rescheduleAll(ctx, loaded)
                Reminders.syncPinned(ctx, loaded)
                s
            }
            val pics = if (summary.photos > 0) " and ${summary.photos} photo${if (summary.photos == 1) "" else "s"}" else ""
            _message.value = "Restored ${summary.notes} note${if (summary.notes == 1) "" else "s"}$pics"
        } catch (e: Exception) {
            _message.value = "Restore failed: " + (e.message ?: "invalid backup file")
        }
    }

    fun exportMarkdown(): String = buildString {
        append("# QuickNote export\n\n")
        sorted(active).forEach { n ->
            append("## ").append(if (n.done) "~~${n.displayTitle}~~" else n.displayTitle).append("\n")
            val meta = listOfNotNull(
                n.priority.name.lowercase() + " priority", n.category,
                n.dueDate?.let { "due $it${n.dueTime?.let { t -> " $t" } ?: ""}" },
                n.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
                n.folder?.let { "folder: $it" },
                n.reminderAt?.let { "reminder ${reminderLabel(it)}" },
            )
            append("_").append(meta.joinToString(" · ")).append("_\n\n")
            append(n.displayBody).append("\n\n")
        }
    }

    companion object {
        const val TRASH_DAYS = 30
        private const val DAY_MS = 24L * 60 * 60 * 1000
        const val SWEEP_AFTER_DAYS = 14
        const val NOW_MAX = 3
        /** A message that starts with this is "note pinned"; the note's id follows. */
        /** Marks a note that is waiting only because no Claude key is set (also the old wording, so older notes match). */
        const val NO_KEY = "Add your Claude API key in Settings to organize notes."
        const val RECEIPT = "RECEIPT"
        const val TIDY_READY = "TIDY_READY"
        const val TIDY_EVERY_MS = 7L * 24 * 60 * 60 * 1000
        const val ROLLED_MESSAGE = "ROLLED:"
        const val PINNED_MESSAGE = "PINNED:"
        /** A message asking the screen to request the notification permission. */
        const val ASK_NOTIFICATIONS = "ASK_NOTIFICATIONS"

        /**
         * The last visible character of [s], keeping multi-part emoji (flags, skin tones, families)
         * whole. The last one, so typing a new emoji into a one-emoji box replaces the old one.
         */
        fun lastGrapheme(s: String): String {
            val breaks = android.icu.text.BreakIterator.getCharacterInstance()
            breaks.setText(s)
            val end = breaks.last()
            val start = breaks.previous()
            return if (start == android.icu.text.BreakIterator.DONE) s else s.substring(start, end)
        }

        /**
         * The Now list: pinned notes, just-captured notes, then at most [NOW_MAX] things that matter
         * right now. Today's items come first (earliest time first), then things carried over, then
         * high priority. Pinned notes are always shown and don't use up the [NOW_MAX] places.
         */
        fun pickNow(list: List<Note>, nowMs: Long = System.currentTimeMillis(), today: LocalDate = LocalDate.now()): List<Note> {
            val open = list.filter { !it.done && !it.inTrash }
            val pinned = open.filter { it.pinned }
            val fresh = open.filter { !it.pinned && it.state != ProcessState.PROCESSED && it.title.isBlank() && it.error != NO_KEY }
            val rest = open.filter { n -> !n.pinned && fresh.none { it.id == n.id } }
            val dueToday = rest.filter { it.dueLocalDate == today && !it.isLate(nowMs) }.sortedWith(byDueTime.thenBy { it.priority.ordinal })
            val late = rest.filter { it.isLate(nowMs) }.sortedByDescending { it.dueAtMillis ?: it.reminderAt ?: 0L }
            val high = rest.filter { it.isAction && it.dueLocalDate == null && it.priority == Priority.HIGH && !it.isLate(nowMs) }
            return pinned + fresh + (dueToday + late + high).take(NOW_MAX)
        }

        /**
         * "Pick for me": the single thing most worth doing now. Pinned things first, then what has
         * slipped, what is due today, what is marked important, and finally the oldest open to-do.
         */
        fun pickOne(list: List<Note>, skip: Set<String> = emptySet(), nowMs: Long = System.currentTimeMillis(), today: LocalDate = LocalDate.now()): Note? {
            val open = list.filter { !it.done && !it.inTrash && it.isAction && it.id !in skip }
            val future = open.filter { it.dueLocalDate?.isAfter(today) == true }
            val nowish = open - future.toSet()
            return nowish.firstOrNull { it.pinned }
                ?: nowish.filter { it.isLate(nowMs) }.maxByOrNull { it.dueAtMillis ?: it.reminderAt ?: 0L }
                ?: nowish.filter { it.dueLocalDate == today }.sortedWith(byDueTime.thenBy { it.priority.ordinal }).firstOrNull()
                ?: nowish.filter { it.priority == Priority.HIGH }.minByOrNull { it.createdAt }
                ?: nowish.minWithOrNull(compareBy<Note> { it.priority.ordinal }.thenBy { it.createdAt })
                ?: future.minWithOrNull(compareBy<Note> { it.dueLocalDate }.then(byDueTime))
                // Without Claude nothing is marked as a to-do yet, so plain captured notes count too.
                ?: list.filter { !it.done && !it.inTrash && it.state != ProcessState.PROCESSED && it.category == "note" && it.id !in skip }
                    .minByOrNull { it.createdAt }
        }

        /**
         * One older idea to look at again today: something to remember (not a to-do) that has sat
         * for a month. The same one all day, a different one tomorrow.
         */
        fun resurface(list: List<Note>, today: LocalDate = LocalDate.now(), nowMs: Long = System.currentTimeMillis()): Note? {
            val cutoff = nowMs - RESURFACE_AFTER_DAYS * DAY_MS
            val old = list.filter { !it.done && !it.inTrash && !it.isAction && !it.pinned && maxOf(it.createdAt, it.reviewedAt ?: 0L) < cutoff }
                .sortedBy { it.createdAt }
            if (old.isEmpty()) return null
            return old[(today.toEpochDay() % old.size).toInt()]
        }
        const val RESURFACE_AFTER_DAYS = 30L

        /** Open notes with no date that have sat untouched for two weeks: the weekly sweep's pile. */
        fun sweepCandidates(list: List<Note>, nowMs: Long = System.currentTimeMillis()): List<Note> {
            val cutoff = nowMs - SWEEP_AFTER_DAYS * DAY_MS
            return list.filter { n ->
                !n.done && !n.inTrash && n.dueDate == null && (n.reminderAt?.let { it <= nowMs } ?: true) &&
                    maxOf(n.createdAt, n.reviewedAt ?: 0L) < cutoff
            }.sortedBy { it.createdAt }
        }

        fun doneToday(list: List<Note>, today: LocalDate = LocalDate.now()): Int {
            val start = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            return list.count { n -> n.done && !n.inTrash && (n.doneAt?.let { it >= start } ?: false) }
        }

        /**
         * When to remind about a note that has a date: at its time (15 minutes early for events),
         * or 9 AM on its day when it has no time. Null when that moment has already passed.
         */
        fun autoReminderAt(n: Note, now: java.time.LocalDateTime = java.time.LocalDateTime.now()): Long? {
            val d = n.dueLocalDate ?: return null
            val t = n.dueLocalTime
            val at = when {
                t != null -> {
                    val due = d.atTime(t)
                    val early = if (n.category == "event") due.minusMinutes(15) else due
                    if (early.isAfter(now)) early else due
                }
                d == now.toLocalDate() && !d.atTime(9, 0).isAfter(now) -> now.plusHours(1).withSecond(0).withNano(0)
                else -> d.atTime(9, 0)
            }
            if (!at.isAfter(now)) return null
            return at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

        /**
         * Folders (lowercase) that held a note in [before] and hold none in [after]; notes in Trash
         * don't count. A folder that was empty all along (one just made) is never in this set.
         */
        fun emptiedFolders(before: List<Note>, after: List<Note>): Set<String> {
            fun used(l: List<Note>) = l.filter { !it.inTrash }.mapNotNull { it.folder?.lowercase() }.toSet()
            return used(before) - used(after)
        }

        /** Inside a folder: everything, the newest first, with finished things at the end. */
        fun newestFirst(list: List<Note>): List<Note> =
            list.sortedWith(compareBy<Note> { it.done }.thenByDescending { it.createdAt })

        /** Open before done; high before low; dated items soonest first; then newest. */
        fun sorted(list: List<Note>): List<Note> = list.sortedWith(
            compareBy<Note> { it.done }
                .thenBy { !it.pinned }
                .thenBy { it.priority.ordinal }
                .thenBy { it.dueLocalDate ?: LocalDate.MAX }
                .thenByDescending { it.createdAt }
        )

        fun filter(
            list: List<Note>,
            f: Filter,
            query: String,
            folder: FolderFilter = FolderFilter.All,
            extra: SearchFilters = SearchFilters(),
            index: Map<String, String>? = null,
        ): List<Note> {
            val today = LocalDate.now()
            val idx = if (query.isBlank()) emptyMap() else index ?: Search.index(list)
            return sorted(list).filter { n ->
                val matchesFilter = when (f) {
                    Filter.NOW -> !n.done
                    Filter.ALL -> true
                    Filter.UPCOMING -> !n.done && n.dueLocalDate != null && !n.dueLocalDate!!.isAfter(today.plusDays(14))
                    Filter.DONE -> n.done
                }
                matchesFilter && folder.matches(n) && extra.matches(n) && Search.matches(n, idx[n.id], query)
            }.let { r -> when (f) { Filter.UPCOMING -> r.sortedBy { it.dueLocalDate }; Filter.NOW -> pickNow(r); else -> r } }
        }
    }
}
