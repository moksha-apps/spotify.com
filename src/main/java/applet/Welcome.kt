package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Welcome(canOpen: Boolean, login: () -> Unit, explore: () -> Unit, settings: () -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 16.dp)) {
        Link("Moksha Settings", settings)
        Title("Everything you play, close to hand.", Modifier.padding(top = 24.dp), 32)
        Note("Sign in on open.spotify.com. Your password goes to Spotify and your session stays on this phone.",
            Modifier.padding(vertical = 16.dp))
        Box(Modifier.fillMaxWidth().background(colors.accent, colors.shape).heightIn(min = 52.dp)
            .clickable(enabled = canOpen, role = Role.Button, onClick = login), Alignment.Center) {
            BasicText(if (canOpen) "Log in" else "Opening Spotify…",
                style = TextStyle(colors.onAccent, 16.sp, FontWeight.Bold))
        }
        Link("Look around first", explore)
    }
}
