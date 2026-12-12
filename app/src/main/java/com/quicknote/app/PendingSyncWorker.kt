package com.quicknote.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Organizes notes that were captured offline as soon as connectivity returns, even if the user
 * hasn't reopened QuickNote yet — so dates, reminders and calendar events still fire on time.
 */
class PendingSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        val key = prefs.apiKey
        if (key.isBlank()) return@withContext Result.success()

        val store = NoteStore(ctx)
        val initial = store.load()
        val waiting = initial.filter {
            !it.inTrash && it.state != ProcessState.PROCESSED && it.error != NotesViewModel.NO_KEY &&
                (it.rawText.isNotBlank() || it.photos.isNotEmpty())
        }
        if (waiting.isEmpty()) return@withContext Result.success()

        val organizer = ClaudeOrganizer(key, prefs.model) { i, o, cr, cw -> prefs.recordUsage(i, o, cr, cw) }
        val events = if (prefs.calendarContext && CalendarHelper.hasPermission(ctx)) {
            val today = LocalDate.now()
            CalendarHelper.describe(CalendarHelper.eventsBetween(ctx, today, today.plusDays(7)))
        } else null

        var shouldRetry = false
        var changed = false
        val rules = prefs.folderRules

        for (item in waiting) {
            val allNow = store.load()
            val activeNow = allNow.filter { !it.inTrash }
            val current = activeNow.firstOrNull { it.id == item.id } ?: continue
            if (current.state == ProcessState.PROCESSED) continue
            val note = if (current.edited) current.copy(rawText = (current.title + "\n" + current.body).trim()) else current
            val images = note.photos.mapNotNull { Photos.readBase64Jpeg(ctx, it) }
            if (note.rawText.isBlank() && images.isEmpty()) continue

            try {
                val allFolders = (prefs.folders + activeNow.mapNotNull { it.folder }).distinctBy { it.lowercase() }
                val parts = organizer.organize(
                    note = note,
                    upcomingEvents = events,
                    folders = Filing.folderInfo(allFolders, activeNow),
                    linkCandidates = NoteLinks(activeNow).candidates(note),
                    tags = Filing.topTags(activeNow),
                    lessons = prefs.filingLessons,
                    allowSplit = false,
                    base64Images = images,
                )
                var organized = parts.first().let { o ->
                    when {
                        note.noDate -> o.copy(dueDate = null, dueTime = null, wantsCalendar = false)
                        o.dueDate == null && note.dueDate != null -> o.copy(dueDate = note.dueDate, dueTime = note.dueTime)
                        else -> o
                    }
                }.copy(rawText = note.rawText)

                if (prefs.autoCalendar && organized.wantsCalendar && organized.calendarEventId == null) {
                    CalendarHelper.addEvent(ctx, prefs, organized)?.let { evId ->
                        organized = organized.copy(calendarEventId = evId)
                    }
                }
                val byRule = FolderRules.apply(organized.copy(folder = current.folder), rules).folder
                val autoFolder = when {
                    current.folder != null -> current.folder
                    byRule != null -> byRule
                    prefs.autoFolder -> organized.suggestedFolder?.also { f ->
                        if (prefs.folders.none { it.equals(f, ignoreCase = true) }) prefs.folders = prefs.folders + f
                    }
                    else -> null
                }
                val wasAuto = current.reminderAt != null && current.reminderAuto
                val autoAt = if (prefs.autoReminder && (current.reminderAt == null || wasAuto) && !current.done) {
                    NotesViewModel.autoReminderAt(organized)
                } else null

                var savedNote: Note? = null
                store.update { list ->
                    list.map { n ->
                        if (n.id != item.id) n else {
                            val follow = wasAuto && n.reminderAt == current.reminderAt && !n.done && autoAt != null
                            val at = if (follow) autoAt else n.reminderAt ?: autoAt
                            val merged = organized.copy(
                                done = n.done, doneAt = n.doneAt, folder = n.folder ?: autoFolder,
                                reminderAt = at, reminderAuto = when { at == null -> false; at == autoAt -> true; else -> n.reminderAuto },
                                pinned = n.pinned, inShade = n.inShade, photos = n.photos,
                                repeat = n.repeat ?: organized.repeat,
                                deletedAt = n.deletedAt, suggestedFolder = null,
                                appendTargetId = null, appendItems = emptyList(),
                                edited = n.edited, keepWhole = n.keepWhole,
                            )
                            savedNote = merged
                            merged
                        }
                    }
                }
                savedNote?.let { Reminders.schedule(ctx, it) }
                changed = true
            } catch (e: OrganizerException) {
                val msg = e.message.orEmpty()
                if ("No connection" in msg || "rate limited" in msg || "having trouble" in msg) {
                    shouldRetry = true
                } else {
                    store.update { list -> list.map { if (it.id == item.id) it.copy(state = ProcessState.FAILED, error = msg) else it } }
                    changed = true
                }
            } catch (_: Exception) {
                shouldRetry = true
            }
        }

        if (changed) NotesBus.changed()
        if (shouldRetry) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "quicknote_pending_sync"

        fun enqueue(ctx: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = OneTimeWorkRequestBuilder<PendingSyncWorker>()
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(ctx.applicationContext)
                    .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, req)
            }
        }
    }
}
