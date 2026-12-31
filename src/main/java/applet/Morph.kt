package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Lets a cover travel from the row it was pressed in to the page it opens, and back again. Only a screen that is [on] the move takes part. */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class Morph(val shared: SharedTransitionScope, override val transition: Transition<EnterExitState>, val on: () -> Boolean) : AnimatedVisibilityScope

internal val LocalMorph = compositionLocalOf<Morph?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable internal fun Modifier.morph(path: String?): Modifier {
    val morph = LocalMorph.current
    if (path.isNullOrEmpty() || morph == null || !morph.on() || reducedMotion()) return this
    return with(morph.shared) {
        this@morph.sharedElement(rememberSharedContentState(path), morph,
            boundsTransform = { _, _ -> tween(Motion.PAGE_IN, easing = Motion.Settle) })
    }
}

/**
 * One screen can show the same cover twice, but only the one under the finger may travel. A row
 * calls [touched] on itself, and its cover [morphFrom] with the same [spot].
 */
internal fun Modifier.touched(app: App, item: Item, spot: String): Modifier =
    if (!item.travels) this else pointerInput(item.path, spot) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (app.touched[item.path] == spot) return@awaitEachGesture
            if (app.touched.size > 100) app.touched.clear()
            app.touched[item.path] = spot
        }
    }

/** Every finger that comes down changes [App.touched], also the one that starts a scroll. Only the row it is on is built again for it. */
@Composable internal fun Modifier.morphFrom(app: App, item: Item, spot: String): Modifier {
    if (!item.travels || item.art.isEmpty()) return this
    val mine by remember(app, item.path, spot) { derivedStateOf { app.touched[item.path] == spot } }
    return morph(item.path.takeIf { mine })
}

private val Item.travels get() = kind in setOf("album", "playlist", "show", "episode", "user")
