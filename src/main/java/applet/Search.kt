package applet

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

/** Search runs on the public page, so typing never reaches the player. Terms stay in memory. */
internal class Search(private val session: Session, private val catalog: Catalog, private val scope: CoroutineScope) {
    var query by mutableStateOf(""); private set
    var kind by mutableStateOf(SearchKind.All); private set
    var focused by mutableStateOf(false)
    /** Opened by a choice that leads to typing, so the field takes the keyboard itself. */
    var eager by mutableStateOf(false)
    var recent by mutableStateOf(emptyList<String>()); private set
    /** What was opened from the results, newest first. */
    var opened by mutableStateOf(emptyList<Item>()); private set
    var suggest by mutableStateOf(false)
    /** The term the shown results belong to. */
    var asked by mutableStateOf(""); private set
    var hits by mutableStateOf(emptyList<Hit>()); private set
    var loading by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var none by mutableStateOf(false); private set
    var checking by mutableStateOf(false); private set
    var missed by mutableStateOf(false); private set
    var available by mutableStateOf(emptyList<SearchKind>()); private set
    var scroll by mutableStateOf(LazyListState()); private set
    private var suggesting = false
    /** The last search used the desktop layout. */
    private var wide = false
    /** The proof it was asked under ended, or the person left, before there was an answer. Nothing goes out again by itself. */
    var halted by mutableStateOf(false); private set
    /** The request whose answer the screen waits for. An older one that ends late changes nothing. */
    private var current: Any? = null
    private var visited: String? = null
    private var returning: Job? = null
    /** Who is signed in, also while that is being checked again. */
    var holder: () -> String? = { null }
    /** The proof that holds right now, and whether one still does. */
    var pass: () -> Pass? = { null }
    var honors: suspend (Pass, Boolean) -> Boolean = { _, _ -> false }
    /** The one way words leave: to the page that plays when true, else to the one that searches. That page checks whose they are. */
    var send: suspend (Pass, String, Boolean, suspend () -> Boolean) -> Boolean? = { _, _, _, _ -> false }
    /** Spotify said that nobody is signed in. Only then may what is typed go out before it is submitted. */
    var anonymous: () -> Boolean = { false }
    /** The page itself says so right now. Every suggestion asks that anew before it goes out, and once more in the step that takes it. */
    var nobody: suspend (Boolean) -> Boolean = { false }

    /** Where the person is. */
    var place: () -> Any? = { null }
    /** Goes up with every edit, choice, submit and leave. The same words typed again are another search. */
    private var turn by mutableIntStateOf(0)

    private val term get() = query.trim()
    private val searchable get() = term.isNotEmpty() && term != "." && term != ".."

    fun type(value: String) {
        if (value.take(90) != query) turn++
        query = value.take(90)
        if (suggesting || term != asked) drop()
        if (suggest && anonymous() && term.length >= 3) run(suggestions = true)
    }

    fun clear() { turn++; type(""); asked = "" }

    /** The account is gone, and with it everything it looked for. */
    fun end() {
        suggest = false
        clearReturn()
        clear()
        forget()
    }

    /** An account was proven where none was. What somebody else may have typed goes, and the rest is this person's now. */
    fun adopt(stranger: Boolean) {
        if (stranger) return end()
        suggest = false
        if (suggesting) drop()
    }

    fun choose(next: SearchKind) {
        if (kind == next) return
        turn++
        kind = next
        if (asked.isNotEmpty()) submit()
    }

    fun submit(text: String = query, only: SearchKind = kind) {
        query = text.take(90)
        kind = only
        if (!searchable) return
        recent = (listOf(term) + recent.filter { !it.equals(term, true) }).take(10)
        focused = false
        run()
    }

    fun forget(item: String? = null) {
        if (item == null) opened = emptyList()
        recent = if (item == null) emptyList() else recent - item
    }

    fun keep(item: Item) { opened = (listOf(item.copy(section = "", queueGroup = "")) + opened.filter { it.path != item.path }).take(12) }

    fun drop(item: Item) { opened = opened.filter { it.path != item.path } }

    private fun drop() {
        current = null
        catalog.release()
        suggesting = false
        halted = false
        asked = ""
        hits = emptyList()
        loading = false
        failed = false
        none = false
    }

    /** Spotify's other layout may answer when the first one did not. */
    fun retry() = run(mobile = failed && wide)

    private fun run(suggestions: Boolean = false, mobile: Boolean = false) {
        if (!searchable) return
        turn++
        val wanted = term
        val desktop = !mobile && (catalog.steady() || kind !in listOf(SearchKind.Albums, SearchKind.Songs))
        clearReturn()
        val by = holder()
        val first = pass()
        val mine = Any()
        current = mine
        suggesting = suggestions
        asked = wanted
        hits = emptyList()
        scroll = LazyListState()
        failed = false
        halted = false
        none = false
        wide = desktop
        loading = true
        catalog.replace({
            if (suggestions) delay(600)
            val own = first ?: proof(by)
            val page = PlayerPage.Search(wanted, kind)
            val path = if (desktop) page.desktopPath else if (mobile) page.mobilePath else page.path
            catalog.again(path)
            catalog.mount(desktop)
            // A new page needs a moment before it can say whose it is.
            withTimeoutOrNull(if (suggestions) 5_000 else 8_000) {
                while (pass()?.let { it.owner == own.owner && it.seal == own.seal } == true && !(if (suggestions) nobody(false) else honors(own, false))) delay(200)
            }
            val sent = catalog.once(path, { over(own) }) { send(own, it, false) { current === mine && (!suggestions || suggest && nobody(true)) } }
            if (sent == false) { halted = true; error("Not sent") }
            // The page may have gone and lost its proof on the way. Its results count once the same person is back.
            if (sent == null) check(withTimeoutOrNull(20_000) { snapshotFlow { pass() }.filterNotNull().first() }?.owner == own.owner) { "Not proven" }
            read(wanted)
            // Nobody asked for a suggestion, so one that may not go out any more just ends.
        }, { if (current === mine) { if (suggestions) drop() else failed = true } }, { cut(mine) }) { if (current === mine) loading = false }
    }

    /**
     * A search asked for while no proof held waits for the first one, and never goes out under another. Somebody
     * who was signed in has to be named again. Before the applet knows anybody, the first answer decides.
     */
    private suspend fun proof(by: String?): Pass =
        checkNotNull(withTimeoutOrNull(45_000) { snapshotFlow { pass() }.filterNotNull().first() }?.takeIf { by == null || it.owner == by }) { "Not proven" }

    /** Ends when [own] no longer holds. */
    private suspend fun over(own: Pass) { snapshotFlow { pass() }.first { it == null || it.owner != own.owner || it.seal != own.seal } }

    /** Something else took the page, or a new one took its place, before the answer came. */
    private fun cut(request: Any) {
        if (current !== request || !loading) return
        if (suggesting) return drop()
        loading = false
        failed = true
        halted = true
    }

    private suspend fun read(wanted: String): Nothing = coroutineScope {
        var notice: Job? = null
        val deadline = launch { delay(15_000); error("No verified result") }
        catalog.observe().use { feed ->
            feed.states.collect { state ->
                ensureActive()
                if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                val data = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value ?: return@collect
                if (!accepts(data, wanted)) return@collect
                if (data.has("notice")) {
                    if (loading && notice == null) notice = launch { delay(4000); error("Persistent Spotify notice") }
                    return@collect
                }
                notice?.cancel()
                notice = null
                if (data.has("pending")) return@collect
                none = data.optBoolean("empty")
                val rows = if (none) emptyList() else parse(data)
                if (!none && rows.isEmpty()) return@collect
                hits = rows
                deadline.cancel()
                loading = false
            }
        }
    }

    private fun parse(data: JSONObject): List<Hit> {
        val rows = data.getJSONArray("hits")
        require(rows.length() in 1..72)
        return List(rows.length()) { index ->
            val item = rows.getJSONObject(index)
            val id = item.getString("id")
            val type = item.optString("kind").ifBlank {
                // Only the older single-category reader omits the row type.
                data.getString("kind").also { require(it == "track" || it == "album") }
            }
            require(type in listOf("track", "album", "artist", "playlist", "show", "episode", "genre", "user", "author"))
            val pattern = when (type) {
                "user" -> "[A-Za-z0-9_.-]{1,80}"
                "genre" -> "[A-Za-z0-9_-]{1,80}"
                else -> "[A-Za-z0-9]{22}"
            }
            require(id.matches(Regex(pattern)) && id != "." && id != "..")
            Hit(id, item.getString("title"), item.getString("byline"), item.optString("art"), type)
        }.filter { kind.acceptsRow(it.type, it.byline) }.distinctBy { it.path }
    }

    private fun accepts(data: JSONObject, term: String): Boolean {
        if (normalized(data.optString("term")) != normalized(term)) return false
        val filters = data.optJSONArray("filters")
        val shows = filters != null && (0 until filters.length()).any { filters.optString(it) == SearchKind.Shows.path }
        return kind.acceptsPage(data.optString("kind"), shows)
    }

    /** Leaving the app ends a search in progress. Coming back offers it again, and only the person sends it. */
    fun stop() {
        away()
        forget()
        returning?.cancel()
        checking = false
        halt()
    }

    /** The applet is no longer in front, so nothing that was asked for before moves Spotify's page after this. */
    fun away() { turn++ }

    /** Ends a search that still waits for its answer and keeps the words. */
    fun halt() {
        if (!loading) return
        if (suggesting) return drop()
        catalog.release()
        loading = false
        failed = true
        halted = true
    }

    fun requireSignIn() {
        if (loading) { loading = false; failed = true }
    }

    private val returned = Query("main", "returnedAlbums", emptyMap(), "memory", listOf("payload"), "memory")

    private suspend fun observeReturned() = session.observe(returned, Bounds(0, 1), { json ->
        Bindings.Row_returnedAlbums(json).field_payload.takeIf { it.isNotBlank() }?.let(::JSONObject)
    })

    private fun clearReturn() {
        returning?.cancel()
        visited = null
        available = emptyList()
        checking = false
        missed = false
    }

    /** One press that asks for [page] on the page that plays. It ends with the words, the place and the screen it came from. */
    inner class Visit(val page: PlayerPage.Search) {
        private val mine = turn
        private val from = place()
        val own = pass()
        val live get() = turn == mine && place() == from && term == page.term && kind == page.kind
    }

    /**
     * Opens Spotify's own search and gives the address it stands at, or null when [visit] is over or nothing opened.
     * Where the results already stand on a page that names the member, that page simply opens. Otherwise somebody
     * signed in types the words there. A guest's go along when that page itself says so in the step that takes them.
     */
    suspend fun open(visit: Visit, stage: Stage): String? = stage.alone {
        val own = visit.own
        val named = own?.owner
        if (own != null && stage.settled) {
            if (named == null) { if (visit.live && stage.depart(visit.page.path) { send(own, visit.page.path, true) { visit.live } }) return@alone visit.page.path }
            else {
                for (path in with(visit.page) { setOf(path, mobilePath, desktopPath) }) if (visit.live && stage.confirms(path, named)) return@alone path
                if (stage.slide(BLANK) { visit.live }) return@alone BLANK
            }
        }
        if (stage.load(BLANK) { visit.live }) stage.at else BLANK.takeIf { stage.replaced }
    }

    fun siteOpened() {
        forget()
        val term = asked.takeIf { failed }
        clearReturn()
        visited = term
    }

    /** Reads the results the person found on Spotify's page. It changes nothing there. */
    fun siteClosed() {
        val wanted = visited ?: return
        if (!failed || term != wanted) return clearReturn()
        checking = true
        returning = scope.launch {
            try {
                val rows = withTimeoutOrNull(7000) {
                    observeReturned().use { feed ->
                        feed.states.map { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value ?: return@map null
                            if (!accepts(data, wanted)) { available = emptyList(); return@map null }
                            data.optJSONArray("filters")?.let { keys ->
                                val types = List(keys.length()) { keys.optString(it) }
                                available = SearchKind.entries.filter { it.path in types }
                            }
                            if (data.optBoolean("empty")) emptyList()
                            else if (data.has("hits")) parse(data).takeIf { it.isNotEmpty() } else null
                        }.filterNotNull().first()
                    }
                }
                if (rows != null && failed && term == wanted) {
                    hits = rows
                    none = rows.isEmpty()
                    scroll = LazyListState()
                    failed = false
                    visited = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the term, so another read needs no reload.
            } finally {
                if (isActive) { checking = false; missed = failed }
            }
        }
    }
}

/** Spotify's search page without any words. */
internal const val BLANK = "/search"
