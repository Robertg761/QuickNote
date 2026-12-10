package com.quicknote.app

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** The app's small vocabulary of touch feedback, so each kind of action feels like itself. */
enum class Buzz { SAVE, DONE, UNDONE, PIN, THRESHOLD, HOLD }

fun View.buzz(kind: Buzz) {
    val r = Build.VERSION.SDK_INT >= 30
    val c = when (kind) {
        Buzz.SAVE -> HapticFeedbackConstants.VIRTUAL_KEY           // a light tap: it's kept
        Buzz.DONE -> if (r) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS // a firm double tick
        Buzz.UNDONE -> HapticFeedbackConstants.CLOCK_TICK
        Buzz.PIN -> HapticFeedbackConstants.CONTEXT_CLICK
        Buzz.THRESHOLD -> if (r) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.CLOCK_TICK
        Buzz.HOLD -> HapticFeedbackConstants.LONG_PRESS
    }
    performHapticFeedback(c)
}

/**
 * A short, calm flourish for the moment the Now list empties: rings ripple out from a tick and
 * fade. Draws nothing the rest of the time, and nothing at all when motion is reduced.
 */
@Composable
fun AllClearMoment(trigger: Int, modifier: Modifier = Modifier) {
    val p = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger > 0 && !Motion.reduced) {
            p.snapTo(0f)
            p.animateTo(1f, tween(1500, easing = LinearOutSlowInEasing))
        }
    }
    val v = p.value
    if (v >= 1f) return
    val color = MaterialTheme.colorScheme.primary
    val onColor = MaterialTheme.colorScheme.onPrimary
    Canvas(modifier.size(240.dp)) {
        for (i in 0..2) {
            val start = i * 0.14f
            val t = ((v - start) / (1f - start)).coerceIn(0f, 1f)
            if (t > 0f) drawCircle(color.copy(alpha = (1f - t) * 0.4f), radius = size.minDimension / 2f * t, style = Stroke(3.dp.toPx()))
        }
        val a = when { v < 0.12f -> v / 0.12f; v > 0.7f -> ((1f - v) / 0.3f).coerceIn(0f, 1f); else -> 1f }
        val s = 30.dp.toPx()
        drawCircle(color.copy(alpha = a), radius = s)
        val draw = (v / 0.3f).coerceIn(0f, 1f)
        val x0 = center.x - s * 0.42f; val y0 = center.y + s * 0.02f
        val x1 = center.x - s * 0.1f; val y1 = center.y + s * 0.34f
        val x2 = center.x + s * 0.46f; val y2 = center.y - s * 0.3f
        val path = Path().apply {
            moveTo(x0, y0)
            val first = (draw / 0.4f).coerceIn(0f, 1f)
            lineTo(x0 + (x1 - x0) * first, y0 + (y1 - y0) * first)
            if (draw > 0.4f) {
                val second = ((draw - 0.4f) / 0.6f).coerceIn(0f, 1f)
                lineTo(x1 + (x2 - x1) * second, y1 + (y2 - y1) * second)
            }
        }
        drawPath(path, onColor.copy(alpha = a), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
