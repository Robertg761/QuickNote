package com.quicknote.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Pictures attached to notes. Each is a JPEG copied into the app's own storage, so it stays with the note. */
object Photos {
    private const val MAX_SIDE = 1600

    private fun dir(ctx: Context) = File(ctx.filesDir, "photos").apply { mkdirs() }
    fun file(ctx: Context, name: String) = File(dir(ctx), File(name).name)

    private fun sampleFor(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= target) s *= 2
        return s
    }

    /** Copies the picked picture in (scaled down to a sensible size). Returns its file name, or null if it can't be read. */
    fun import(ctx: Context, uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, MAX_SIDE) }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val name = UUID.randomUUID().toString() + ".jpg"
        file(ctx, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        name
    }.getOrNull()

    fun load(ctx: Context, name: String, targetPx: Int): Bitmap? = runCatching {
        val f = file(ctx, name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, targetPx) })
    }.getOrNull()

    fun delete(ctx: Context, names: List<String>) = names.forEach { runCatching { file(ctx, it).delete() } }
}

/** A picture from a note, loaded off the main thread and cropped to fill its box. */
@Composable
fun NotePhoto(name: String, modifier: Modifier = Modifier, targetPx: Int = 512, crop: Boolean = true, onClick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, name, targetPx) {
        value = withContext(Dispatchers.IO) { Photos.load(ctx, name, targetPx) }
    }
    val click = if (onClick != null) Modifier.clickable(role = Role.Image, onClickLabel = "View photo", onClick = onClick) else Modifier
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).then(click)) {
        bmp?.let {
            Image(it.asImageBitmap(), "Photo", contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}
