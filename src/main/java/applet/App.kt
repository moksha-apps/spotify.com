package applet

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.*

/** What the screens need from the activity. */
internal interface Host {
    val activity: Activity
    /** Spotify's own page has been shown at least once, so it can be left open for a person's own steps. */
    val visited: Boolean
    val quiet: Boolean
    val remaining: Int
    val profiles: Int
    val profile: Int
    var appearance: Theme
    var textScale: Float
    fun website(page: PlayerPage? = null, title: String = "Spotify")
    fun login()
    fun timer(minutes: Int)
    fun mute()
    fun unmute()
    fun switchTo(profile: Int, add: Boolean = false)
}

/** Everything the screens share. One is made for each open session. */
internal class App(
    val host: Host, val site: Site, val catalog: Catalog, val search: Search, val actions: Actions,
    val over: Overlay, val player: Player, private val scope: CoroutineScope,
) {
    val trail = Trail()
    /** Where on its screen each opened place was last pressed, so its cover can travel from there. */
    val touched = mutableStateMapOf<String, String>()
    /** The cover being shown in full, with its title and artist. */
    var cover by mutableStateOf<Triple<String, String, String>?>(null)
    /** The page or row that was asked to play and has not started yet. */
    var starting by mutableStateOf<String?>(null); private set
    private var start: Job? = null

    /** Whether Spotify's private session is on, once its settings page has said so. */
    var hidden by mutableStateOf<Boolean?>(null)

    val member get() = site.account == Account.Member

    fun open(path: String, title: String = "", art: String = "", byline: String = "") {
        search.focused = false
        trail.open(Place(path, title, art, byline))
    }

    /** Opens a row, or plays it when it is something to hear. [from] is the list it sits in. */
    fun open(item: Item, from: String? = null) = when {
        item.path.isEmpty() -> Unit
        item.unavailable -> over.say("Spotify doesn’t offer this here")
        item.kind == "track" || item.kind == "chapter" -> play(from ?: item.path, item.path.takeIf { from != null })
        else -> open(item.path, item.title, item.art, item.creator)
    }

    fun back(): Boolean {
        trail.top?.let(catalog::close)
        return trail.back()
    }

    fun choose(tab: Tab) {
        if (tab != trail.tab) trail.choose(tab)
        else if (trail.stack.isNotEmpty()) trail.root()
        else tab.path?.let { path -> scope.launch { site.view(path).scroll.animateScrollToItem(0) } }
    }

    fun loading(path: String) = starting == path
    fun sounding(path: String) = player.now?.playing == true && site.track != null && path == "/track/" + site.track

    fun play(path: String, item: String? = null) {
        if (!member) return needAccount("Log in to listen", "Spotify plays music for signed-in listeners. You can still look around.")
        if (sounding(item ?: path)) return player.send("Pause")
        start?.cancel()
        start = scope.launch {
            starting = item ?: path
            try {
                if (!site.start(path, item)) over.say("Spotify didn’t start it", "Open Spotify") { visit(item ?: path) }
            } finally { starting = null }
        }
    }

    fun needAccount(title: String, note: String) = over.ask(title, note, "Log in", "Not now") { host.login() }

    fun visit(path: String, title: String = "Spotify") = host.website(pageFor(path), title)

    fun share(path: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://open.spotify.com$path")
        try { host.activity.startActivity(Intent.createChooser(send, null)) }
        catch (_: ActivityNotFoundException) { over.say("Sharing is unavailable") }
    }
}

private val shareable = setOf("album", "track", "artist", "episode", "show", "playlist", "user")
internal fun shareable(path: String) = collectionPath.matches(path) && path.removePrefix("/").substringBefore('/') in shareable &&
    path.count { it == '/' } == 2

private val destinations = setOf("/", "/search", "/collection", "/content-feed", "/recently-played", "/settings", "/concerts", "/queue")
internal fun pageFor(path: String): PlayerPage = if (path in destinations) PlayerPage.Destination(path) else PlayerPage.Entry(path)

internal val LocalApp = staticCompositionLocalOf<App> { error("No session") }

@Composable internal fun ShareButton(kind: String, id: String, title: String, tint: Color = colors.ink) {
    val app = LocalApp.current
    if (shareable("/$kind/$id")) IconButton(Icon.Share, "Share $title", tint = tint) { app.share("/$kind/$id") }
}

internal fun App.playerActions(raise: () -> Unit = {}, lower: () -> Unit = {}): PlayerActions = PlayerActions(host.remaining, host::timer, host.quiet, host::unmute,
    site = { host.website() }, queue = { lower(); open("/queue", "Queue") },
    about = { now ->
        val id = site.track
        if (id != null) menu(Item(now.title, "track", "/track/$id", art = now.cover, creator = now.byline))
        else over.open {
            MenuRow("Sleep timer", icon = Icon.Moon) { sleepSheet(over, playerActions(raise, lower)) }
            MenuRow("See it on Spotify", icon = Icon.Out, line = false) { over.close(); host.website() }
        }
    })

/** Spotify's private session switch lives on its settings page, which is where this change is made. */
internal fun App.privacy(on: Boolean) = actions.press(SETTINGS, if (on) "Start private session" else "End private session")
