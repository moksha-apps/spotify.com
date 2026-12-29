package applet

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.Animatable as ColorAnimatable
import androidx.compose.animation.core.*
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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

    /** The applet's own switch in Settings. */
    var calm by mutableStateOf(false)
    /** Android's "Remove animations", which can change while the applet is open. */
    var removed by mutableStateOf(false); private set
    /** Movement becomes a short fade, or nothing where a fade would say nothing. */
    val still get() = calm || removed

    fun read(resolver: ContentResolver) {
        removed = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    /** Critically damped, so a released sheet keeps the finger's speed and never bounces. */
    fun <T> follow(): FiniteAnimationSpec<T> = if (still) tween(PRESS) else spring(Spring.DampingRatioNoBouncy, 420f)
    /** A saved tick or a like is the one place a little overshoot is allowed. */
    fun <T> pop() = spring<T>(.55f, 600f)
    /** For colours and fades. */
    fun <T> state() = tween<T>(STATE, easing = Settle)
    /** For anything that changes place or size. */
    fun <T> move(): FiniteAnimationSpec<T> = if (still) snap() else state()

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

@Composable internal fun reducedMotion() = Motion.still

/** Follows Android's setting for as long as the applet is drawn. */
@Composable internal fun WatchMotion() {
    val resolver = LocalContext.current.contentResolver
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = Motion.read(resolver)
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        Motion.read(resolver)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
}

/** Rows glide to their new place when the list around them changes. */
@Composable internal fun LazyItemScope.glide(): Modifier = if (Motion.still) Modifier else Modifier.animateItem(fadeInSpec = null)

internal suspend fun LazyListState.reach(index: Int) = if (Motion.still) scrollToItem(index) else animateScrollToItem(index)
internal suspend fun ScrollState.reach(to: Int) { if (Motion.still) scrollTo(to) else animateScrollTo(to) }

/** A position from 0 to 1 with one owner at a time, a finger or one movement. The latest one stops the other. */
internal class Slide(start: Float, private val scope: CoroutineScope) {
    var value by mutableFloatStateOf(start); private set
    private var job: Job? = null

    fun set(to: Float) { job?.cancel(); value = to.coerceIn(0f, 1f) }

    fun to(end: Float, spec: AnimationSpec<Float> = Motion.follow(), speed: Float = 0f, done: () -> Unit = {}) {
        job?.cancel()
        job = scope.launch {
            animate(value, end, speed, spec) { at, _ -> value = at.coerceIn(0f, 1f) }
            done()
        }
    }
}

/**
 * The one way a control answers a finger: it dims and sinks slightly while pressed. Scrolling
 * away cancels the press. Rows pass [sink] = false so a full-width line does not shrink.
 * A control that nobody touches carries no animation, so rows are cheap to bring in while scrolling.
 */
internal fun Modifier.press(
    label: String? = null, enabled: Boolean = true, role: Role? = Role.Button, sink: Boolean = true,
    long: (() -> Unit)? = null, action: () -> Unit,
): Modifier =
    if (long == null) clickable(null, Pressed(sink), enabled, label, role, action)
    else combinedClickable(null, Pressed(sink), enabled, label, role, onLongClickLabel = "Open menu", onLongClick = long, onClick = action)

private data class Pressed(val sink: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressedNode(interactionSource, sink)
}

private class PressedNode(private val touches: InteractionSource, private val sink: Boolean) : Modifier.Node(), DrawModifierNode {
    private var amount = Animatable(0f)

    override fun onAttach() {
        amount = Animatable(0f)
        coroutineScope.launch {
            var fingers = 0
            touches.interactions.collect {
                when (it) {
                    is PressInteraction.Press -> fingers++
                    is PressInteraction.Release, is PressInteraction.Cancel -> fingers = maxOf(0, fingers - 1)
                    else -> return@collect
                }
                val end = if (fingers > 0) 1f else 0f
                launch { amount.animateTo(end, tween(Motion.PRESS)) }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val now = amount.value
        if (now == 0f) return drawContent()
        withTransform({ if (sink && !Motion.still) (1f - .03f * now).let { scale(it, it) } }) {
            drawContext.canvas.withSaveLayer(size.toRect(), Paint().apply { alpha = 1f - .28f * now }) { this@draw.drawContent() }
        }
    }
}

/** A colour that fades to [goal] when it changes. Until the first change it is only the colour. */
@Composable internal fun toned(goal: Color): Color {
    val first = remember { goal }
    val changed = remember { booleanArrayOf(false) }
    if (goal != first) changed[0] = true
    if (!changed[0]) return goal
    val shown = remember { ColorAnimatable(first) }
    LaunchedEffect(goal) { shown.animateTo(goal, Motion.state()) }
    return shown.value
}

/** A slow light passing over loading shapes. It stops with the composition that shows it. */
internal fun Modifier.shimmer(): Modifier = composed {
    if (reducedMotion()) return@composed this
    val phase = rememberInfiniteTransition(label = "loading").animateFloat(.55f, 1f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "loading")
    graphicsLayer { alpha = phase.value }
}
