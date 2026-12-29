package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
                Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).background(colors.tile, CircleShape)) {
                    IconButton(Icon.Settings, "Moksha Settings", action = settings)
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
                Button(if (canOpen) "Log in" else "Opening Spotify…", Modifier.fillMaxWidth(), Look.Primary,
                    enabled = canOpen, height = 52.dp, action = login)
                Button("Look around first", Modifier.fillMaxWidth(), Look.Quiet, action = explore)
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

/** Shown instead of guessing when the phone's notes don't say which profile was open. */
@Composable
internal fun ProfileChooser(profiles: Profiles, busy: Boolean, unsaved: Boolean, open: (Int) -> Unit, add: () -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        RootHeader("Spotify")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Column(Modifier.padding(horizontal = Gutter, vertical = 24.dp)) {
                Title("Choose a profile")
                Note(if (profiles.ready.isEmpty()) "The applet can’t read the profiles kept on this phone. Nothing was changed, and nothing opens until you choose."
                    else "The applet can’t tell which profile you used last. Each one keeps its own Spotify sign-in, and nothing opens until you choose.",
                    Modifier.padding(top = 8.dp))
            }
            for (index in profiles.ready)
                MenuRow("Profile ${index + 1}", icon = Icon.Person, enabled = !busy, chevron = true) { open(index) }
            MenuRow("Add another profile", icon = Icon.Plus, note = "Starts signed out", enabled = !busy, line = false, action = add)
            if (unsaved) Note("Your choice couldn’t be saved. Try again.", Modifier.padding(horizontal = Gutter, vertical = 12.dp))
            if (profiles.unread) Note("At least one more profile was started or saved here and can’t be read. It may be one you were adding when the applet closed. It stays on this phone, unopened.",
                Modifier.padding(horizontal = Gutter, vertical = 16.dp))
        }
    }
}
