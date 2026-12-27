package applet

import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

internal sealed class PlayerPage(val path: String) {
    class Song(id: String) : PlayerPage("/track/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Release(id: String) : PlayerPage("/album/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Search(val term: String, val keepPlayer: Boolean = false) : PlayerPage("/search/album/" + Uri.encode(term.also {
        require(it.isNotBlank() && it != "." && it != ".." && it.length <= 90)
    }))
}

private enum class Stage(val label: String) {
    Opening("Opening search…"),
    Connecting("Waiting for Spotify…"),
    Page("Loading the search page…"),
    Layout("Waiting for Spotify search…"),
    Field("Waiting for the search field…"),
    Input("Checking the search term…"),
    Disabled("Spotify disabled playback in the search window."),
    Unavailable("Spotify reported a problem loading search."),
    Rows("Waiting for album results…"),
}

private data class Hit(val id: String, val title: String, val byline: String, val art: String)

internal class Browse(private val session: Session, private val host: FrameLayout, private val scope: CoroutineScope) {
    private var remount = false
    private var interrupted = false
    private var mounted = false
    private var started = false
    private var request: Job? = null
    private var retirement: Job? = null
    private var confirmOpen by mutableStateOf(false)

    private fun retire() {
        if (retirement?.isActive == true || !mounted) return
        retirement = scope.launch {
            try {
                if (session.unmount("browse")) {
                    remount = false
                    mounted = false
                    started = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed detach leaves the old context as the only mount candidate.
            }
        }
    }

    private val spec = Query("browse", "results", emptyMap(), "memory", listOf("payload"), "memory")

    private suspend fun observe() = session.observe(spec, Bounds(0, 1), { json ->
        Bindings.Row_results(json).field_payload.takeIf { it.isNotEmpty() }?.let(::JSONObject)
    })

    private suspend fun mount() {
        retirement?.join()
        check(!remount || !mounted)
        if (started) return
        if (!mounted) {
            session.mount("browse", host, View(host.context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
            }, android.graphics.Color.BLACK) { }
            mounted = true
        }
        // mount starts its own navigation. Wait for that document before replacing it.
        val ready = withTimeoutOrNull(12_000) {
            observe().use { sub ->
                sub.states.first { state ->
                    if (state is FeedState.Failed || state is FeedState.Closed) error("Browse unavailable")
                    (state as? FeedState.Rows)?.takeUnless { it.cached }
                        ?.items?.firstOrNull()?.value?.optBoolean("ready") == true
                }
            }
        }
        check(ready != null)
        started = true
    }
    private var query by mutableStateOf("")
    private var detail by mutableStateOf<Hit?>(null)
    private var album by mutableStateOf<Album?>(null)
    private var hits by mutableStateOf(emptyList<Hit>())
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var progress by mutableStateOf(Stage.Opening)
    private var scroll = LazyListState()
    private var filter = AlbumViewState()

    private fun parseHits(data: JSONObject): List<Hit> {
        val rows = data.getJSONArray("hits")
        require(rows.length() in 1..30)
        return List(rows.length()) { index ->
            val item = rows.getJSONObject(index)
            val id = item.getString("id")
            require(id.matches(Regex("[A-Za-z0-9]{22}")))
            Hit(id, item.getString("title"), item.getString("byline"), item.optString("art"))
        }
    }

    private var fallbackTerm: String? = null

    fun playerOpened(page: PlayerPage?) {
        if (failed) request?.cancel()
        fallbackTerm = (page as? PlayerPage.Search)?.term
    }

    // Only the explicit search handoff can read back the player's visible results.
    fun playerClosed() {
        val term = fallbackTerm ?: return
        fallbackTerm = null
        if (!failed || detail != null || query.trim() != term) return
        request?.cancel()
        request = scope.launch {
            try {
                val returned = Query("main", "returnedAlbums", emptyMap(), "memory", listOf("payload"), "memory")
                val snapshot = withTimeoutOrNull(4_000) {
                    session.observe(returned, Bounds(0, 1), { json ->
                        val raw = Bindings.Row_returnedAlbums(json).field_payload
                        if (raw.isBlank()) null else JSONObject(raw)
                    }).use { feed ->
                        feed.states.first { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value
                            data != null && data.optString("term") == term && data.has("hits")
                        }
                    }
                } ?: return@launch
                ensureActive()
                val data = (snapshot as? FeedState.Rows)?.items?.firstOrNull()?.value ?: return@launch
                if (failed && detail == null && query.trim() == term) {
                    hits = parseHits(data)
                    scroll = LazyListState()
                    failed = false
                    confirmOpen = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Leave Retry available when Spotify has already navigated away.
            }
        }
    }

    fun stop() {
        if (failed) request?.cancel()
        if (!loading) return
        request?.cancel()
        interrupted = true
        remount = true
    }

    fun resume() {
        if (!interrupted) return
        interrupted = false
        load(detail)
    }

    fun requireSignIn() {
        fallbackTerm = null
        request?.cancel()
        interrupted = false
        failed = true
        loading = false
        remount = true
        scope.launch {
            try {
                session.showWebsite("browse", false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Closing the site may race its own dismissal.
            }
            retire()
        }
    }

    fun back(): Boolean {
        fallbackTerm = null
        interrupted = false
        if (confirmOpen) {
            confirmOpen = false
            return true
        }
        request?.cancel()
        loading = false
        failed = false
        if (detail == null) {
            retire()
            return false
        }
        detail = null
        album = null
        return true
    }

    private fun load(hit: Hit? = null) {
        val term = query.trim()
        if (hit == null && (term.isEmpty() || term == "." || term == "..")) return
        request?.cancel()
        fallbackTerm = null
        if (remount) retire()
        failed = false
        confirmOpen = false
        progress = Stage.Opening
        loading = true
        detail = hit
        album = null
        if (hit == null) {
            hits = emptyList()
            scroll = LazyListState()
        } else filter = AlbumViewState()
        request = scope.launch {
            try {
                mount()
                progress = Stage.Connecting
                val path = if (hit == null) PlayerPage.Search(term).path else PlayerPage.Release(hit.id).path
                if (!session.loadPath("browse", path)) {
                    retire()
                    mount()
                    check(session.loadPath("browse", path))
                }
                coroutineScope {
                    val deadline = launch {
                        delay(25_000)
                        error("No verified result")
                    }
                    observe().use { sub ->
                        sub.states.collect { state ->
                            ensureActive()
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@collect
                            if (hit == null) {
                                if (data.optString("term") != term) return@collect
                                if (data.has("notice")) {
                                    progress = if (data.optString("notice") == "disabled") Stage.Disabled else Stage.Unavailable
                                    error("Search notice")
                                }
                                if (data.has("pending")) {
                                    progress = when (data.getString("pending")) {
                                        "page" -> Stage.Page
                                        "layout" -> Stage.Layout
                                        "field" -> Stage.Field
                                        "input" -> Stage.Input
                                        else -> Stage.Rows
                                    }
                                    return@collect
                                }
                                hits = parseHits(data)
                                confirmOpen = false
                            } else {
                                if (data.optString("id") != hit.id || data.optString("title") != hit.title) return@collect
                                album = parseAlbum(data)
                            }
                            deadline.cancel()
                            loading = false
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                remount = true
                failed = true
            } finally {
                if (isActive) loading = false
            }
        }
    }

    @Composable fun Screen(exit: () -> Unit, message: String?, visited: Boolean, player: (PlayerPage?) -> Unit) {
        val focus = LocalFocusManager.current
        val green = Color(0xff50e79a)
        val quiet = Color(0xffb7c1bb)
        val current = detail
        fun search() {
            focus.clearFocus(force = true)
            if (loading) return
            if (hits.isNotEmpty() && !failed) {
                scroll.requestScrollToItem(0)
                return
            }
            load()
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding()
            .imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(if (current != null) "Results" else "Back", exit)
                Spacer(Modifier.weight(1f))
                Action("Player") { focus.clearFocus(force = true); player(null) }
            }
            message?.let { BasicText(it, style = TextStyle(quiet, 15.sp)) }
            if (current != null && album != null && !failed) {
                if (!visited) {
                    BasicText("Open Spotify first to check playback, then return here to load the album.",
                        style = TextStyle(quiet, 15.sp))
                    Action("Open Spotify player") { focus.clearFocus(force = true); player(null) }
                } else if (confirmOpen) {
                    BasicText("Opening this album reloads Spotify and can stop playback.", style = TextStyle(quiet, 15.sp))
                    Row {
                        Action("Cancel") { confirmOpen = false }
                        Action("Open album") {
                            confirmOpen = false
                            player(PlayerPage.Release(current.id))
                        }
                    }
                } else Action("Open album in player") {
                    focus.clearFocus(force = true)
                    confirmOpen = true
                }
            }
            if (current == null) {
                BasicText("Search albums", Modifier.semantics { heading() }.padding(vertical = 14.dp),
                    TextStyle(Color.White, 30.sp, FontWeight.Bold))
                Row(Modifier.fillMaxWidth().background(Color(0xff252c29), RoundedCornerShape(16.dp)),
                    verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(query, { next ->
                        if (next != query) {
                            request?.cancel()
                            loading = false
                            failed = false
                            hits = emptyList()
                            confirmOpen = false
                            fallbackTerm = null
                            query = next.take(90)
                        }
                    }, Modifier.weight(1f).semantics { contentDescription = "Album or artist" }
                        .padding(14.dp), singleLine = true, textStyle = TextStyle(Color.White, 16.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        cursorBrush = SolidColor(green), decorationBox = { field ->
                            Box {
                                if (query.isEmpty()) BasicText("Album or artist", style = TextStyle(quiet, 16.sp))
                                field()
                            }
                        })
                    Action("Search", ::search)
                }
            }
            Spacer(Modifier.height(14.dp))
            if (visited && current == null && (failed || (loading && progress != Stage.Opening)) && query.trim() !in setOf("", ".", "..")) {
                if (confirmOpen) {
                    BasicText("Opening search in Spotify reloads the player and can stop playback.",
                        style = TextStyle(quiet, 15.sp))
                    Row {
                        Action("Cancel") { confirmOpen = false }
                        Action("Open search") {
                            confirmOpen = false
                            request?.cancel()
                            interrupted = false
                            remount = true
                            loading = false
                            failed = true
                            retire()
                            player(PlayerPage.Search(query.trim()))
                        }
                    }
                } else Action(if (progress == Stage.Disabled) "Reload player with search" else "Search in Spotify") {
                    focus.clearFocus(force = true)
                    confirmOpen = true
                }
            }
            when {
                loading -> BasicText(progress.label, style = TextStyle(quiet, 16.sp))
                failed -> {
                    val reason = when {
                        current != null -> "Spotify didn't confirm this album."
                        progress == Stage.Disabled || progress == Stage.Unavailable -> progress.label
                        hits.isNotEmpty() -> "Spotify stopped updating these results."
                        progress == Stage.Rows -> "Spotify opened the search but didn't return album results."
                        else -> "Spotify didn't confirm this search."
                    }
                    BasicText(reason, style = TextStyle(quiet, 16.sp))
                    Action("Retry") { focus.clearFocus(force = true); load(current) }
                    if (visited && current == null && progress == Stage.Disabled && !confirmOpen &&
                        query.trim() !in setOf("", ".", "..")) {
                        BasicText("To keep your player open, search for the same words in Spotify, select Albums, then come back.",
                            style = TextStyle(quiet, 15.sp))
                        Action("Search without reloading") {
                            focus.clearFocus(force = true)
                            retire()
                            player(PlayerPage.Search(query.trim(), keepPlayer = true))
                        }
                    }
                }
                current != null -> album?.let { AlbumDetails(it, filter, visited, player, Modifier.weight(1f)) }
                else -> LazyColumn(state = scroll, modifier = Modifier.weight(1f)) {
                    items(hits, key = { it.id }) { hit ->
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { load(hit) }
                            .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(hit.art, 56.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(hit.title, style = TextStyle(Color.White, 17.sp, FontWeight.Medium))
                                BasicText(hit.byline, Modifier.padding(top = 4.dp), TextStyle(quiet, 14.sp))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Action(text: String, run: () -> Unit) {
        Box(Modifier.clickable(role = Role.Button, onClick = run).heightIn(min = 48.dp)
            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            BasicText(text, style = TextStyle(Color(0xff50e79a), 16.sp, FontWeight.Bold))
        }
    }
}
