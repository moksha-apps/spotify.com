package applet

import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

/** Every duration, easing and spring in the applet. Screens never name their own. */
internal object Motion {
    const val PRESS = 110
    const val STATE = 180
    const val PAGE_IN = 300
    const val PAGE_OUT = 250
    const val SHEET_IN = 290
    const val SHEET_OUT = 200
    const val TAB = 200
    const val MESSAGE = 220

    val Settle = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val Leave = CubicBezierEasing(.4f, 0f, 1f, 1f)

    /** Critically damped, so a released sheet keeps the finger's speed and never bounces. */
    fun <T> follow() = spring<T>(Spring.DampingRatioNoBouncy, 420f)
    /** A saved tick or a like is the one place a little overshoot is allowed. */
    fun <T> pop() = spring<T>(.55f, 600f)
    fun <T> state() = tween<T>(STATE, easing = Settle)

    fun push(reduced: Boolean): ContentTransform = if (reduced) cut() else
        (slideInHorizontally(tween(PAGE_IN, easing = Settle)) { it } togetherWith
            slideOutHorizontally(tween(PAGE_IN, easing = Settle)) { -it / 4 })
            .apply { targetContentZIndex = 1f }

    fun pop(reduced: Boolean): ContentTransform = if (reduced) cut() else
        (slideInHorizontally(tween(PAGE_OUT, easing = Settle)) { -it / 4 } togetherWith
            slideOutHorizontally(tween(PAGE_OUT, easing = Settle)) { it })
            .apply { targetContentZIndex = -1f }

    fun tab(forward: Boolean, reduced: Boolean): ContentTransform = if (reduced) cut() else {
        val step = if (forward) 1 else -1
        (fadeIn(tween(TAB, easing = Settle)) + slideInHorizontally(tween(TAB, easing = Settle)) { step * it / 14 }) togetherWith
            (fadeOut(tween(TAB / 2)) + slideOutHorizontally(tween(TAB, easing = Settle)) { -step * it / 14 })
    }

    fun swap(): ContentTransform = fadeIn(tween(STATE)) togetherWith fadeOut(tween(PRESS))
    private fun cut(): ContentTransform = fadeIn(tween(PRESS)) togetherWith fadeOut(tween(PRESS))
}

/** The applet's own switch in Settings. */
internal val LocalStill = staticCompositionLocalOf { false }

/** On with that switch or Android's "Remove animations". Movement becomes a short fade. */
@Composable internal fun reducedMotion(): Boolean {
    if (LocalStill.current) return true
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * The one way a control answers a finger: it dims and sinks slightly while pressed. Scrolling
 * away cancels the press. Rows pass [sink] = false so a full-width line does not shrink.
 */
internal fun Modifier.press(
    label: String? = null, enabled: Boolean = true, role: Role? = Role.Button, sink: Boolean = true,
    long: (() -> Unit)? = null, action: () -> Unit,
): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val down by touches.collectIsPressedAsState()
    val amount = animateFloatAsState(if (down) 1f else 0f, tween(Motion.PRESS), label = "press")
    val still = reducedMotion()
    val haptic = LocalHapticFeedback.current
    val look = graphicsLayer {
        alpha = 1f - .28f * amount.value
        if (sink && !still) { scaleX = 1f - .03f * amount.value; scaleY = scaleX }
    }
    if (long == null) look.clickable(touches, null, enabled, label, role, action)
    else look.combinedClickable(touches, null, enabled, label, role, onLongClickLabel = "Open menu",
        onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); long() }, onClick = action)
}

/** A slow light passing over loading shapes. It stops with the composition that shows it. */
internal fun Modifier.shimmer(): Modifier = composed {
    if (reducedMotion()) return@composed this
    val phase = rememberInfiniteTransition(label = "loading").animateFloat(.55f, 1f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "loading")
    graphicsLayer { alpha = phase.value }
}
