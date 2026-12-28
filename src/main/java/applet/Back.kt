package applet

import android.content.ContextWrapper
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** Handles Back while [enabled]. The newest one on screen wins. */
@Composable internal fun BackHandler(enabled: Boolean = true, back: () -> Unit) = BackGesture(enabled, {}, {}, back)

/** Back with its gesture: [progress] follows the finger, [cancel] undoes it, [back] commits. */
@Composable internal fun BackGesture(enabled: Boolean, progress: (Float) -> Unit, cancel: () -> Unit, back: () -> Unit) {
    val moved by rememberUpdatedState(progress)
    val undone by rememberUpdatedState(cancel)
    val done by rememberUpdatedState(back)
    val callback = remember { object : OnBackPressedCallback(false) {
        override fun handleOnBackProgressed(backEvent: BackEventCompat) = moved(backEvent.progress)
        override fun handleOnBackCancelled() = undone()
        override fun handleOnBackPressed() = done()
    } }
    SideEffect { callback.isEnabled = enabled }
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
