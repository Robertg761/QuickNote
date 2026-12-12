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

    /** Text or image shared into the app from another app, or a request to start voice right away. */
    val incomingText = mutableStateOf<String?>(null)
    val incomingImage = mutableStateOf<android.net.Uri?>(null)
    val startVoiceRequest = mutableStateOf(0)
    /** The note a tapped reminder was about; the home screen scrolls to it and opens it. */
    val openNoteRequest = mutableStateOf<String?>(null)
    /** The note whose full page is open, or null. */
    val pageRequest get() = vm.pageRequest

    /** The app's own text size multiplies the phone's, for every window the activity opens. */
    override fun attachBaseContext(newBase: android.content.Context) {
        val scale = runCatching { Prefs(newBase).textScale }.getOrDefault(1f)
        if (scale == 1f) { super.attachBaseContext(newBase); return }
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.fontScale *= scale
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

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
        val action = intent?.action
        val openNote = intent?.getStringExtra(Reminders.EXTRA_OPEN_NOTE)
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val body = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val text = listOfNotNull(subject, body).joinToString("\n").trim()
        if (intent?.getBooleanExtra(Reminders.EXTRA_WRAP_UP, false) == true) {
            intent.removeExtra(Reminders.EXTRA_WRAP_UP)
            pageRequest.value = null
            vm.wrapUpRequest.value = true
            return
        }
        when {
            openNote != null -> {
                pageRequest.value = null // the list underneath is what scrolls to the note
                openNoteRequest.value = openNote
                intent?.removeExtra(Reminders.EXTRA_OPEN_NOTE) // don't reopen it after a rotation
            }
            action == Intent.ACTION_SEND && intent?.type?.startsWith("image/") == true -> {
                val uri = if (android.os.Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) incomingImage.value = uri
                if (text.isNotBlank()) incomingText.value = text
                intent.removeExtra(Intent.EXTRA_STREAM)
            }
            action == Intent.ACTION_SEND && intent?.type?.startsWith("text/") == true ->
                incomingText.value = text.ifBlank { null }
            // "Hey Google, take a note …": the words arrive ready-made, so save them straight away.
            action == ACTION_CREATE_NOTE -> if (text.isNotEmpty()) {
                vm.addNote(text, DateSpotter.spot(text))
                intent?.removeExtra(Intent.EXTRA_TEXT); intent?.removeExtra(Intent.EXTRA_SUBJECT)
            }
            action == ACTION_VOICE -> startVoiceRequest.value++
            firstLaunch && vm.prefs.autoStartVoice && hasMic() -> startVoiceRequest.value++
        }
    }

    fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val ACTION_VOICE = "com.quicknote.app.VOICE"
        const val ACTION_CREATE_NOTE = "com.google.android.gms.actions.CREATE_NOTE"
    }
}
