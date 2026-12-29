package applet

import android.app.Activity
import android.os.Bundle
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/**
 * How the visit for Android's question ended. Asked: something lay over the page for a while, which says
 * nothing about the answer. Closed: the person left before that. Missing: nothing ever came.
 */
internal enum class Permit { Asked, Closed, Missing }

/** What the screens need from the activity. */
internal interface Host {
    val activity: Activity
    /** Spotify's own page has been shown at least once, so it can be left open for a person's own steps. */
    val visited: Boolean
    val quiet: Boolean
    /** The applet is back in front and still making sure that nothing plays before sound returns. */
    val settling: Boolean
    /** When the sleep timer stops playback, such as "in 12 min", or nothing while it is off. */
    val stops: String
    /** The profiles that can be opened. */
    val profiles: List<Int>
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
    /** Shows Spotify's page so that Android can ask about protected audio. */
    fun permit(done: (Permit) -> Unit)
    /** Closes the applet completely and opens it again. */
    fun restart()
    fun mute()
    fun unmute()
    fun switchTo(profile: Int)
    fun addProfile()
}

/** Something [owner] asked to hear. It waits for that account only, never for whoever comes next. */
internal class Wish(val owner: String, val path: String, val item: String?)

/** Everything the screens share. One is made for each open session. */
internal class App(
    val host: Host, val site: Site, val stage: Stage, val catalog: Catalog, val search: Search, val actions: Actions,
    val over: Overlay, val player: Player, private val scope: CoroutineScope,
) {
    val trail = Trail()
    /** Where on its screen each opened place was last pressed, so its cover can travel from there. */
    val touched = mutableStateMapOf<String, String>()
    /** The cover being shown in full, with its title and artist. */
    /** What is being prepared for a playlist, and the settings chosen to change on Spotify. */
    var draft by mutableStateOf<Draft?>(null)
    val plans = mutableStateMapOf<String, String>()
    var cover by mutableStateOf<Triple<String, String, String>?>(null)
    /** The page or row that was asked to play and has not started yet. */
    var starting by mutableStateOf<String?>(null); private set
    private var start: Job? = null

    /** How often the open tab was chosen again, which takes its list back to the top. */
    var risen by mutableIntStateOf(0); private set

    /** Whether Spotify's private session is on, once its settings page has said so. */
    var hidden by mutableStateOf<Boolean?>(null)

    init {
        actions.queue = { open("/queue", "Queue") }
        actions.elsewhere = ::elsewhere
        actions.prepare = ::prepareName
        site.needed = { trail.paths + listOfNotNull(actions.subject) }
        player.said = over::say
        player.pausing = { halt().also { if (it) stage.hold() } }
        player.resuming = stage::release
        site.left = { gone ->
            // A menu that sent the page to its own item keeps its place, and shows nothing until the proof is back.
            if (gone || site.checking || !site.moving || actions.subject == null) actions.forget()
            over.answer()
            over.hush()
            cover = null
            // A search moves Spotify's page too, and must not cost what was picked for it. It stays covered until the proof is back.
            if (gone || site.checking || !site.moving) { draft = null; plans.clear() }
            // Whoever comes next must not hear what the one before them asked for.
            if ((gone || site.checking) && halt()) stage.hold()
            if (gone) {
                permit = null
                hidden = null
                trail.clear()
                search.clear()
                search.forget()
            }
        }
    }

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

    /** Where the person was, as addresses only, for when Android ends the applet in the background. */
    private var kept: Bundle? = null

    fun keep() = kept ?: Bundle().apply {
        putString("tab", trail.tab.name)
        putStringArray("places", trail.stack.map { it.path }.filter { it != EDIT && it != ADD }.toTypedArray())
        putString("owner", site.holder)
    }

    /** Public pages come back at once. The rest waits for the same account, and gives way to anything opened since. */
    fun restore(from: Bundle) {
        val tab = Tab.entries.firstOrNull { it.name == from.getString("tab") } ?: return
        val places = from.getStringArray("places").orEmpty().map { Place(it, shared[it].orEmpty()) }
        trail.choose(tab)
        if (places.all { it.public }) return places.forEach(trail::open)
        kept = from
        scope.launch {
            try {
                snapshotFlow { site.account != Account.Checking || trail.tab != tab || trail.stack.isNotEmpty() }.first { it }
                if (trail.tab == tab && trail.stack.isEmpty() && member && site.holder == from.getString("owner")) places.forEach(trail::open)
            } finally { kept = null }
        }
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
    fun sounding(path: String) = player.sounding && site.track != null && path == "/track/" + site.track

    fun play(path: String, item: String? = null) {
        if (!member) return needAccount("Log in to listen", "Spotify plays music for signed-in listeners. You can still look around.")
        if (loading(item ?: path) || sounding(item ?: path)) return player.send("Pause")
        begin(Wish(site.holder ?: return, path, item))
    }

    private fun due(wish: Wish) = site.holder == wish.owner

    private var away = false
    /** One count for everything that ends a start: pausing, leaving, the timer, headphones and another account. */
    private var turn = 0

    /** Ends whatever was asked to play. True when its press may already be on its way to Spotify. */
    fun halt(): Boolean {
        turn++
        val pressing = start?.isActive == true && stage.pressed
        start?.cancel()
        start = null
        starting = null
        return pressing
    }

    /** Nothing starts once the applet is out of sight. */
    fun leave() { away = true }

    fun returned() { away = false }

    private fun begin(wish: Wish) {
        if (away || !due(wish)) return
        val (path, item) = wish.path to wish.item
        halt()
        stage.release()
        val mine = turn
        val live = { mine == turn && !away && due(wish) }
        starting = item ?: path
        start = scope.launch {
            try {
                snapshotFlow { host.settling }.first { !it }
                val end = if (live()) stage.start(path, item, wish.owner, live) else return@launch
                if (live()) when (end) {
                    Start.Playing -> Unit
                    Start.Alone -> over.say("Only this one plays. Spotify hasn’t loaded its place in the list.")
                    Start.Ask -> if (due(wish)) permit = wish
                    Start.Other -> over.say("Spotify is playing something else", "Open Spotify") { host.website() }
                    Start.Silent -> if (due(wish)) silent(wish)
                    Start.Unproven -> if (!site.clash && due(wish)) over.say("Spotify hasn’t confirmed your account for playing yet", "Try again") { begin(wish) }
                    Start.Refused -> if (due(wish)) over.say("Spotify didn’t start it", "Open Spotify") { visit(item ?: path) }
                }
            } finally { if (mine == turn) starting = null }
        }
    }

    /** Spotify took the press and nothing sounded. What helps depends on whether Android asked. */
    private fun silent(wish: Wish) {
        val (path, item) = wish.path to wish.item
        val devices = { deviceSheet(over, player, playerActions()) }
        when {
            stage.heard -> over.say("Spotify didn’t start it", "Open Spotify") { visit(item ?: path) }
            stage.answers > 0 -> over.ask("Nothing played",
                "Protected audio wasn’t allowed, or it isn’t working on this phone. Your lists still work. Asking again reloads Spotify’s page.",
                "Ask again", "Pick a device", other = devices) {
                scope.launch {
                    if (!due(wish)) return@launch
                    val mine = turn
                    val loaded = stage.load("/")
                    if (due(wish) && mine == turn && !away) { if (loaded) permit = wish else over.say("Spotify isn’t ready yet. Try again.") }
                }
            }
            else -> over.ask("Android didn’t ask", "Without its answer nothing can play here. Only restarting this applet brings the question back. You stay logged in.",
                "Restart", "Pick a device", other = devices) { host.restart() }
        }
    }

    /** What waits for protected audio to be allowed, while the applet explains it. */
    var permit by mutableStateOf<Wish?>(null); private set

    fun refuse() {
        val wish = permit ?: return
        permit = null
        off(wish)
    }

    private fun off(wish: Wish) = over.say("Playback is off", "Turn on") { if (due(wish)) permit = wish }

    fun allow() {
        val wish = permit ?: return
        permit = null
        if (!due(wish)) return
        host.permit { answer -> scope.launch {
            // The person had Spotify's page in front, where the account can change.
            snapshotFlow { site.checking }.first { !it }
            if (!due(wish)) over.say("The account changed. Press play again.")
            // Nothing here can tell what the person answered, so only another press starts anything.
            else when (answer) {
                Permit.Closed -> off(wish)
                Permit.Asked -> over.say("Back from Spotify. Press play to start.", "Play") { begin(wish) }
                Permit.Missing -> over.say("Android didn’t ask this time. Press play to try.", "Play") { begin(wish) }
            }
        } }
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
internal fun App.privacy(on: Boolean) = actions.press(SETTINGS, if (on) "Start private session" else "End private session", "Settings")
