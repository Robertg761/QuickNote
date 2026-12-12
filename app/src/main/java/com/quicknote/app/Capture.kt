package com.quicknote.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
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
import kotlinx.coroutines.launch

/** A short-lived note that floats just above the composer. */
private sealed interface Notice {
    data object Saved : Notice
    data class Problem(val message: String) : Notice
}

/** What the round button at the end of the composer does right now. */
private enum class MainAction { MIC, STOP, SEND }

private const val WAVE_BARS = 32

/**
 * The floating capture bar docked at the bottom of the home screen: a pill with a text field and a
 * round action button that morphs between mic, stop and send. It grows as you type, shows a live
 * waveform while listening, and confirms saves with a small notice that floats above it.
 */
@Composable
fun Composer(vm: NotesViewModel, activity: MainActivity, modifier: Modifier = Modifier) {
    val ctx = activity
    val view = LocalView.current
    var text by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var prefix by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val attachedPhotos = remember { mutableStateListOf<String>() }

    // Voice level: rolling history for the waveform plus the latest value for the button halo.
    val levels = remember { mutableStateListOf<Float>() }
    var level by remember { mutableFloatStateOf(0f) }

    var notice by remember { mutableStateOf<Notice?>(null) }
    var noticeTick by remember { mutableIntStateOf(0) }
    fun show(n: Notice) { notice = n; noticeTick++ }

    // Ghost of the just-saved text that lifts and fades away.
    var ghost by remember { mutableStateOf<String?>(null) }
    val ghostAnim = remember { Animatable(0f) }

    // What the phone understood about "when", shown while typing so nothing is a surprise later.
    var ignoreDate by remember { mutableStateOf(false) }
    LaunchedEffect(text.isEmpty()) { if (text.isEmpty()) ignoreDate = false }
    val spotted = remember(text, ignoreDate) { if (ignoreDate) null else DateSpotter.spot(text) }
    val twentyFour = android.text.format.DateFormat.is24HourFormat(ctx)

    lateinit var speech: SpeechInput

    fun submit() {
        if (text.isBlank() && attachedPhotos.isEmpty()) return
        if (listening) speech.cancel()
        val photos = attachedPhotos.toList()
        vm.addNote(text, spotted, noDate = ignoreDate, photos = photos)
        ghost = text.ifBlank { if (photos.size == 1) "Photo note" else "${photos.size} photos" }
        text = ""
        prefix = ""
        attachedPhotos.clear()
        show(Notice.Saved)
        view.buzz(Buzz.SAVE)
        if (focused) runCatching { focus.requestFocus() }
    }

    fun attachUri(uri: android.net.Uri) {
        scope.launch {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Photos.import(ctx, uri) }
            if (saved != null) attachedPhotos.add(saved)
            else show(Notice.Problem("Couldn't read that picture"))
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) attachUri(uri)
    }

    speech = remember {
        SpeechInput(
            ctx,
            onPartial = { p -> text = (prefix + " " + p).trim() },
            // Each finished phrase is committed and listening carries on until you tap stop.
            onSegment = { f -> prefix = (prefix + " " + f).trim(); text = prefix },
            onSessionEnd = {
                if (vm.prefs.autoSaveVoice && (text.isNotBlank() || attachedPhotos.isNotEmpty())) submit()
            },
            onListeningChanged = { on ->
                listening = on
                if (on) { levels.clear(); if (notice is Notice.Problem) notice = null }
            },
            onError = { show(Notice.Problem(it)) },
            onLevel = { l ->
                level = l
                levels.add(l)
                while (levels.size > WAVE_BARS) levels.removeAt(0)
            },
            handsFree = { vm.prefs.handsFreeVoice },
        )
    }
    DisposableEffect(Unit) { onDispose { speech.cancel() } }

    fun startVoice() { prefix = text; speech.start() }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else show(Notice.Problem("Microphone permission is needed for voice notes"))
    }
    fun onMic() {
        when {
            listening -> speech.stop()
            !speech.isAvailable() -> show(Notice.Problem("No speech recognizer on this device"))
            activity.hasMic() -> startVoice()
            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val shared by activity.incomingText
    LaunchedEffect(shared) { shared?.let { text = (text + "\n" + it).trim(); activity.incomingText.value = null } }
    val sharedImg by activity.incomingImage
    LaunchedEffect(sharedImg) { sharedImg?.let { attachUri(it); activity.incomingImage.value = null } }
    val voiceReq by activity.startVoiceRequest
    LaunchedEffect(voiceReq) { if (voiceReq > 0) onMic() else runCatching { focus.requestFocus() } }

    LaunchedEffect(ghost) {
        if (ghost != null) {
            ghostAnim.snapTo(0f)
            ghostAnim.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
            ghost = null
        }
    }
    LaunchedEffect(noticeTick) {
        if (noticeTick > 0) { delay(if (notice is Notice.Problem) 3500L else 2000L); notice = null }
    }

    val scheme = MaterialTheme.colorScheme
    val active = focused || listening || text.isNotEmpty() || attachedPhotos.isNotEmpty()
    val elevation by animateDpAsState(if (active) 14.dp else 6.dp, Motion.soft(), label = "lift")
    val border by animateColorAsState(
        if (listening) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant, tween(220), label = "border")

    val textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp, color = scheme.onSurface)
    // While a phrase is still being recognized, its not-yet-final words are shown dimmed.
    val committedLen = if (listening) prefix.trim().length.coerceAtMost(text.length) else text.length
    val partialColor = scheme.onSurfaceVariant.copy(alpha = 0.75f)
    val dateRanges = spotted?.ranges.orEmpty()
    val dateColor = scheme.primary
    val transform = remember(committedLen, partialColor, dateRanges, dateColor) {
        PartialTranscriptTransformation(committedLen, partialColor, dateRanges, dateColor)
    }
    val action = when {
        listening -> MainAction.STOP
        text.isNotBlank() || attachedPhotos.isNotEmpty() -> MainAction.SEND
        else -> MainAction.MIC
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(
            targetState = notice,
            transitionSpec = {
                (fadeIn(tween(180)) + slideInVertically(Motion.placement) { it } + scaleIn(Motion.pop(), initialScale = 0.85f)) togetherWith
                    (fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 })
            },
            contentAlignment = Alignment.BottomCenter,
            label = "notice",
        ) { n ->
            if (n != null) NoticeChip(n, Modifier.padding(bottom = 8.dp)) else Spacer(Modifier.height(0.dp))
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = scheme.surfaceContainerLowest,
            shadowElevation = elevation,
            border = BorderStroke(1.dp, border),
            modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
        ) {
            Column(Modifier.animateContentSize(Motion.size)) {
                AnimatedVisibility(
                    visible = listening,
                    enter = fadeIn(tween(200)) + expandVertically(Motion.size),
                    exit = fadeOut(tween(150)) + shrinkVertically(Motion.size),
                ) {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        RecordingDot()
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (vm.prefs.handsFreeVoice) "Listening · tap stop" else "Listening",
                            style = MaterialTheme.typography.labelLarge, color = scheme.onSurface,
                        )
                        Spacer(Modifier.width(14.dp))
                        Waveform(levels, Modifier.weight(1f).height(24.dp))
                    }
                }
                AnimatedVisibility(
                    visible = attachedPhotos.isNotEmpty(),
                    enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                    exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        attachedPhotos.forEach { name ->
                            Box(Modifier.size(56.dp)) {
                                NotePhoto(name, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), targetPx = 200)
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp).clip(CircleShape)
                                        .background(scheme.inverseSurface.copy(alpha = 0.8f))
                                        .clickable(role = Role.Button, onClickLabel = "Remove photo") {
                                            attachedPhotos.remove(name)
                                            Photos.delete(ctx, listOf(name))
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Default.Close, "Remove photo", tint = scheme.inverseOnSurface, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }
                Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                    if (!listening) {
                        IconButton(
                            onClick = {
                                photoPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                androidx.compose.material.icons.Icons.Default.Add,
                                "Attach photo",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Box(Modifier.weight(1f).padding(start = 4.dp, top = 10.dp, bottom = 10.dp)) {
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it; if (notice is Notice.Problem) notice = null },
                            textStyle = textStyle,
                            cursorBrush = SolidColor(scheme.primary),
                            visualTransformation = transform,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 24.dp, max = 168.dp)
                                .focusRequester(focus)
                                .onFocusChanged { focused = it.isFocused },
                            decorationBox = { inner ->
                                Box {
                                    if (text.isEmpty() && ghost == null) {
                                        Text(
                                            when {
                                                listening -> "Listening…"
                                                attachedPhotos.isNotEmpty() -> "Add a note about this photo…"
                                                else -> "Capture a thought…"
                                            },
                                            style = textStyle.copy(color = scheme.onSurfaceVariant.copy(alpha = 0.8f)),
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                        ghost?.let { g ->
                            val p = ghostAnim.value
                            Text(
                                g, style = textStyle, maxLines = 2,
                                modifier = Modifier.graphicsLayer {
                                    alpha = 1f - p
                                    translationY = -16.dp.toPx() * p
                                    val sc = 1f - 0.06f * p
                                    scaleX = sc; scaleY = sc
                                    transformOrigin = TransformOrigin(0f, 0f)
                                },
                            )
                        }
                    }
                    // Secondary controls appear only once there is something to act on.
                    AnimatedVisibility(
                        visible = (text.isNotEmpty() || attachedPhotos.isNotEmpty()) && !listening,
                        enter = fadeIn(tween(150)) + scaleIn(Motion.pop(), initialScale = 0.6f),
                        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.6f),
                    ) {
                        Row {
                            IconButton(onClick = {
                                text = ""; prefix = ""
                                if (attachedPhotos.isNotEmpty()) {
                                    Photos.delete(ctx, attachedPhotos.toList())
                                    attachedPhotos.clear()
                                }
                            }) {
                                Icon(Icons.Default.Close, "Clear", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { onMic() }) {
                                Icon(painterResource(R.drawable.ic_mic), "Add by voice", tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    ComposerButton(action, if (listening) level else 0f, onClick = { if (action == MainAction.SEND) submit() else onMic() })
                }
                AnimatedVisibility(
                    visible = spotted != null,
                    enter = fadeIn(tween(160)) + expandVertically(Motion.size),
                    exit = fadeOut(tween(120)) + shrinkVertically(Motion.size),
                ) {
                    // Kept while it animates away, so the label doesn't blank out first.
                    var last by remember { mutableStateOf(spotted) }
                    if (spotted != null) last = spotted
                    val label = last?.label(twentyFourHour = twentyFour).orEmpty()
                    Row(
                        Modifier.padding(start = 14.dp, end = 12.dp, bottom = 8.dp).height(44.dp).clip(CircleShape)
                            .background(scheme.primary.copy(alpha = 0.1f)).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.shell_clock), null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.primary, maxLines = 1)
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Don't set a date", role = Role.Button) { ignoreDate = true },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Default.Close, "Don't set a date", tint = scheme.primary, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}

/** Round button that morphs between mic, stop and send, with a halo that breathes with your voice. */
@Composable
private fun ComposerButton(action: MainAction, level: Float, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val voice by animateFloatAsState(level, tween(110, easing = LinearEasing), label = "voice")
    val listening = action == MainAction.STOP
    val haloAlpha by animateFloatAsState(if (listening) 1f else 0f, tween(250), label = "halo")
    // The ring only pulses while listening, so an idle composer never keeps the frame clock busy.
    val phase = remember { Animatable(0f) }
    LaunchedEffect(listening) {
        if (listening) while (true) { phase.snapTo(0f); phase.animateTo(1f, tween(1600, easing = LinearEasing)) }
        else phase.snapTo(0f)
    }

    val bg by animateColorAsState(if (action == MainAction.MIC) scheme.primaryContainer else scheme.primary, tween(200), label = "btnBg")
    val fg by animateColorAsState(if (action == MainAction.MIC) scheme.onPrimaryContainer else scheme.onPrimary, tween(200), label = "btnFg")
    val ring = scheme.primary

    Box(
        Modifier
            .size(48.dp)
            .drawBehind {
                if (haloAlpha <= 0.01f) return@drawBehind
                val base = 22.dp.toPx()
                drawCircle(ring.copy(alpha = 0.18f * haloAlpha), radius = base + 6.dp.toPx() * (0.3f + 0.7f * voice))
                val t = phase.value
                drawCircle(
                    ring.copy(alpha = (1f - t) * 0.35f * haloAlpha),
                    radius = base + 8.dp.toPx() * t,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
            .pressScale(interaction, 0.88f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer { val s = 1f + 0.06f * voice; scaleX = s; scaleY = s }
                .clip(CircleShape)
                .background(bg)
                .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button) { onClick() }
                .semantics {
                    contentDescription = when (action) {
                        MainAction.MIC -> "Start voice note"
                        MainAction.STOP -> "Stop listening"
                        MainAction.SEND -> "Save note"
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = action,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(Motion.pop(), initialScale = 0.4f)) togetherWith
                        (fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.4f))
                },
                label = "actionIcon",
            ) { a ->
                when (a) {
                    MainAction.MIC -> Icon(painterResource(R.drawable.ic_mic), null, tint = fg, modifier = Modifier.size(22.dp))
                    MainAction.STOP -> Icon(painterResource(R.drawable.ic_stop), null, tint = fg, modifier = Modifier.size(18.dp))
                    MainAction.SEND -> Icon(painterResource(R.drawable.capture_arrow_up), null, tint = fg, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun NoticeChip(n: Notice, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = scheme.inverseSurface, contentColor = scheme.inverseOnSurface, shadowElevation = 4.dp, modifier = modifier) {
        Row(Modifier.padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            when (n) {
                Notice.Saved -> {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(LowColor), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Saved", style = MaterialTheme.typography.labelLarge)
                    Text("  ·  organizing", style = MaterialTheme.typography.labelLarge, color = scheme.inverseOnSurface.copy(alpha = 0.6f))
                }
                is Notice.Problem -> {
                    Icon(Icons.Default.Warning, null, tint = HighColor, modifier = Modifier.size(16.dp).padding(start = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(n.message, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                }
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
private class PartialTranscriptTransformation(
    private val committed: Int,
    private val color: Color,
    /** Where a date or time was understood; those words are tinted. */
    private val dates: List<IntRange> = emptyList(),
    private val dateColor: Color = Color.Unspecified,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (committed >= text.length && dates.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled = buildAnnotatedString {
            append(text)
            dates.forEach { r ->
                if (r.first >= 0 && r.last < text.length) addStyle(SpanStyle(color = dateColor, fontWeight = FontWeight.Medium), r.first, r.last + 1)
            }
            if (committed < text.length) addStyle(SpanStyle(color = color), committed.coerceAtLeast(0), text.length)
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) =
        other is PartialTranscriptTransformation && other.committed == committed && other.color == color &&
            other.dates == dates && other.dateColor == dateColor
    override fun hashCode() = 31 * (31 * committed + color.hashCode()) + dates.hashCode()
}
