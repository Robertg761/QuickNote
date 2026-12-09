package com.quicknote.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.quicknote.app.update.AppUpdater

class MainActivity : ComponentActivity() {
    private val vm: NotesViewModel by viewModels()

    /** Text shared into the app from another app, or a request to start voice right away. */
    val incomingText = mutableStateOf<String?>(null)
    val startVoiceRequest = mutableStateOf(0)
    /** The note a tapped reminder was about; the home screen scrolls to it and opens it. */
    val openNoteRequest = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent, firstLaunch = savedInstanceState == null)
        setContent { QuickNoteTheme { QuickNoteApp(vm, this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, firstLaunch = false)
    }

    override fun onStart() {
        super.onStart()
        AppUpdater.get(this).foreground() // at most one GitHub check a day, or resume a download
    }

    override fun onResume() {
        super.onResume()
        vm.reloadAsync() // a reminder's Done / Snooze may have changed notes while we were away
        vm.processPending()
    }

    private fun handleIntent(intent: Intent?, firstLaunch: Boolean) {
        when {
            intent?.getStringExtra(Reminders.EXTRA_OPEN_NOTE) != null -> {
                openNoteRequest.value = intent.getStringExtra(Reminders.EXTRA_OPEN_NOTE)
                intent.removeExtra(Reminders.EXTRA_OPEN_NOTE) // don't reopen it after a rotation
            }
            intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true -> {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                incomingText.value = listOfNotNull(subject, text).joinToString("\n").ifBlank { null }
            }
            intent?.action == ACTION_VOICE -> startVoiceRequest.value++
            firstLaunch && vm.prefs.autoStartVoice && hasMic() -> startVoiceRequest.value++
        }
    }

    fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object { const val ACTION_VOICE = "com.quicknote.app.VOICE" }
}
