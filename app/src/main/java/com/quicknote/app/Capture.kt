package com.quicknote.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** What the little status line under the text shows. */
private sealed interface CaptureStatus {
    data object Idle : CaptureStatus
    data object Typing : CaptureStatus
    data object Listening : CaptureStatus
    data object Saved : CaptureStatus
    data class Problem(val message: String) : CaptureStatus
}

private const val WAVE_BARS = 32

/**
 * The hero capture surface at the top of the main screen: a borderless text area plus a large mic.
 * Talk or type; Save (or auto-save after voice) hands the text to [NotesViewModel.addNote].
 *
 * The card applies its own outer padding (16dp horizontal, 8dp vertical) so the shell can place it directly.
 */
@Composable
fun CaptureCard(vm: NotesViewModel, activity: MainActivity, modifier: Modifier = Modifier) {
    val ctx = activity
    val haptics = LocalHapticFeedback.current
    var text by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // Voice level: rolling history for the waveform plus the latest value for the mic rings.
    val levels = remember { mutableStateListOf<Float>() }
    var level by remember { mutableFloatStateOf(0f) }

    // Transient inline notices (save confirmation, speech errors) replace Toasts.
    var savedTick by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var problemTick by remember { mutableIntStateOf(0) }
    fun showProblem(msg: String) { problem = msg; problemTick++ }

    // Ghost of the just-saved text that lifts and fades away.
    var ghost by remember { mutableStateOf<String?>(null) }
    val ghostAnim = remember { Animatable(0f) }

    lateinit var speech: SpeechInput

    fun submit() {
        if (text.isBlank()) return
        if (listening) speech.stop()
        vm.addNote(text)
        ghost = text
        text = ""
        prefix = ""
        problem = null
        savedTick++
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (focused) runCatching { focus.requestFocus() }
    }

    speech = remember {
        SpeechInput(
            ctx,
            onPartial = { p -> text = (prefix + " " + p).trim() },
            onFinal = { f ->
                if (f.isNotBlank()) text = (prefix + " " + f).trim()
                if (vm.prefs.autoSaveVoice && f.isNotBlank()) submit()
            },
            onListeningChanged = { on ->
                listening = on
                if (on) { levels.clear(); problem = null }
            },
            onError = { showProblem(it) },
            onLevel = { l ->
                level = l
                levels.add(l)
                while (levels.size > WAVE_BARS) levels.removeAt(0)
            },
        )
    }
    DisposableEffect(Unit) { onDispose { speech.stop() } }

    fun startVoice() { prefix = text; speech.start() }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else showProblem("Microphone permission is needed for voice notes")
    }
    fun onMic() {
        when {
            listening -> speech.stop()
            !speech.isAvailable() -> showProblem("No speech recognizer on this device")
            activity.hasMic() -> startVoice()
            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val shared by activity.incomingText
    LaunchedEffect(shared) { shared?.let { text = (text + "\n" + it).trim(); activity.incomingText.value = null } }
    val voiceReq by activity.startVoiceRequest
    LaunchedEffect(voiceReq) { if (voiceReq > 0) onMic() else runCatching { focus.requestFocus() } }

    LaunchedEffect(ghost) {
        if (ghost != null) {
            ghostAnim.snapTo(0f)
            ghostAnim.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
            ghost = null
        }
    }
    var showSaved by remember { mutableStateOf(false) }
    LaunchedEffect(savedTick) { if (savedTick > 0) { showSaved = true; delay(2200); showSaved = false } }
    LaunchedEffect(problemTick) { if (problemTick > 0) { delay(3500); problem = null } }

    val status: CaptureStatus = when {
        listening -> CaptureStatus.Listening
        problem != null -> CaptureStatus.Problem(problem!!)
        showSaved && text.isEmpty() -> CaptureStatus.Saved
        text.isNotBlank() -> CaptureStatus.Typing
        else -> CaptureStatus.Idle
    }

    val scheme = MaterialTheme.colorScheme
    val active = focused || listening || text.isNotEmpty()
    val container by animateColorAsState(
        if (active) scheme.surfaceContainerHigh else scheme.surfaceContainer, tween(220), label = "container")

    val textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp, color = scheme.onSurface)
    // While a phrase is still being recognized, its not-yet-final words are shown dimmed.
    val committedLen = if (listening) prefix.trim().length.coerceAtMost(text.length) else text.length
    val partialColor = scheme.onSurfaceVariant.copy(alpha = 0.75f)
    val transform = remember(committedLen, partialColor) { PartialTranscriptTransformation(committedLen, partialColor) }

    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = container,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 10.dp).animateContentSize(tween(220))) {
            Box(Modifier.padding(end = 8.dp)) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it; if (problem != null) problem = null },
                    textStyle = textStyle,
                    cursorBrush = SolidColor(scheme.primary),
                    visualTransformation = transform,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp, max = 220.dp)
                        .focusRequester(focus)
                        .onFocusChanged { focused = it.isFocused },
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty() && ghost == null) {
                                Text(
                                    if (listening) "Listening…" else "What's on your mind?",
                                    style = textStyle.copy(color = scheme.onSurfaceVariant.copy(alpha = 0.7f)),
                                )
                            }
                            inner()
                        }
                    },
                )
                ghost?.let { g ->
                    val p = ghostAnim.value
                    val lift = with(LocalDensity.current) { 20.dp.toPx() }
                    Text(
                        g, style = textStyle, maxLines = 4,
                        modifier = Modifier.graphicsLayer {
                            alpha = 1f - p
                            translationY = -lift * p
                            val s = 1f - 0.06f * p
                            scaleX = s; scaleY = s
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                MicButton(listening = listening, level = level, onClick = { onMic() })
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.CenterStart) {
                    StatusLine(status, levels)
                }
                AnimatedVisibility(
                    visible = text.isNotEmpty() && !listening,
                    enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
                ) {
                    IconButton(onClick = { text = ""; prefix = "" }) {
                        Icon(Icons.Default.Close, "Clear", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
                AnimatedVisibility(
                    visible = text.isNotBlank(),
                    enter = fadeIn(tween(180)) + scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.6f),
                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.6f),
                ) {
                    Button(
                        onClick = { submit() },
                        shape = CircleShape,
                        contentPadding = PaddingValues(start = 16.dp, end = 18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                        modifier = Modifier.height(44.dp),
                    ) {
                        Icon(painterResource(R.drawable.capture_arrow_up), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Large round mic. While listening it turns into a stop button wrapped in rings that breathe with your voice. */
@Composable
private fun MicButton(listening: Boolean, level: Float, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.92f else 1f, tween(120), label = "press")
    val voice by animateFloatAsState(if (listening) level else 0f, tween(110, easing = LinearEasing), label = "voice")
    val ringsAlpha by animateFloatAsState(if (listening) 1f else 0f, tween(250), label = "rings")

    val pulse = rememberInfiniteTransition(label = "pulse")
    val phase by pulse.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "phase")

    val bg by animateColorAsState(if (listening) scheme.primary else scheme.primaryContainer, tween(200), label = "micBg")
    val fg by animateColorAsState(if (listening) scheme.onPrimary else scheme.onPrimaryContainer, tween(200), label = "micFg")
    val ring = scheme.primary

    Box(
        Modifier
            .size(76.dp)
            .drawBehind {
                if (ringsAlpha <= 0.01f) return@drawBehind
                val base = 26.dp.toPx()
                val maxExtra = size.minDimension / 2f - base
                // Soft halo that follows loudness.
                drawCircle(ring.copy(alpha = 0.16f * ringsAlpha), radius = base + maxExtra * (0.25f + 0.75f * voice))
                // Two expanding rings, staggered, that fade as they grow.
                for (i in 0..1) {
                    val t = (phase + i * 0.5f) % 1f
                    drawCircle(
                        ring.copy(alpha = (1f - t) * 0.35f * ringsAlpha),
                        radius = base + maxExtra * t,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .scale(pressScale * (1f + 0.06f * voice))
                .clip(CircleShape)
                .background(bg)
                .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), role = Role.Button) { onClick() }
                .semantics { contentDescription = if (listening) "Stop listening" else "Start voice note" },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(listening, animationSpec = tween(180), label = "micIcon") { on ->
                val icon: Painter = painterResource(if (on) R.drawable.ic_stop else R.drawable.ic_mic)
                Icon(icon, null, tint = fg, modifier = Modifier.size(if (on) 20.dp else 26.dp))
            }
        }
    }
}

@Composable
private fun StatusLine(status: CaptureStatus, levels: List<Float>) {
    val scheme = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.labelLarge
    AnimatedContent(
        targetState = status,
        contentKey = { it::class },
        transitionSpec = {
            (fadeIn(tween(200, delayMillis = 60)) + slideInVertically(tween(200)) { it / 3 }) togetherWith
                (fadeOut(tween(120)) + slideOutVertically(tween(150)) { -it / 3 })
        },
        label = "status",
    ) { s ->
        when (s) {
            CaptureStatus.Idle -> Column {
                Text("Tap to talk", style = small, color = scheme.onSurface)
                Text("or just start typing", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            CaptureStatus.Typing -> Text(
                "Claude will tidy and sort it", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            CaptureStatus.Listening -> Row(verticalAlignment = Alignment.CenterVertically) {
                RecordingDot()
                Spacer(Modifier.width(8.dp))
                Text("Listening", style = small, color = scheme.onSurface)
                Spacer(Modifier.width(12.dp))
                Waveform(levels, Modifier.weight(1f).height(28.dp).padding(end = 8.dp))
            }
            CaptureStatus.Saved -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(14.dp)) }
                Spacer(Modifier.width(8.dp))
                Text("Saved", style = small, color = scheme.onSurface)
                Spacer(Modifier.width(6.dp))
                Icon(painterResource(R.drawable.capture_sparkle), null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("organizing…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            is CaptureStatus.Problem -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = scheme.error, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.message, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@Composable
private fun RecordingDot() {
    val t = rememberInfiniteTransition(label = "dot")
    val a by t.animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dotAlpha")
    Box(Modifier.size(8.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(HighColor))
}

/** Scrolling bar waveform of recent voice levels; newest on the right. */
@Composable
private fun Waveform(levels: List<Float>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val faint = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val gap = 3.dp.toPx()
        val barW = ((size.width - gap * (WAVE_BARS - 1)) / WAVE_BARS).coerceAtLeast(1f)
        val minH = 3.dp.toPx()
        val cy = size.height / 2f
        val offset = WAVE_BARS - levels.size
        for (i in 0 until WAVE_BARS) {
            val v = if (i >= offset) levels[i - offset] else 0f
            val h = (minH + (size.height - minH) * v).coerceAtMost(size.height)
            val x = i * (barW + gap) + barW / 2f
            val c = if (i >= offset) color.copy(alpha = 0.45f + 0.55f * (i.toFloat() / WAVE_BARS)) else faint
            drawLine(c, Offset(x, cy - h / 2f), Offset(x, cy + h / 2f), strokeWidth = barW, cap = StrokeCap.Round)
        }
    }
}

/** Dims the trailing, still-being-recognized part of the transcript. Offsets are unchanged. */
private class PartialTranscriptTransformation(private val committed: Int, private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (committed >= text.length) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(color = color), committed.coerceAtLeast(0), text.length)
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) =
        other is PartialTranscriptTransformation && other.committed == committed && other.color == color
    override fun hashCode() = 31 * committed + color.hashCode()
}
