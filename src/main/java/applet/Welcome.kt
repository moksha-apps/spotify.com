package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

// Warm wave bands, back to front, drawn natively so the first screen needs no asset.
private val WaveBands = listOf(
    0xffd8673f, 0xff4e1430, 0xffeba985, 0xff5e1a14, 0xffa0322f, 0xfff2d6c4, 0xffd8673f, 0xff4e1430,
)

@Composable
internal fun Welcome(canOpen: Boolean, login: () -> Unit, explore: () -> Unit, settings: () -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.page)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                Waves(Modifier.fillMaxWidth().height(330.dp))
                Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)
                    .size(48.dp).background(colors.tile, CircleShape)
                    .clickable(role = Role.Button, onClick = settings)
                    .semantics { contentDescription = "Moksha Settings" }, Alignment.Center) {
                    Glyph("Settings", colors.ink)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Label("Moksha · open.spotify.com", Modifier.padding(top = 28.dp, bottom = 10.dp))
                Text("Everything you play,", style = TextStyle(colors.ink, 32.sp, FontWeight.Bold, lineHeight = 38.sp))
                Text("close to hand.", style = TextStyle(colors.accent, 32.sp, FontWeight.Bold, lineHeight = 38.sp))
                Note("You sign in on open.spotify.com itself. Your password goes only to Spotify, and the session stays on this phone.",
                    Modifier.padding(top = 14.dp, bottom = 24.dp))
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.footer)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(colors.accent, colors.shape)
                    .clickable(enabled = canOpen, role = Role.Button, onClick = login)
                    .padding(vertical = 14.dp), Alignment.Center) {
                    Text(if (canOpen) "Log in" else "Opening Spotify…",
                        style = TextStyle(colors.onAccent, 16.sp, FontWeight.Bold))
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = explore).padding(vertical = 12.dp), Alignment.Center) {
                    Text("Look around first", style = TextStyle(colors.accent, 15.sp, FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun Waves(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Color(WaveBands.first()))
        val gaps = WaveBands.size - 1
        for (i in 1..gaps) {
            val base = h * (i - 0.5f) / gaps
            val amp = h * 0.06f
            val phase = i * 1.3f
            val wavelength = 2f * PI.toFloat() * 1.4f
            val path = Path().apply {
                moveTo(0f, base + amp * sin(phase))
                var x = 0f
                val step = w / 24f
                while (x <= w) {
                    lineTo(x, base + amp * sin(phase + x / w * wavelength))
                    x += step
                }
                lineTo(w, base + amp * sin(phase + wavelength))
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path, Color(WaveBands[i]))
        }
    }
}
