package com.quicknote.app

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.snap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/** Shared motion so every surface moves with the same feel: quick, soft springs with no overshoot except on "pops". */
object Motion {
    /** The "Reduce motion" switch: movement and bounce stop, things simply appear in place. */
    var reduced by mutableStateOf(false)

    /** Default for layout and position changes. */
    fun <T> soft(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    /** Snappier, for small things like chips and icons. */
    fun <T> snappy(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    /** A little overshoot for satisfying confirmations (check marks, send). */
    fun <T> pop(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)

    val placement: FiniteAnimationSpec<IntOffset> get() =
        if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))
    val size: FiniteAnimationSpec<IntSize> get() =
        if (reduced) snap() else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntSize(1, 1))
}

/** Shrinks slightly while pressed, then springs back: the tactile "give" of a physical card. */
fun Modifier.pressScale(interaction: InteractionSource, pressed: Float = 0.97f): Modifier = composed {
    val isPressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (isPressed && !Motion.reduced) pressed else 1f, Motion.pop(), label = "pressScale")
    graphicsLayer { scaleX = s; scaleY = s }
}
