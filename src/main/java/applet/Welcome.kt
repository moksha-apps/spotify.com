package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
internal fun Welcome(canOpen: Boolean, login: () -> Unit, explore: () -> Unit, note: String = "", settings: () -> Unit) {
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
                // Why the last try to log in ended here.
                if (note.isNotEmpty()) Text(note, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, body())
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
                Note(if (profiles.ready.isEmpty()) "No Spotify sign-in is noted on this phone, although the applet’s settings are. Nothing opens until you choose."
                    else "The applet can’t tell which profile you used last. Each one keeps its own Spotify sign-in, and nothing opens until you choose.",
                    Modifier.padding(top = 8.dp))
            }
            for (index in profiles.ready)
                MenuRow("Profile ${index + 1}", icon = Icon.Person, enabled = !busy, chevron = true) { open(index) }
            // While a sign-in can't be read, nothing is added beside it from here.
            if (!profiles.unread && profiles.next != null)
                MenuRow(if (profiles.ready.isEmpty()) "Add a profile" else "Add another profile", icon = Icon.Plus, note = "Starts signed out", enabled = !busy, line = false, action = add)
            if (unsaved) Note("Your choice couldn’t be saved. Try again.", Modifier.padding(horizontal = Gutter, vertical = 12.dp))
            if (profiles.unread) Note("At least one more profile was started or saved here and can’t be read. It may be one you were adding when the applet closed. It stays on this phone, unopened.",
                Modifier.padding(horizontal = Gutter, vertical = 16.dp))
        }
    }
}

/**
 * Shown when something is stored about the sign-ins and none of it can be read. Nothing is written until the
 * person decides to start over, and even then the old notes are copied first.
 */
@Composable
internal fun ProfilesLost(canRenew: Boolean, busy: Boolean, unsaved: Boolean, asking: Boolean = false, retry: () -> Unit, renew: () -> Unit) {
    var sure by remember { mutableStateOf(asking) }
    BackHandler(sure && !busy) { sure = false }
    Column(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        RootHeader("Spotify")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 24.dp)) {
            Title(if (sure) "Set up a new profile?" else "Your profiles can’t be read")
            Note(if (sure) "You log in to Spotify again. The applet keeps a copy of the old notes on this phone, but it can’t open the sign-ins they belong to. Your Spotify account stays as it is."
                else "This phone holds notes about your Spotify sign-ins, but the applet can’t read them now. Nothing was changed. Try again first, which starts the applet afresh.",
                Modifier.padding(top = 8.dp, bottom = 24.dp))
            if (unsaved) Text("The new profile couldn’t be saved, so nothing was set up.", Modifier.padding(bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, body())
            if (sure) {
                Button("Set up a new profile", Modifier.fillMaxWidth(), enabled = !busy, action = renew)
                Button("Go back", Modifier.fillMaxWidth().padding(top = 6.dp), Look.Quiet, enabled = !busy) { sure = false }
            } else {
                Button("Try again", Modifier.fillMaxWidth(), enabled = !busy, action = retry)
                if (canRenew) Button("Set up a new profile", Modifier.fillMaxWidth().padding(top = 6.dp), Look.Quiet, enabled = !busy) { sure = true }
            }
        }
    }
}

/** The notes about the sign-ins wait untouched, because they couldn't be copied first. */
@Composable
internal fun NotesUncopied(repeated: Boolean, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        RootHeader("Spotify")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 24.dp)) {
            Title("Your profiles need a copy first")
            Note((if (repeated) "That didn’t work again. " else "Saving your Spotify profiles was cut short last time. The applet copies its notes about them before it opens them, and that didn’t work. ") +
                "Nothing was changed. Free up some space on this phone, then try again.",
                Modifier.padding(top = 8.dp, bottom = 24.dp).semantics { liveRegion = LiveRegionMode.Polite })
            Button("Try again", Modifier.fillMaxWidth(), action = retry)
        }
    }
}
