package com.quicknote.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Wrapper over Android's built-in speech recognizer (free, uses Google's on-device/online engine).
 *
 * Android's recognizer ends a session at the first pause and most engines ignore the silence-length
 * extras, so a note used to be cut off after a few words. This runs a *continuous* session instead:
 * each time the engine stops at a pause, its words are handed over with [onSegment] and listening
 * restarts right away. The session only ends when you call [stop] (the stop button), after a long
 * stretch of silence, or on a real error; then [onSessionEnd] fires once.
 */
class SpeechInput(
    private val context: Context,
    /** Words of the phrase still being recognized (replaces the previous partial). */
    private val onPartial: (String) -> Unit,
    /** A finished phrase; append it to what was said before. */
    private val onSegment: (String) -> Unit,
    /** Called once when the whole session is over (stop tapped, long silence or error). */
    private val onSessionEnd: () -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    /** Input loudness normalized to 0..1, called many times per second while listening. */
    private val onLevel: (Float) -> Unit = {},
) {
    private var recognizer: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())
    /** True from start() until the session ends; false once stop() asked for the last words. */
    private var keepListening = false
    private var active = false
    private var silentRestarts = 0
    private var heardAnything = false
    /** Set after a network failure: ask the engine for its on-device model and carry on. */
    private var offline = false
    private val finishFallback = Runnable { finish() }

    fun isAvailable() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start() {
        cancel()
        keepListening = true
        active = true
        silentRestarts = 0
        heardAnything = false
        offline = false
        onListeningChanged(true)
        listen()
    }

    /** Ends the session after collecting the words of the phrase in progress. */
    fun stop() {
        if (!active) return
        keepListening = false
        val r = recognizer
        if (r == null) { finish(); return }
        r.stopListening() // the engine answers with onResults or onError, which call finish()
        main.postDelayed(finishFallback, 1500)
    }

    /** Ends the session immediately, dropping the phrase in progress and without [onSessionEnd]. */
    fun cancel() {
        main.removeCallbacks(finishFallback)
        keepListening = false
        recognizer?.destroy()
        recognizer = null
        if (active) { active = false; onLevel(0f); onListeningChanged(false) }
    }

    private fun finish() {
        main.removeCallbacks(finishFallback)
        if (!active) return
        active = false
        keepListening = false
        recognizer?.destroy()
        recognizer = null
        onLevel(0f)
        onListeningChanged(false)
        onSessionEnd()
    }

    private fun listen() {
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() { silentRestarts = 0 }
            // rmsdB is roughly -2 (silence) .. 10 (loud speech) on most engines.
            override fun onRmsChanged(rmsdB: Float) = onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = onLevel(0f)
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onResults(results: Bundle?) {
                if (recognizer !== r) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) { heardAnything = true; silentRestarts = 0; onSegment(text) }
                if (keepListening) main.post { if (keepListening && recognizer === r) listen() } else finish()
            }
            override fun onError(error: Int) {
                if (recognizer !== r) return
                onLevel(0f)
                val silence = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (!keepListening) { finish(); return }
                // A pause just means "keep going". Give up only after a long quiet stretch.
                if (silence && ++silentRestarts <= MAX_SILENT_RESTARTS) {
                    main.post { if (keepListening && recognizer === r) listen() }
                    return
                }
                if (silence && heardAnything) { finish(); return }
                // No signal: try once more with the phone's own (offline) recognizer.
                val network = error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                if (network && !offline) {
                    offline = true
                    main.post { if (keepListening && recognizer === r) listen() }
                    return
                }
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap the mic to try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice needs a connection on this phone. Type the note, or download offline speech in Android settings."
                    else -> "Speech recognition error ($error)."
                }
                onError(msg)
                finish()
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // Honored by some engines; the restart loop above covers the rest.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L)
        }
        r.startListening(intent)
    }

    private companion object {
        /** About 30–60 seconds of silence (each engine timeout is ~5–10s) before the session ends. */
        const val MAX_SILENT_RESTARTS = 6
    }
}
