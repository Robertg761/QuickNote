package com.quicknote.app

import android.content.Context
import org.json.JSONArray
import java.io.File

/** Notes are kept in a single JSON file in app-private storage. */
class NoteStore(context: Context) {
    private val file = File(context.filesDir, "notes.json")

    @Synchronized
    fun load(): List<Note> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(notes: List<Note>) {
        val arr = JSONArray()
        notes.forEach { arr.put(it.toJson()) }
        val tmp = File(file.parentFile, "notes.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}
