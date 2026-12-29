package applet

import android.app.Activity
import android.os.Bundle
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** What the screens need from the activity. */
internal interface Host {
    val activity: Activity
    /** Spotify's own page has been shown at least once, so it can be left open for a person's own steps. */
    val visited: Boolean
    /** When the sleep timer stops playback, such as "in 12 min", or nothing while it is off. */
    val stops: String
    /** The sleep timer's choice, in minutes or [END], or 0 while it is off. */
    val sleep: Int
    /** The profiles that can be opened. */
    val profiles: List<Int>
    val profile: Int
    var appearance: Theme
    var textScale: Float
    /** How the library was last laid out. */
    var layout: String
    /** The person asked this applet to keep still, on top of Android's own setting. */
    var still: Boolean
    /** Play counts under an artist's songs. */
    var plays: Boolean
    fun website(page: PlayerPage? = null, title: String = "Spotify", detail: String = "")
    /** Opens [link] over the applet in a browser that shares nothing with Spotify's page. */
    fun outside(link: Outside)
    fun login()
    /** Stops playback after [minutes], at the [END] of what is playing, or never when 0. */
    fun timer(minutes: Int)
    /** Shows Spotify's page so that Android can ask about protected audio, until the person closes it. */
    fun permit(done: () -> Unit)
    /** Closes the applet completely and opens it again. */
    fun restart()
    fun switchTo(profile: Int)
    fun addProfile()
}

/** Something [owner] asked to hear. It waits for that account only, never for whoever comes next. */
internal class Wish(val owner: String, val path: String, val item: String?)

/** Everything the screens share. One is made for each open session. */
internal class App(
    val host: Host, val site: Site, val stage: Stage, val catalog: Catalog, val search: Search, val actions: Actions,
    val over: Overlay, val player: Player, val sound: Sound, private val scope: CoroutineScope,
) {
    val trail = Trail()
    /** Where on its screen each opened place was last pressed, so its cover can travel from there. */
    val touched = mutableStateMapOf<String, String>()
    /** What is being prepared for a playlist, and the settings chosen to change on Spotify. */
    var draft by mutableStateOf<Draft?>(null)
    val plans = mutableStateMapOf<String, String>()
    /** The cover being shown in full, with its title and artist. */
    var cover by mutableStateOf<Triple<String, String, String>?>(null)
    /** The page or row that was asked to play and has not started yet. */
    var starting by mutableStateOf<String?>(null); private set

    /** The list the last press started: its address, its name, and the songs its public page named. */
    private var from by mutableStateOf<Triple<String, String, Set<String>>?>(null)

    /** The person had Spotify's page in front, where anything else may have been started. */
    fun strayed() { from = null }

    /** The kind and name of the list [now] plays from. Spotify goes on past the end of a list, so only its own songs count. */
    fun source(now: TransportState): Pair<String, String>? {
        val (path, title, listed) = from ?: return null
        val item = (if (now.episode) "/episode/" else "/track/") + now.item
        if (item !in listed && site.page(path).rows.orEmpty().none { it.path == item }) return null
        val kind = path.removePrefix("/").substringBefore('/')
        return when (kind) { "show" -> "podcast"; "collection" -> "playlist"; else -> kind } to title
    }

    private fun list(path: String): Triple<String, String, Set<String>>? {
        val place = trail.top?.takeIf { it.path == path && !single(path) } ?: return null
        val title = place.title.ifBlank { site.page(path).rows?.firstOrNull()?.heading.orEmpty() }
        val songs = place.album?.tracks.orEmpty().map { "/track/" + it.id } + place.artist?.popular.orEmpty().map { "/track/" + it.id } +
            place.show?.episodes.orEmpty().map { "/episode/" + it.id }
        return if (title.isBlank()) null else Triple(path, title, songs.toSet())
    }

    /** How often the open tab was chosen again, which takes its list back to the top. */
    var risen by mutableIntStateOf(0); private set

    /** Whether Spotify's private session is on, once its settings page has said so. */
    var hidden by mutableStateOf<Boolean?>(null)

    init {
        actions.queue = { open("/queue", "Queue") }
        actions.elsewhere = ::elsewhere
        search.holder = { site.tenant }
        search.pass = { site.pass }
        search.honors = site::honors
        search.send = site::send
        search.anonymous = { site.anonymous }
        search.nobody = site::nobody
        search.place = { trail.tab to trail.top }
        site.adopted = { stranger ->
            search.adopt(stranger)
            if (stranger) {
                trail.places.forEach { it.forget() }
                plans.clear()
            }
        }
        site.needed = { trail.paths + listOfNotNull(actions.subject) }
        player.said = over::say
        player.resuming = ::resume
        sound.ended = { starting = null }
        sound.visible = { stage.visible }
        site.tell = over::say
        stage.spare = { lasting ->
            sure("Load Spotify’s page again?", "You had it open. Anything you left unfinished there is lost.", "Load it again", "Keep it", lasting)
        }
        site.left = { gone ->
            // A menu that sent the page to its own item keeps its place, and shows nothing until the proof is back.
            val menu = !gone && !site.checking && site.moving && actions.subject != null
            if (!menu) actions.forget()
            over.drop(sheet = !menu, all = gone)
            cover = null
            // What was prepared outlasts a visit to Spotify, since that visit is what it was prepared for. It stays
            // covered until the same account is proven again, and goes when another one is or nobody is.
            if (gone) { draft = null; plans.clear() }
            // Whoever comes next must not hear what the one before them asked for.
            // What already plays has its own proof on its own page, so moving through the lists costs it nothing.
            if (!gone && site.checking) search.halt()
            if (gone || site.checking) sound.stop() else if (!site.moving) sound.cancel()
            if (gone) {
                from = null
                permit = null
                hidden = null
                trail.clear()
                search.end()
            }
        }
    }

    /** The applet is out of sight. What it showed of the account is gone when it comes back, until a new proof. */
    fun sleep() {
        site.sleep()
        stage.apart()
        actions.forget()
        over.drop()
        cover = null
    }

    val member get() = site.account == Account.Member
    /** Somebody is signed in and nothing proves right now that it is still them. What they typed or chose stays covered. */
    val covered get() = member && site.owner == null

    fun open(path: String, title: String = "", art: String = "", byline: String = "") {
        search.focused = false
        trail.open(Place(path, title, art, byline, site.holder))
    }

    /** Opens a row, or plays it when it is something to hear. [from] is the list it sits in. */
    fun open(item: Item, from: String? = null) {
        if (trail.tab == Tab.Search && trail.stack.isEmpty() && item.path.isNotEmpty() && !item.unavailable) search.keep(item)
        go(item, from)
    }

    private fun go(item: Item, from: String?) = when {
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

    /** Asks, and waits for the answer. Closing the question is a no. */
    private suspend fun sure(title: String, note: String, yes: String, no: String, lasting: Boolean = false): Boolean {
        var agreed = false
        over.ask(title, note, yes, no, lasting = lasting) { agreed = true }
        val question = over.question
        try { snapshotFlow { over.question !== question }.first { it } }
        finally { if (over.question === question) over.answer() }
        return agreed
    }

    fun loading(path: String) = starting == path
    fun sounding(path: String) = player.sounding && site.track != null && path == "/track/" + site.track

    fun play(path: String, item: String? = null) {
        if (loading(item ?: path) || (sounding(item ?: path) && !sound.pending)) return player.pause()
        if (!PLAYABLE) return over.say(OFF)
        if (!member) return needAccount("Log in to listen", "Spotify plays for people with an account, and a free one is enough. You can still look around.")
        begin(Wish(site.holder ?: return, path, item))
    }

    /** One song or episode, and not a list of them. */
    private fun single(path: String) = path.startsWith("/track/") || path.startsWith("/episode/")

    private fun due(wish: Wish) = site.holder == wish.owner

    private var away = false

    /** Nothing starts, and nothing is heard, once the applet is no longer in front. */
    fun leave() { away = true; search.away(); sound.stop() }

    fun returned() { away = false }

    /** Sound needs a browser that can also turn it off, and the person's word when they had muted it. */
    private fun ready(owner: String, again: () -> Unit): Boolean {
        if (away || site.holder != owner) return false
        if (!PLAYABLE) { over.say(OFF); return false }
        if (!sound.able) {
            over.ask("This browser can’t play here", "It can’t keep Spotify’s page silent, so nothing starts from this applet. Choose Android System WebView in Moksha Settings.",
                "Open Spotify", "Close") { host.website() }
            return false
        }
        if (sound.chosen) {
            over.ask("This applet is muted", "You turned its sound off. Playing turns it back on.", "Turn on and play", "Keep muted") {
                if (site.holder == owner) { sound.choose(false); again() }
            }
            return false
        }
        return true
    }

    /** What was asked for last and didn't start, for the player to say. */
    private var stuck by mutableStateOf<Wish?>(null)

    /** "song" or "episode" when one of those didn't start, and nothing for a whole list. */
    val missed get() = stuck?.let { val path = it.item ?: it.path; if (path.startsWith("/track/")) "song" else if (path.startsWith("/episode/")) "episode" else "" }.orEmpty()

    /** Asks again for what didn't start, while the same account is here. */
    val again: (() -> Unit)? get() = stuck?.takeIf { PLAYABLE && due(it) && !sound.pending }?.let { { begin(it) } }

    private fun begin(wish: Wish) {
        if (!ready(wish.owner) { begin(wish) }) return
        stuck = null
        val (path, item) = wish.path to wish.item
        from = null
        val list = list(path)
        sound.play((item ?: path).takeIf(::single)?.substringAfterLast('/'), { !away && due(wish) }) { press, clean ->
            val end = stage.start(path, item, wish.owner, press, clean)
            if (press.live) { finish(end, wish); if (end == Start.Playing) from = list }
            end == Start.Playing || end == Start.Alone
        }
        if (sound.pending) starting = item ?: path
    }

    /** Goes on with the song that is paused. When an earlier press may still be on its way, the song starts anew. */
    private fun resume(state: TransportState) {
        val owner = site.holder ?: return
        val wish = Wish(owner, (if (state.episode) "/episode/" else "/track/") + state.item, null)
        if (!ready(owner) { resume(state) }) return
        stuck = null
        sound.play(state.item, { !away && due(wish) }) { press, clean ->
            if (!clean) from = null
            val end = if (clean) stage.resume(state, owner, press) else stage.start(wish.path, null, owner, press, false)
            if (press.live) finish(end, wish)
            end == Start.Playing || end == Start.Alone
        }
    }

    private fun finish(end: Start, wish: Wish) {
        starting = null
        stuck = wish.takeIf { end != Start.Playing && end != Start.Alone && end != Start.Ask }
        when (end) {
            Start.Playing -> silences = 0
            Start.Alone -> over.say("Only this one plays. Spotify hasn’t loaded its place in the list.")
            Start.Ask -> permit = wish
            Start.Other -> over.say("Spotify started something else, so its sound stayed off", "Open Spotify") { host.website() }
            Start.Silent -> silent(wish)
            Start.Unproven -> if (!site.clash) over.say("Spotify hasn’t confirmed your account for playing yet", "Try again") { begin(wish) }
            Start.Refused -> over.say("Spotify didn’t start it", "Open Spotify") { visit(wish.item ?: wish.path) }
            Start.Loud -> over.say("Spotify’s player isn’t ready, so the sound stayed off", "Try again") { begin(wish) }
        }
    }

    /** How often a press was taken and nothing sounded, since something last played. */
    private var silences = 0

    /** Spotify took the press and nothing sounded. Nothing here can tell what Android was told, so it says only that. */
    private fun silent(wish: Wish) {
        val devices = { deviceSheet(over, player, playerActions()) }
        if (stage.heard) over.say("Spotify didn’t start it", "Open Spotify") { visit(wish.item ?: wish.path) }
        else if (silences++ == 0) over.ask("Nothing played",
            "Android may not have allowed protected audio, or it may not work on this phone. Your lists still work. Loading Spotify’s page again lets Android ask again.",
            "Load it again", "Pick a device", other = devices) {
            scope.launch {
                if (!due(wish) || away) return@launch
                val loaded = stage.alone { stage.load("/") || stage.replaced }
                if (due(wish) && !away) { if (loaded) permit = wish else over.say("Spotify isn’t ready yet. Try again.") }
            }
        }
        else over.ask("Still nothing played", "Restarting this applet is the last thing to try here. You stay logged in.",
            "Restart", "Pick a device", other = devices) { host.restart() }
    }

    /** What waits for protected audio to be allowed, while the applet explains it. */
    var permit by mutableStateOf<Wish?>(null); private set

    fun refuse() {
        val wish = permit ?: return
        permit = null
        off(wish)
    }

    private fun off(wish: Wish) = over.say("Playback is off", "Turn on") { if (PLAYABLE && due(wish)) permit = wish }

    fun allow() {
        val wish = permit ?: return
        permit = null
        if (!PLAYABLE || !due(wish)) return
        host.permit { scope.launch {
            // The person had Spotify's page in front, where the account can change.
            snapshotFlow { site.checking }.first { !it }
            if (!due(wish)) over.say("The account changed. Press play again.")
            // Nothing here can tell what the person answered, so only another press starts anything.
            else over.say("Back from Spotify. Press play to start.", "Play") { begin(wish) }
        } }
    }

    fun needAccount(title: String, note: String) = over.ask(title, note, "Log in", "Not now") { host.login() }

    fun visit(path: String, title: String = "Spotify", detail: String = "") = host.website(pageFor(path), title, detail)

    /** The name of the signed-in person, or their username until their profile has been read. */
    val account get() = site.profile.takeIf { it.startsWith("/user/") }?.let { path ->
        site.page(path).rows?.firstOrNull()?.heading?.ifBlank { null } ?: path.substringAfterLast('/')
    }.orEmpty()

    /** What to look at on Spotify's page before anything is changed there. */
    fun check(item: String) = if (account.isEmpty()) "Check your account and “$item” first" else "Check it’s $account and “$item” first"

    /** Whether this playlist belongs to the person, as far as the lists read here can tell. */
    fun owns(path: String?) = member && path?.startsWith("/playlist/") == true && site.owner != null &&
        (site.page("/collection").rows.orEmpty().any { it.path == path && it.owned } ||
            actions.of(path).any { it.label == "Make public" || it.label == "Make private" })
}

/** What pressing play says while [PLAYABLE] is false. */
private const val OFF = "Playing is off in this version, so nothing was started"

private val destinations = setOf("/", "/search", "/collection", "/content-feed", "/recently-played", "/settings", "/concerts", "/queue")
internal fun pageFor(path: String): PlayerPage = if (path in destinations) PlayerPage.Destination(path) else PlayerPage.Entry(path)

internal val LocalApp = staticCompositionLocalOf<App> { error("No session") }

internal fun App.playerActions(raise: () -> Unit = {}, lower: () -> Unit = {}): PlayerActions = PlayerActions(host.stops, host::timer, PLAYABLE && sound.chosen && sound.silent, { sound.choose(false) },
    site = { host.website() }, queue = { lower(); open("/queue", "Queue") }, again = again, missed = missed, from = ::source, sleep = host.sleep,
    notes = { now -> lower(); open("/episode/${now.item}", now.title) },
    about = { now ->
        // The song drawn under the finger, whatever has started since. One without an address has no menu of its own.
        val kind = if (now.episode) "episode" else "track"
        if (now.item.isNotEmpty() && player.owned) menu(Item(now.title, kind, "/$kind/${now.item}", art = now.cover, creator = now.byline))
        else over.open {
            MenuRow("Sleep timer", icon = Icon.Moon) { sleepSheet(over, playerActions(raise, lower)) }
            MenuRow("See it on Spotify", icon = Icon.Out, line = false) { over.close(); host.website() }
        }
    })

/** Spotify's private session switch lives on its settings page, which is where this change is made. */
internal fun App.privacy(on: Boolean) = actions.press(SETTINGS, if (on) "Start private session" else "End private session", "Settings")
