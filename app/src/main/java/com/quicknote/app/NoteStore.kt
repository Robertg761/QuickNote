package com.quicknote.app

import android.content.Context
import org.json.JSONArray
import java.io.File

/** Notes are kept in a single JSON file in app-private storage. */
class NoteStore(context: Context) {
    private val file = File(context.filesDir, "notes.json")

    fun load(): List<Note> = synchronized(LOCK) {
        if (!file.exists()) emptyList()
        else runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun save(notes: List<Note>) {
        synchronized(LOCK) {
            val arr = JSONArray()
            notes.forEach { arr.put(it.toJson()) }
            val tmp = File(file.parentFile, "notes.json.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
    }

    /** Read-modify-write used by the reminder receiver, which runs outside the app's view model. */
    fun update(block: (List<Note>) -> List<Note>): List<Note> = synchronized(LOCK) {
        val next = block(load())
        save(next)
        next
    }

    companion object { private val LOCK = Any() }
}
