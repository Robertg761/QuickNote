package com.quicknote.app.update

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Release notes, download progress and the Install button for a new QuickNote version. */
@Composable
fun UpdateSheet(updater: AppUpdater, onDismiss: () -> Unit) {
    val state by updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var launching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val info = state.available ?: return
    UpdateSheetContent(
        info, state, launching, error,
        onDownload = updater::download, onCancel = updater::cancel,
        onInstall = {
            launching = true; error = ""
            scope.launch {
                try { context.startActivity(updater.installIntent()) }
                catch (e: Exception) { error = e.message ?: "Android couldn't open the installer." }
                finally { launching = false }
            }
        },
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateSheetContent(
    info: ReleaseInfo, state: UpdateState, launching: Boolean, error: String,
    onDownload: () -> Unit, onCancel: () -> Unit, onInstall: () -> Unit, onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // Opens fully expanded with the buttons pinned below the notes, so long notes never hide them.
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = scheme.surfaceContainerLow,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("QuickNote ${info.version} is here", style = MaterialTheme.typography.headlineSmall)
                Text("%.1f MB".format(info.size / 1_000_000.0), style = MaterialTheme.typography.titleSmall, color = scheme.primary)
                if (info.notes.isNotBlank()) ReleaseNotesText(info.notes)
                Text(
                    "The update comes from QuickNote's GitHub releases and is checked against this app's signing key. Your notes and settings stay. Android will ask you to confirm.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
            }
            HorizontalDivider(color = scheme.outlineVariant)
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val big = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                when (state.phase) {
                    "downloading", "verifying" -> {
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                        Text(if (state.phase == "verifying") "Checking the download…" else "Downloading… ${(state.progress * 100).toInt()}%")
                        TextButton(onCancel) { Text("Cancel download") }
                    }
                    "ready" -> {
                        Text(
                            "Ready to install. If Android asks, allow installs from QuickNote, come back, then tap Install again.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = onInstall, enabled = !launching, shape = CircleShape, modifier = big) {
                            Text(if (launching) "Opening installer…" else "Install update")
                        }
                    }
                    else -> Button(onClick = onDownload, shape = CircleShape, modifier = big) {
                        Text(if (state.phase == "error") "Retry download" else "Download update")
                    }
                }
                if (state.message.isNotBlank()) Text(state.message, color = scheme.error)
                if (error.isNotBlank()) Text(error, color = scheme.error)
                TextButton(onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Later") }
            }
        }
    }
}

/** Release notes with their headings, bullets and bold text formatted. */
@Composable
private fun ReleaseNotesText(notes: String) {
    val blocks = remember(notes) { ReleaseNotes.parse(notes) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            val text = buildAnnotatedString {
                ReleaseNotes.inline(block.text).forEach { run ->
                    if (run.bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(run.text) } else append(run.text)
                }
            }
            when (block.kind) {
                ReleaseNotes.Kind.HEADING -> Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                ReleaseNotes.Kind.PARAGRAPH -> Text(text, style = MaterialTheme.typography.bodyMedium)
                ReleaseNotes.Kind.BULLET -> Row(Modifier.padding(start = (block.level * 16).dp)) {
                    Text(if (block.level == 0) "•" else "◦", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(18.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
