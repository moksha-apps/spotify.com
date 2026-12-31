package applet

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.BrowserEngine
import computer.nirvana.moksha.runtime.MokshaSettings

/** Screens the applet makes itself. Every other path belongs to Spotify. */
internal const val STORAGE = "storage"
internal const val ABOUT = "about"
internal const val SETTINGS = "/settings"

/** The account sheet: who is signed in, the places that belong to them, and the other profiles. */
internal fun accountSheet(app: App) = app.over.open("Your account") {
    val over = app.over
    val site = app.site
    fun go(path: String, title: String) { over.close(); app.open(path, title) }
    MenuRow("Profile ${app.host.profile + 1}", icon = Icon.Person, note = when (site.account) {
        Account.Member -> "Signed in on open.spotify.com"
        Account.Expired -> "Spotify signed you out"
        Account.Checking -> "Checking with Spotify…"
        Account.Guest -> "Not signed in"
    }, trailing = { CheckMark(true) })
    for (index in app.host.profiles) if (index != app.host.profile)
        MenuRow("Profile ${index + 1}", icon = Icon.Person, note = "Switch to this one") { over.close(); switch(app, index) }
    MenuRow("Add another profile", icon = Icon.Plus) { over.close(); switch(app, null) }
    if (site.account == Account.Guest || site.account == Account.Expired)
        MenuRow("Log in", icon = Icon.Out) { over.close(); app.host.login() }
    if (site.profile.isNotEmpty()) MenuRow("See your profile", icon = Icon.Person, chevron = true) { go(site.profile, "Your profile") }
    if (app.member) {
        MenuRow("What’s new", icon = Icon.Bell, chevron = true) { go("/content-feed", "What’s new") }
        MenuRow("Find people", icon = Icon.People, chevron = true) { over.close(); app.findPeople() }
        MenuRow("Recently played", icon = Icon.Clock, chevron = true) { go("/recently-played", "Recently played") }
    }
    MenuRow("Settings", icon = Icon.Settings, chevron = true, line = false) { go(SETTINGS, "Settings") }
}

private fun switch(app: App, index: Int?) = app.over.ask(if (index == null) "Add a profile?" else "Switch to profile ${index + 1}?",
    "What’s playing stops. Each profile keeps its own sign-in on this phone.", if (index == null) "Add" else "Switch") {
    if (index == null) app.host.addProfile() else app.host.switchTo(index)
}

@Composable private fun Page(app: App, title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize()) {
    PageHeader(title, { app.back() })
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp), content = content)
}

@Composable private fun Group(name: String) = Label(name, Modifier.padding(start = Gutter, top = 24.dp, bottom = 6.dp))

private val topics = listOf(
    Triple("Profile and account", Icon.Person, "Name, photo, followers, plan, password"),
    Triple("Privacy and social", Icon.Shield, "Listening activity, recent artists, blocked people"),
    Triple("Playback", Icon.Play, "Moving covers"),
    Triple("Audio quality", Icon.Volume, "Streaming quality, even volume"),
    Triple("Notifications", Icon.Bell, "New music, episodes, concerts"),
    Triple("Content", Icon.Hidden, "Explicit songs and episodes"),
    Triple("Language", Icon.Globe, "What Spotify’s own pages are written in"),
)
/** These are chosen in the applet first. The rest open Spotify's page straight away. */
private val prepared = mapOf("Playback" to "playback", "Audio quality" to "sound", "Content" to "content", "Language" to "language")
private val sizes = listOf("Smaller" to .9f, "System size" to 1f, "Larger" to 1.15f, "Largest" to 1.3f)

@Composable internal fun SettingsScreen(app: App, place: Place) = Page(app, "Settings") {
    val host = app.host
    val over = app.over
    // What somebody looked for is theirs, so the whole list stands here until they are proven again.
    val term = if (app.covered) "" else place.term
    fun shows(vararg words: String) = term.isBlank() || words.any { it.contains(term.trim(), true) }
    Field(term, "Find a setting", Modifier.padding(horizontal = Gutter, vertical = 10.dp), covered = app.covered) { place.term = it }
    // While searching, each match stands alone and says where it belongs.
    val finding = term.isNotBlank()
    fun note(section: String, usual: String = "") = if (finding) section else usual
    val here = "This applet"; val there = "On Spotify"; val phone = "On this phone"
    // One that has a screen of its own is found under that name already.
    val single = if (finding) (prefNames + pointers).filter { (name, _, section) -> name != section && shows(name, section) } else emptyList()
    // A screen found only by what it holds steps back for the very setting that was meant.
    val account = topics.filter { (name, _, about) -> shows(name, there) || shows(about) && single.none { it.third == name } }
    val hidden = shows("Private session", "Privacy", there) && app.hidden != null && app.site.owner != null
    val theme = shows("Appearance", "Theme", "Dark", "Display", here)
    val text = shows("Text size", "Font", "Display", here)
    val compact = shows("Compact library", "Covers", "Names only", here)
    val still = shows("Reduce motion", "Animation", here)
    val plays = shows("Plays on artist pages", here)
    val sleep = shows("Sleep timer", here)
    val mute = shows("Mute this applet", "Sound", "Audio", "Volume", here) && app.sound.able
    val storage = shows("Storage", "Covers", "Recent searches", phone)
    val moksha = shows("Moksha Settings", "Browser", "Developer tools", phone)
    val about = shows("About", "Version", phone)

    if (!finding) Group(here)
    if (theme) MenuRow("Appearance", icon = Icon.Sun, note = note(here), value = host.appearance.label, chevron = true) {
        over.pick("Appearance", Theme.entries.map { it.label }, host.appearance.label) { name -> host.appearance = Theme.entries.first { it.label == name } }
    }
    if (text) {
        val size = sizes.firstOrNull { it.second == host.textScale }?.first ?: "System size"
        MenuRow("Text size", icon = Icon.Type, note = note(here), value = size, chevron = true) {
            over.pick("Text size", sizes.map { it.first }, size) { name -> host.textScale = sizes.first { it.first == name }.second }
        }
    }
    if (compact) SwitchRow("Compact library", host.layout == "Compact", note(here, "Names only, no covers"), Icon.Lines) { host.layout = if (it) "Compact" else "List" }
    if (still) SwitchRow("Reduce motion", host.still, note(here, "Pages fade instead of moving"), Icon.Hidden) { host.still = it }
    if (plays) SwitchRow("Plays on artist pages", host.plays, note(here, "How often each song was played"), Icon.Play) { host.plays = it }
    if (sleep) MenuRow("Sleep timer", icon = Icon.Moon, note = note(here), value = host.stops.replaceFirstChar { it.uppercase() }.ifEmpty { "Off" }, chevron = true) {
        sleepSheet(over, app.playerActions())
    }
    if (mute) SwitchRow("Mute this applet", app.sound.chosen,
        note(here, if (!app.sound.chosen) "Keeps this applet’s sound off" else if (app.sound.silent) "Muted until you turn this off" else "Turning the sound off"),
        Icon.Volume) { app.sound.choose(it) }
    if (!finding) Group(there)
    if (hidden) {
        val on = app.hidden == true
        SwitchRow("Private session", on, note(there, "Nobody sees what you play while it’s on"), Icon.Hidden) { app.privacy(!on) }
    }
    for ((name, path, section) in single) MenuRow(name, icon = topics.first { it.first == section }.second, note = section, chevron = true) { app.open(path, section) }
    if (account.isNotEmpty()) {
        for ((name, icon, about) in account) MenuRow(name, icon = icon, note = note(there, about), chevron = name in prepared,
            trailing = if (name in prepared) null else ({ Glyph(Icon.Out, colors.muted, size = 18.dp) })) {
            val own = prepared[name]
            if (own != null) app.open(PREFS + own, name)
            else if (!app.member) app.needAccount("Log in to change this", "These settings belong to your Spotify account.")
            else over.ask("Open $name on Spotify?", "Spotify keeps these on its own settings page. Opening it can pause what’s playing.", "Open Spotify") {
                app.visit(if (name == "Profile and account" && app.site.profile.isNotEmpty()) app.site.profile else "/settings", name, if (app.account.isEmpty()) "Check that this is your account" else "Check it’s ${app.account} first")
            }
        }
    }
    if (!finding) Group(phone)
    if (storage) MenuRow("Storage", icon = Icon.Folder, note = note(phone), chevron = true) { app.open(STORAGE, "Storage") }
    if (moksha) MenuRow("Moksha Settings", icon = Icon.Settings, note = note(phone, "Browser and developer tools"), chevron = true) { MokshaSettings.show(host.activity) }
    if (about) MenuRow("About", icon = Icon.Info, note = note(phone), chevron = true) { app.open(ABOUT, "About") }
    if (moksha && !host.activity.usesWebView()) Text("This browser can’t play protected songs. Choose Android System WebView in Moksha Settings, then log in again.",
        Modifier.padding(Gutter), small())
    if (account.isEmpty() && single.isEmpty() && listOf(theme, text, compact, still, plays, sleep, mute, hidden, storage, moksha, about).none { it }) Text("No setting matches “${term.trim()}”.", Modifier.padding(Gutter), small())
    if (app.member && term.isBlank()) MenuRow("Log out", icon = Icon.Leave, danger = true, line = false) {
        over.ask("Log out of Spotify?", "Spotify’s own menu does this. Open it, choose your picture, then Log out. What’s playing stops.", "Open Spotify") { app.visit("/", "Spotify") }
    }
}

@Composable internal fun StorageScreen(app: App) = Page(app, "Storage") {
    val art = LocalArtwork.current
    val context = LocalContext.current
    var bytes by remember { mutableIntStateOf(art.bytes) }
    var recent by remember { mutableIntStateOf(app.search.recent.size + app.search.opened.size) }
    MenuRow("Covers", icon = Icon.Disc, note = Formatter.formatShortFileSize(context, bytes.toLong()), trailing = {
        Button("Clear", look = Look.Outline, enabled = bytes > 0, height = 44.dp) {
            app.over.ask("Clear covers?", "They load again when you’re online.", "Clear") {
                val freed = art.clear()
                bytes = art.bytes
                app.over.say("Cleared " + Formatter.formatShortFileSize(context, freed.toLong()))
            }
        }
    })
    MenuRow("Recent searches", icon = Icon.Clock, note = if (app.covered) "" else if (recent == 0) "None" else "$recent kept until you leave", trailing = {
        Button("Clear", look = Look.Outline, enabled = recent > 0 && !app.covered, height = 44.dp) {
            app.forgetSearches { recent = 0 }
        }
    })
    Text("Spotify doesn’t let this applet store songs, so none are listed here.", Modifier.padding(Gutter), small())
}

@Composable internal fun AboutScreen(app: App) = Page(app, "About") {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    Column(Modifier.padding(horizontal = Gutter, vertical = 20.dp)) {
        Box(Modifier.size(64.dp).background(colors.tile, CircleShape), Alignment.Center) { Glyph(Icon.Disc, colors.accent, size = 32.dp) }
        Title("Spotify applet", Modifier.padding(top = 14.dp))
        Note("Version ${version ?: "in development"}, built on Moksha")
    }
    MenuRow("Reads", icon = Icon.Globe, value = "open.spotify.com")
    MenuRow("Open the original site", icon = Icon.Out) { app.visit("/", "Spotify") }
    Text("Made independently. Not from Spotify.", Modifier.padding(Gutter), small())
}

internal fun android.app.Activity.usesWebView() = MokshaSettings.engine(this) == BrowserEngine.WEBVIEW
