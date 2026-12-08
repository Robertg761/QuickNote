package com.quicknote.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Filter(val label: String) { ALL("All"), HIGH("High"), UPCOMING("Upcoming"), OPEN("Open"), DONE("Done") }

data class Briefing(val loading: Boolean = false, val text: String? = null, val error: String? = null)

class NotesViewModel(app: Application) : AndroidViewModel(app) {
    private val store = NoteStore(app)
    val prefs = Prefs(app)
    private val ctx get() = getApplication<Application>()
    private val writeLock = Mutex()
    private val inFlight = mutableSetOf<String>()

    private val _notes = MutableStateFlow(store.load())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _briefing = MutableStateFlow(Briefing())
    val briefing: StateFlow<Briefing> = _briefing.asStateFlow()

    private var lastDeleted: Note? = null

    init { processPending() }

    fun consumeMessage() { _message.value = null }

    private suspend fun mutate(block: (List<Note>) -> List<Note>) = writeLock.withLock {
        _notes.update(block)
        withContext(Dispatchers.IO) { store.save(_notes.value) }
    }

    private fun get(id: String) = _notes.value.firstOrNull { it.id == id }

    fun addNote(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val note = Note(rawText = trimmed)
        viewModelScope.launch {
            mutate { listOf(note) + it }
            process(note.id)
        }
    }

    /** Retry everything that hasn't been organized yet (e.g. captured offline or before the key was set). */
    fun processPending() {
        viewModelScope.launch {
            _notes.value.filter { it.state != ProcessState.PROCESSED }.forEach { process(it.id) }
        }
    }

    fun reprocess(id: String) {
        viewModelScope.launch {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = null) else it } }
            process(id, force = true)
        }
    }

    private suspend fun process(id: String, force: Boolean = false) {
        val key = prefs.apiKey
        if (key.isBlank()) {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.PENDING, error = "Add your Claude API key in Settings to organize notes.") else it } }
            return
        }
        synchronized(inFlight) { if (!inFlight.add(id)) return }
        try {
            val note = get(id) ?: return
            if (note.state == ProcessState.PROCESSED && !force) return
            val organized = withContext(Dispatchers.IO) {
                val events = if (prefs.calendarContext && CalendarHelper.hasPermission(ctx)) {
                    val today = LocalDate.now()
                    CalendarHelper.describe(CalendarHelper.eventsBetween(ctx, today, today.plusDays(7)))
                } else null
                ClaudeOrganizer(key, prefs.model).organize(note, events)
            }
            var final = organized
            if (prefs.autoCalendar && organized.wantsCalendar && organized.calendarEventId == null) {
                val evId = withContext(Dispatchers.IO) { CalendarHelper.addEvent(ctx, prefs, organized) }
                if (evId != null) {
                    final = organized.copy(calendarEventId = evId)
                    _message.value = "Added to calendar: ${organized.displayTitle}"
                }
            }
            mutate { list -> list.map { if (it.id == id) final.copy(done = it.done) else it } }
        } catch (e: OrganizerException) {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.FAILED, error = e.message) else it } }
        } catch (e: Exception) {
            mutate { list -> list.map { if (it.id == id) it.copy(state = ProcessState.FAILED, error = e.message ?: e.javaClass.simpleName) else it } }
        } finally {
            synchronized(inFlight) { inFlight.remove(id) }
        }
    }

    fun toggleDone(id: String) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == id) it.copy(done = !it.done) else it } }
    }

    fun update(edited: Note) = viewModelScope.launch {
        mutate { list -> list.map { if (it.id == edited.id) edited else it } }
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

    fun delete(id: String) = viewModelScope.launch {
        lastDeleted = get(id)
        mutate { list -> list.filterNot { it.id == id } }
        _message.value = "UNDO_DELETE"
    }

    fun undoDelete() = viewModelScope.launch {
        val n = lastDeleted ?: return@launch
        lastDeleted = null
        mutate { list -> (list + n).sortedByDescending { it.createdAt } }
    }

    /** Calendar events are only deleted once a delete is final (snackbar dismissed). */
    fun finalizeDelete() {
        val n = lastDeleted ?: return
        lastDeleted = null
        n.calendarEventId?.let { evId -> viewModelScope.launch(Dispatchers.IO) { CalendarHelper.deleteEvent(ctx, evId) } }
    }

    fun clearDone() = viewModelScope.launch { mutate { list -> list.filterNot { it.done } } }

    fun planDay() {
        val key = prefs.apiKey
        if (key.isBlank()) { _briefing.value = Briefing(error = "Add your Claude API key in Settings first."); return }
        _briefing.value = Briefing(loading = true)
        viewModelScope.launch {
            _briefing.value = try {
                val text = withContext(Dispatchers.IO) {
                    val today = LocalDate.now()
                    val events = CalendarHelper.describe(CalendarHelper.eventsBetween(ctx, today, today.plusDays(1)))
                    val open = sorted(_notes.value.filter { !it.done })
                    ClaudeOrganizer(key, prefs.model).planDay(events, open)
                }
                Briefing(text = text)
            } catch (e: Exception) {
                Briefing(error = e.message ?: "Something went wrong")
            }
        }
    }

    fun dismissBriefing() { _briefing.value = Briefing() }

    fun exportMarkdown(): String = buildString {
        append("# QuickNote export\n\n")
        sorted(_notes.value).forEach { n ->
            append("## ").append(if (n.done) "~~${n.displayTitle}~~" else n.displayTitle).append("\n")
            val meta = listOfNotNull(
                n.priority.name.lowercase() + " priority", n.category,
                n.dueDate?.let { "due $it${n.dueTime?.let { t -> " $t" } ?: ""}" },
                n.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
            )
            append("_").append(meta.joinToString(" · ")).append("_\n\n")
            append(n.displayBody).append("\n\n")
        }
    }

    companion object {
        /** Open before done; high before low; dated items soonest first; then newest. */
        fun sorted(list: List<Note>): List<Note> = list.sortedWith(
            compareBy<Note> { it.done }
                .thenBy { it.priority.ordinal }
                .thenBy { it.dueLocalDate ?: LocalDate.MAX }
                .thenByDescending { it.createdAt }
        )

        fun filter(list: List<Note>, f: Filter, query: String): List<Note> {
            val today = LocalDate.now()
            val q = query.trim().lowercase()
            return sorted(list).filter { n ->
                val matchesFilter = when (f) {
                    Filter.ALL -> true
                    Filter.HIGH -> n.priority == Priority.HIGH && !n.done
                    Filter.UPCOMING -> !n.done && n.dueLocalDate != null && !n.dueLocalDate!!.isAfter(today.plusDays(14))
                    Filter.OPEN -> !n.done
                    Filter.DONE -> n.done
                }
                matchesFilter && (q.isEmpty() || listOf(n.title, n.body, n.rawText, n.category, n.tags.joinToString(" "))
                    .any { it.lowercase().contains(q) })
            }.let { r -> if (f == Filter.UPCOMING) r.sortedBy { it.dueLocalDate } else r }
        }
    }
}
