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

private val stages = mapOf(
    "page" to "Loading the search page…",
    "layout" to "Waiting for Spotify search…",
    "field" to "Waiting for the search field…",
    "input" to "Checking the search term…",
    "route" to "Looking for Spotify’s Songs tab…",
    "mixed" to "Checking separate track lists…",
    "layoutRows" to "Looking for grouped titles…",
    "list" to "Looking for the results list…",
    "titles" to "Checking for new titles…",
    "category" to "Checking the result type…",
)

/** Search runs on the public page, so typing never reaches the player. Terms stay in memory. */
internal class Search(private val session: Session, private val catalog: Catalog, private val scope: CoroutineScope) {
    var query by mutableStateOf(""); private set
    var kind by mutableStateOf(SearchKind.All); private set
    var focused by mutableStateOf(false)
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
    var status by mutableStateOf(""); private set
    /** Spotify's other layout may answer when this one is slow. */
    var alternative by mutableStateOf(false); private set
    var checking by mutableStateOf(false); private set
    var missed by mutableStateOf(false); private set
    var available by mutableStateOf(emptyList<SearchKind>()); private set
    var scroll by mutableStateOf(LazyListState()); private set
    private var suggesting = false
    private var interrupted = false
    private var visited: String? = null
    private var returning: Job? = null

    private val term get() = query.trim()
    private val searchable get() = term.isNotEmpty() && term != "." && term != ".."

    fun type(value: String) {
        query = value.take(90)
        if (suggesting || term != asked) drop()
        if (suggest && term.length >= 3) run(suggestions = true)
    }

    fun clear() { type(""); asked = "" }

    fun choose(next: SearchKind) {
        if (kind == next) return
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
        catalog.release()
        suggesting = false
        asked = ""
        hits = emptyList()
        loading = false
        failed = false
        none = false
    }

    fun retry(mobile: Boolean = false) = run(mobile = mobile)

    private fun run(suggestions: Boolean = false, mobile: Boolean = false) {
        if (!searchable) return
        val wanted = term
        val desktop = !mobile && (catalog.steady() || kind !in listOf(SearchKind.Albums, SearchKind.Songs))
        clearReturn()
        interrupted = false
        catalog.replace({
            if (suggestions) delay(600)
            val slow = if (desktop && !suggestions) launch { delay(4000); alternative = loading } else null
            catalog.mount(desktop)
            status = "Waiting for Spotify…"
            val page = PlayerPage.Search(wanted, kind)
            catalog.load(if (desktop) page.desktopPath else if (mobile) page.mobilePath else page.path, desktop)
            read(wanted, slow)
        }, { failed = true }) { loading = false }
        suggesting = suggestions
        asked = wanted
        hits = emptyList()
        scroll = LazyListState()
        status = "Opening search…"
        failed = false
        none = false
        alternative = false
        loading = true
    }

    private suspend fun read(wanted: String, slow: Job?): Nothing = coroutineScope {
        var notice: Job? = null
        val deadline = launch { delay(15_000); error("No verified result") }
        catalog.observe().use { feed ->
            feed.states.collect { state ->
                ensureActive()
                if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                val data = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value ?: return@collect
                if (!accepts(data, wanted)) return@collect
                if (data.has("notice")) {
                    if (loading && notice == null) {
                        status = if (data.optString("notice") == "disabled") "Spotify turned off playback in the search window."
                            else "Spotify reported a problem loading search."
                        notice = launch { delay(4000); error("Persistent Spotify notice") }
                    }
                    return@collect
                }
                notice?.cancel()
                notice = null
                if (data.has("pending")) {
                    status = stages[data.getString("pending")] ?: "Waiting for search results…"
                    return@collect
                }
                none = data.optBoolean("empty")
                val rows = if (none) emptyList() else parse(data)
                if (!none && rows.isEmpty()) {
                    status = stages.getValue("category")
                    return@collect
                }
                hits = rows
                slow?.cancel()
                alternative = false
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

    /** Leaving the app ends a search in progress. It runs again on return. */
    fun stop() {
        forget()
        returning?.cancel()
        checking = false
        if (loading) {
            catalog.release()
            loading = false
            interrupted = !suggesting
            if (suggesting) drop()
        }
    }

    fun resume() { if (interrupted) run() }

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

    /** Opens the search on Spotify's own page. An acknowledgement alone cannot prove which results loaded. */
    suspend fun open(page: PlayerPage.Search, stage: Stage): Boolean {
        if (page.keepPlayer) return true
        withTimeoutOrNull(2200) { stage.alone { stage.slide(page.path) } }
        val found = withTimeoutOrNull(1400) {
            observeReturned().use { feed ->
                feed.states.first { state ->
                    if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                    val row = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value
                    row != null && accepts(row, page.term) && (row.has("hits") || row.optBoolean("matched"))
                }
            }
            true
        } == true
        if (term != page.term || kind != page.kind) error("Search changed")
        return found || stage.alone { stage.load(page.mobilePath) }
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
