package com.quicknote.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
fun CaptureCard(vm: NotesViewModel, activity: MainActivity) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    fun submit() {
        if (text.isNotBlank()) {
            vm.addNote(text); text = ""
            Toast.makeText(ctx, "Saved — organizing…", Toast.LENGTH_SHORT).show()
        }
    }

    val speech = remember {
        SpeechInput(
            ctx,
            onPartial = { p -> text = (prefix + " " + p).trim() },
            onFinal = { f ->
                if (f.isNotBlank()) text = (prefix + " " + f).trim()
                if (vm.prefs.autoSaveVoice && f.isNotBlank()) submit()
            },
            onListeningChanged = { listening = it },
            onError = { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() },
        )
    }
    DisposableEffect(Unit) { onDispose { speech.stop() } }

    fun startVoice() { prefix = text; speech.start() }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else Toast.makeText(ctx, "Microphone permission is needed for voice notes", Toast.LENGTH_LONG).show()
    }
    fun onMic() {
        when {
            listening -> speech.stop()
            !speech.isAvailable() -> Toast.makeText(ctx, "No speech recognizer on this device", Toast.LENGTH_LONG).show()
            activity.hasMic() -> startVoice()
            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val shared by activity.incomingText
    LaunchedEffect(shared) { shared?.let { text = (text + "\n" + it).trim(); activity.incomingText.value = null } }
    val voiceReq by activity.startVoiceRequest
    LaunchedEffect(voiceReq) { if (voiceReq > 0) onMic() else runCatching { focus.requestFocus() } }

    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text(if (listening) "Listening…" else "What's on your mind?") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 220.dp).focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val micColor by androidx.compose.animation.animateColorAsState(
                    if (listening) HighColor else MaterialTheme.colorScheme.primary, label = "mic")
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(micColor).clickable { onMic() },
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(if (listening) R.drawable.ic_stop else R.drawable.ic_mic), "Voice", tint = Color.White, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.width(12.dp))
                Text(
                    if (listening) "Listening — tap to stop" else "Tap to talk",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (text.isNotEmpty()) TextButton(onClick = { text = "" }) { Text("Clear") }
                Button(onClick = { submit() }, enabled = text.isNotBlank()) {
                    Icon(Icons.Default.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save")
                }
            }
        }
    }
}

