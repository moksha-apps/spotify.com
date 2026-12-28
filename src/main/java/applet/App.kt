package applet

import android.app.Activity
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** What the screens need from the activity. */
internal interface Host {
    val activity: Activity
    /** Spotify's own page has been shown at least once, so it can be left open for a person's own steps. */
    val visited: Boolean
    val quiet: Boolean
    /** When the sleep timer stops playback, such as "in 12 min", or nothing while it is off. */
    val stops: String
    val profiles: Int
    val profile: Int
    var appearance: Theme
    var textScale: Float
    /** How the library was last laid out. */
    var layout: String
    /** The person asked this applet to keep still, on top of Android's own setting. */
    var still: Boolean
    fun website(page: PlayerPage? = null, title: String = "Spotify")
    fun login()
    /** Stops playback after [minutes], at the [END] of what is playing, or never when 0. */
    fun timer(minutes: Int)
    /** Shows Spotify's page so that Android can ask about protected audio. Answers whether music then started. */
    fun permit(done: (Boolean) -> Unit)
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

    init {
        actions.queue = { open("/queue", "Queue") }
        player.said = over::say
    }
    /** How often the open tab was chosen again, which takes its list back to the top. */
    var risen by mutableIntStateOf(0); private set


    val member get() = site.account == Account.Member

    fun open(path: String, title: String = "", art: String = "", byline: String = "") {
        search.focused = false
        trail.open(Place(path, title, art, byline))
    }

    /** Opens a row, or plays it when it is something to hear. [from] is the list it sits in. */
    fun open(item: Item, from: String? = null) = when {
        item.path.isEmpty() -> Unit
        item.unavailable -> over.ask("“${item.title}” isn’t available", "Spotify doesn’t offer it here now. Another release of it may still play.",
            "Find another version", "Close") {
            trail.choose(Tab.Search)
            trail.root()
            search.submit(listOf(item.title, item.creator).filter { it.isNotBlank() }.joinToString(" "), SearchKind.Songs)
        }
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
        else risen++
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
                when (site.start(path, item)) {
                    Start.Playing -> Unit
                    Start.Silent -> permit = path to item
                    Start.Refused -> over.say("Spotify didn’t start it", "Open Spotify") { visit(item ?: path) }
                }
            } finally { starting = null }
        }
    }

    /** What waits for protected audio to be allowed, while the applet explains it. */
    var permit by mutableStateOf<Pair<String, String?>?>(null); private set

    fun refuse() {
        val (path, item) = permit ?: return
        permit = null
        over.say("Playback is off", "Turn on") { permit = path to item }
    }

    fun allow() {
        val (path, item) = permit ?: return
        permit = null
        host.permit { started ->
            if (!started) over.ask("This can’t play here",
                "Protected audio wasn’t allowed, or it isn’t working on this phone. Browsing, saving and playlists still work, and you can play on another device.",
                "Try again", "Pick a device", other = { deviceSheet(over, player, playerActions()) }) { play(path, item) }
        }
    }

    fun needAccount(title: String, note: String) = over.ask(title, note, "Log in", "Not now") { host.login() }

    fun visit(path: String, title: String = "Spotify") = host.website(pageFor(path), title)
}

private val destinations = setOf("/", "/search", "/collection", "/content-feed", "/recently-played", "/settings", "/concerts", "/queue")
internal fun pageFor(path: String): PlayerPage = if (path in destinations) PlayerPage.Destination(path) else PlayerPage.Entry(path)

internal val LocalApp = staticCompositionLocalOf<App> { error("No session") }

internal fun App.playerActions(raise: () -> Unit = {}, lower: () -> Unit = {}): PlayerActions = PlayerActions(host.stops, host::timer, host.quiet, host::unmute,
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
