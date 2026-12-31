package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Android asks about protected audio only while Spotify's own page is in front, once for each time
 * that page loads. This says why before the page and its question appear.
 */
@Composable internal fun ProtectedPage(app: App) {
    val wanted = app.permit
    val scope = rememberCoroutineScope()
    val pull = remember { Slide(0f, scope) }
    val still = reducedMotion()
    LaunchedEffect(wanted) { if (wanted != null) pull.set(0f) }
    AnimatedVisibility(wanted != null,
        enter = fadeIn(tween(Motion.STATE)) + if (still) EnterTransition.None else slideInVertically(tween(Motion.SHEET_IN, easing = Motion.Settle)) { it / 6 },
        exit = fadeOut(tween(Motion.STATE)) + if (still) ExitTransition.None else slideOutVertically(tween(Motion.SHEET_OUT, easing = Motion.Leave)) { it / 6 }) {
        Up(app.over, Layer.Protected)
        BackGesture(true, { if (!still && app.permit != null) pull.set(it) }, { pull.to(0f) }) { app.refuse() }
        val front by rememberUpdatedState(LocalFront.current)
        Column(Modifier.fillMaxSize().inert { app.permit == null || !front() }.graphicsLayer { val s = 1f - .08f * pull.value; scaleX = s; scaleY = s }
            .background(colors.page).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Allow protected audio" }) {
            Column(Modifier.weight(1f).statusBarsPadding()) {
                PageHeader("", app::refuse, cross = true)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center) {
                    CategoryArt("podcast", 3, Modifier.fillMaxWidth().aspectRatio(1.62f).clip(colors.shape))
                    Title("Let Spotify play audio here", Modifier.padding(top = 28.dp), 24)
                    Text("Spotify’s audio is copy-protected. Android has to allow protected playback for this applet before a song can start.",
                        Modifier.padding(top = 12.dp), body())
                    Text("Spotify’s page opens and Android asks there. Your answer is up to you. Close the page yourself when you’re done, then press play.",
                        Modifier.padding(top = 10.dp), small())
                }
            }
            Column(Modifier.fillMaxWidth().hairline(colors.line, top = true).background(colors.footer).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)) {
                Button("Open Spotify’s page", Modifier.fillMaxWidth()) { app.allow() }
                Button("Not now", Modifier.fillMaxWidth(), Look.Quiet) { app.refuse() }
            }
        }
    }
}
