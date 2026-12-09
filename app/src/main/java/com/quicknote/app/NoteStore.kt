package com.quicknote.app

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Notes are kept in a single JSON file in app-private storage. A second copy (at most a day old)
 * sits next to it, and a notes file that can't be read is set aside instead of being overwritten,
 * so a damaged file never silently turns into an empty list.
 */
class NoteStore(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val file = File(context.filesDir, "notes.json")
    private val backup = File(context.filesDir, "notes.backup.json")

    private fun parse(f: File): List<Note>? = runCatching {
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)) }
    }.getOrNull()

    fun load(): List<Note> = synchronized(LOCK) {
        if (!file.exists()) return@synchronized (if (backup.exists()) parse(backup) else null) ?: emptyList()
        parse(file) ?: run {
            // Unreadable: keep the damaged file for recovery and fall back to the backup copy.
            runCatching { file.copyTo(File(file.parentFile, "notes.damaged-${System.currentTimeMillis()}.json"), overwrite = true) }
            (if (backup.exists()) parse(backup) else null) ?: emptyList()
        }
    }

    fun save(notes: List<Note>) {
        synchronized(LOCK) {
            // Refresh the backup from the last good file at most once a day, before replacing it.
            runCatching {
                val stale = !backup.exists() || System.currentTimeMillis() - backup.lastModified() > BACKUP_EVERY_MS
                if (stale && file.exists() && parse(file)?.isNotEmpty() == true) file.copyTo(backup, overwrite = true)
            }
            val arr = JSONArray()
            notes.forEach { arr.put(it.toJson()) }
            val tmp = File(file.parentFile, "notes.json.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
        QuickWidget.refresh(appContext, notes) // keep the home-screen widget's "today" line current
    }

    /** Read-modify-write used by the reminder receiver, which runs outside the app's view model. */
    fun update(block: (List<Note>) -> List<Note>): List<Note> = synchronized(LOCK) {
        val next = block(load())
        save(next)
        next
    }

    companion object {
        private val LOCK = Any()
        private const val BACKUP_EVERY_MS = 24 * 60 * 60 * 1000L
    }
}
