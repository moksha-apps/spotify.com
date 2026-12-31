package applet

import android.content.ContextWrapper
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** Tells whether nothing lies over the layer this is read in. Only that layer answers Back or takes the keyboard. */
internal val LocalFront = staticCompositionLocalOf<() -> Boolean> { { true } }

/** Whether the screen this is part of is still the one the person chose. False as soon as they leave it. */
internal val LocalChosen = staticCompositionLocalOf<() -> Boolean> { { true } }

/** Handles Back while [enabled] and in front. The newest one on screen wins. */
@Composable internal fun BackHandler(enabled: Boolean = true, back: () -> Unit) = BackGesture(enabled, {}, {}, back = back)

/** Back with its gesture: [start] is where it begins, [progress] follows the finger, [cancel] undoes it, [back] commits. */
@Composable internal fun BackGesture(enabled: Boolean, progress: (Float) -> Unit, cancel: () -> Unit, start: () -> Unit = {}, back: () -> Unit) {
    val began by rememberUpdatedState(start)
    val moved by rememberUpdatedState(progress)
    val undone by rememberUpdatedState(cancel)
    val done by rememberUpdatedState(back)
    val callback = remember { object : OnBackPressedCallback(false) {
        override fun handleOnBackStarted(backEvent: BackEventCompat) = began()
        override fun handleOnBackProgressed(backEvent: BackEventCompat) = moved(backEvent.progress)
        override fun handleOnBackCancelled() = undone()
        override fun handleOnBackPressed() = done()
    } }
    val front = LocalFront.current()
    SideEffect { callback.isEnabled = enabled && front }
    val activity = rememberActivity()
    DisposableEffect(activity) {
        activity?.onBackPressedDispatcher?.addCallback(callback)
        onDispose { callback.remove() }
    }
}

@Composable internal fun rememberActivity(): ComponentActivity? {
    val context = LocalContext.current
    return remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().firstOrNull()
    }
}
