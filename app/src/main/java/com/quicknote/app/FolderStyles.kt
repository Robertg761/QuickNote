package com.quicknote.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How a folder looks: a colour from [FolderPalette] (null = picked from its name) and an optional emoji. */
data class FolderStyle(val color: Int? = null, val emoji: String? = null)

/** Mid-tone hues that read on both the light and dark backgrounds. */
val FolderPalette = listOf(
    Color(0xFF5B57D6), Color(0xFF2F8FCB), Color(0xFF1E9E78), Color(0xFF7A9E2E),
    Color(0xFFD9822B), Color(0xFFD9534F), Color(0xFFC7498F), Color(0xFF8A6FD1),
)

/** Every folder's style, provided once at the top of the app so cards, sheets and the idea web agree. */
val LocalFolderStyles = compositionLocalOf<Map<String, FolderStyle>> { emptyMap() }

fun folderStyleOf(folder: String, styles: Map<String, FolderStyle>): FolderStyle = styles[folder.lowercase()] ?: FolderStyle()

/** The folder's chosen colour, or a steady one derived from its name. */
fun folderColorOf(folder: String, styles: Map<String, FolderStyle>): Color {
    val chosen = styles[folder.lowercase()]?.color
    val index = if (chosen != null && chosen in FolderPalette.indices) chosen
    else (folder.lowercase().hashCode() and 0x7fffffff) % FolderPalette.size
    return FolderPalette[index]
}

/** A folder's mark: its emoji when it has one, otherwise a dot in its colour. */
@Composable
fun FolderMark(folder: String, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    val styles = LocalFolderStyles.current
    val emoji = folderStyleOf(folder, styles).emoji
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (emoji != null) {
            Text(emoji, fontSize = (size.value * 0.82f).sp, lineHeight = size.value.sp, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        } else {
            Box(Modifier.size(size * 0.6f).clip(CircleShape).background(folderColorOf(folder, styles)))
        }
    }
}
