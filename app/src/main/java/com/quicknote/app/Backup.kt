package com.quicknote.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Full local backup and restore as a single .zip file: notes, attached photos, folders,
 * keyword rules, folder styles and filing lessons. Never includes the Anthropic API key.
 */
object Backup {
    data class Summary(val notes: Int, val photos: Int)

    fun exportToUri(ctx: Context, uri: Uri, notes: List<Note>, prefs: Prefs): Summary {
        val out = ctx.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Could not open backup destination.")
        return out.use { exportToStream(ctx, it, notes, prefs) }
    }

    fun exportToStream(ctx: Context, output: OutputStream, notes: List<Note>, prefs: Prefs): Summary {
        var photoCount = 0
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            val notesJson = JSONArray().apply { notes.forEach { put(it.toJson()) } }.toString()
            zip.putNextEntry(ZipEntry("notes.json"))
            zip.write(notesJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val prefsJson = JSONObject().apply {
                put("version", 1)
                put("folders", JSONArray(prefs.folders))
                put("folder_rules", JSONArray().apply {
                    prefs.folderRules.forEach { put(JSONObject().put("keyword", it.keyword).put("folder", it.folder)) }
                })
                put("folder_styles", JSONObject().apply {
                    prefs.folderStyles.forEach { (k, s) ->
                        put(k, JSONObject().put("color", s.color ?: JSONObject.NULL).put("emoji", s.emoji ?: JSONObject.NULL))
                    }
                })
                put("filing_lessons", JSONArray(prefs.filingLessons))
            }.toString()
            zip.putNextEntry(ZipEntry("prefs.json"))
            zip.write(prefsJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val photoNames = notes.flatMap { it.photos }.map { File(it).name }.distinct()
            for (name in photoNames) {
                val f = Photos.file(ctx, name)
                if (!f.exists() || !f.isFile) continue
                zip.putNextEntry(ZipEntry("photos/$name"))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                photoCount++
            }
        }
        return Summary(notes = notes.size, photos = photoCount)
    }

    fun importFromUri(ctx: Context, uri: Uri, store: NoteStore, prefs: Prefs): Summary {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open backup file.")
        return input.use { importFromStream(ctx, it, store, prefs) }
    }

    fun importFromStream(ctx: Context, input: InputStream, store: NoteStore, prefs: Prefs): Summary {
        var parsedNotes: List<Note>? = null
        var prefsJson: JSONObject? = null
        val stagedPhotos = linkedMapOf<String, ByteArray>()

        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val bytes = zip.readBytes()
                    when {
                        entry.name == "notes.json" -> {
                            val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                            parsedNotes = (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)) }
                        }
                        entry.name == "prefs.json" -> {
                            prefsJson = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
                        }
                        entry.name.startsWith("photos/") -> {
                            val safe = File(entry.name).name
                            if (safe.isNotBlank() && !safe.startsWith(".")) stagedPhotos[safe] = bytes
                        }
                    }
                }
                zip.closeEntry()
            }
        }

        val notes = parsedNotes ?: throw IllegalArgumentException("This file isn't a QuickNote backup.")
        stagedPhotos.forEach { (name, bytes) ->
            Photos.file(ctx, name).writeBytes(bytes)
        }
        store.save(notes)

        prefsJson?.let { o ->
            o.optJSONArray("folders")?.let { a ->
                prefs.folders = (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
            }
            o.optJSONArray("folder_rules")?.let { a ->
                prefs.folderRules = (0 until a.length()).mapNotNull { i ->
                    val r = a.optJSONObject(i) ?: return@mapNotNull null
                    val k = r.optString("keyword").trim()
                    val f = r.optString("folder").trim()
                    if (k.isNotEmpty() && f.isNotEmpty()) FolderRule(k, f) else null
                }
            }
            o.optJSONObject("folder_styles")?.let { stylesObj ->
                val map = linkedMapOf<String, FolderStyle>()
                stylesObj.keys().forEach { k ->
                    val v = stylesObj.optJSONObject(k) ?: return@forEach
                    map[k] = FolderStyle(
                        color = if (v.isNull("color") || !v.has("color")) null else v.optInt("color"),
                        emoji = if (v.isNull("emoji")) null else v.optString("emoji").ifBlank { null },
                    )
                }
                prefs.folderStyles = map
            }
            o.optJSONArray("filing_lessons")?.let { a ->
                prefs.filingLessons = (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
            }
        }

        return Summary(notes = notes.size, photos = stagedPhotos.size)
    }
}
