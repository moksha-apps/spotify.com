package applet

import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import computer.nirvana.moksha.runtime.SiteOptions
import computer.nirvana.moksha.runtime.DesktopPage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

internal sealed class PlayerPage(val path: String) {
    class Destination(path: String) : PlayerPage(path.also {
        require(it in setOf("/", "/search", "/collection", "/content-feed", "/recently-played", "/settings", "/concerts"))
    })
    class Entry(path: String) : PlayerPage(path.also { require(collectionPath.matches(it)) })
    class Chapter(id: String, seconds: Int) : PlayerPage("/episode/" +
        id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) } + "?t=" + seconds.also { require(it in 0..86399) })
    class Artist(id: String) : PlayerPage("/artist/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Song(id: String) : PlayerPage("/track/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Release(id: String) : PlayerPage("/album/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Profile(id: String) : PlayerPage("/user/" + id.also {
        require(it.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && it != "." && it != "..")
    })
    class Search(val term: String, val kind: SearchKind, val keepPlayer: Boolean = false) : PlayerPage("/search/" + (if (kind == SearchKind.All || kind.mixedFallback) "" else kind.path + "/") + Uri.encode(term.also {
        require(it.isNotBlank() && it != "." && it != ".." && it.length <= 90)
    })) {
        val mobilePath = "/search/" + (if (kind.mixedFallback) "all" else kind.path) + "/" + Uri.encode(term)
        val desktopPath = "/search/" + Uri.encode(term) + if (kind.desktop.isEmpty()) "" else "/" + kind.desktop
    }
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
    Route("Looking for Spotify’s Songs tab…"),
    Mixed("Checking separate track lists…"),
    LayoutRows("Looking for grouped titles…"),
    ListLayout("Looking for the results list…"),
    Titles("Checking for new titles…"),
    Category("Checking the result type…"),
    Rows("Waiting for search results…"),
}

private data class Hit(val id: String, val title: String, val byline: String, val art: String, val type: String = "album") {
    val group get() = when (type) {
        "show" -> if (byline == "Audiobook") "Books" else "Shows"
        "track" -> "Songs"
        "user" -> "Profiles"
        else -> type.replaceFirstChar { it.uppercase() } + "s"
    }
}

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

    private var desktopLayout = false
    private suspend fun mount(desktop: Boolean = false) {
        retirement?.join()
        if (mounted && desktopLayout != desktop) {
            retire()
            retirement?.join()
            check(!mounted)
        }
        check(!remount || !mounted)
        if (started) return
        if (!mounted) {
            session.mount("browse", host, View(host.context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
            }, android.graphics.Color.BLACK, if (desktop) SiteOptions(desktop = DesktopPage()) else SiteOptions()) { }
            desktopLayout = desktop
            mounted = true
        }
        // mount starts its own navigation. Wait for that document before replacing it.
        val ready = withTimeoutOrNull(12_000) {
            observe().use { sub ->
                sub.states.first { state ->
                    if (state is FeedState.Failed || state is FeedState.Closed) error("Browse unavailable")
                    // A restored search can already contain a term. It is ready for
                    // navigation, but the next read must still match the new query.
                    val row = (state as? FeedState.Rows)?.takeUnless { it.cached }
                        ?.items?.firstOrNull()?.value
                    row != null && (row.optBoolean("ready") || (row.has("term") && row.has("kind")))
                }
            }
        }
        check(ready != null)
        remount = false
        started = true
    }
    private var kind by mutableStateOf(SearchKind.All)
    private var category by mutableStateOf("All")
    private var recent by mutableStateOf(emptyList<String>())
    fun forgetRecent() { recent = emptyList() }
    private var query by mutableStateOf("")
    private var live by mutableStateOf(false)
    private var suggesting by mutableStateOf(false)
    private var noResults by mutableStateOf(false)

    private fun stopSuggestions() {
        if (!suggesting) return
        request?.cancel()
        suggesting = false
        hits = emptyList()
        loading = false
        failed = false
        noResults = false
    }

    private fun scheduleSuggestions() {
        stopSuggestions()
        if (!live || query.trim().length < 3) return
        load(suggestions = true)
    }
    private var detail by mutableStateOf<Hit?>(null)
    private var album by mutableStateOf<Album?>(null)
    private var hits by mutableStateOf(emptyList<Hit>())
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var progress by mutableStateOf(Stage.Opening)
    private var offerMobile by mutableStateOf(false)
    private var scroll = LazyListState()
    private var filter = AlbumViewState()

    private data class Episode(val id: String, val title: String)
    private data class Show(
        val name: String, val episodes: List<Episode>, val description: String, val rating: String,
        val book: BookPage? = null,
    )
    private data class BookOrigin(val path: String, val show: Show, val filter: String, val scroll: LazyListState)
    private val bookOrigins = ArrayDeque<BookOrigin>()
    private var expectBook by mutableStateOf(false)
    private var showScroll = LazyListState()
    private var showOrder by mutableStateOf("Site order")
    private var showFilter by mutableStateOf("")
    private data class Cue(val seconds: Int, val label: String)
    private data class Notes(val summary: String, val meta: String, val chapters: List<Cue>, val transcript: List<Cue>)

    private fun cues(data: JSONObject, name: String): List<Cue> {
        val rows = data.getJSONArray(name)
        require(rows.length() <= if (name == "chapters") 100 else 48)
        var previous = -1
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val seconds = row.getInt("seconds")
            val label = row.getString("title")
            require(seconds > previous && seconds < 86400 && label.isNotBlank() && label.length <= 160)
            previous = seconds
            Cue(seconds, label)
        }
    }
    private var episode by mutableStateOf<Episode?>(null)
    private var notes by mutableStateOf<Notes?>(null)

    private fun readEpisode(data: JSONObject, target: Episode): Notes? {
        if (data.optString("episodeId") != target.id ||
            normalized(data.optString("title")).take(160) != normalized(target.title).take(160)) return null
        val meta = listOf(data.optString("date"), data.optString("duration"))
            .filter { it.isNotBlank() }.joinToString(" · ")
        return Notes(data.optString("description"), meta, cues(data, "chapters"), cues(data, "transcript"))
    }

    @OptIn(FlowPreview::class)
    private fun openEpisode(target: Episode) {
        request?.cancel()
        clearReturn()
        episode = target
        notes = null
        failed = false
        loading = true
        if (remount) retire()
        request = scope.launch {
            try {
                mount(showPath != null && showDesktop)
                check(session.loadPath("browse", PlayerPage.Entry("/episode/" + target.id).path))
                notes = withTimeout(15_000) {
                    observe().use { feed ->
                        feed.states.map { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Episode unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@map null
                            readEpisode(data, target)
                        }.distinctUntilChanged().debounce { if (it?.summary.isNullOrBlank()) 2000L else 700L }
                            .filterNotNull().first()
                    }
                }
            } catch (_: TimeoutCancellationException) {
                failed = true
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

    @Composable private fun EpisodeDetails(target: Episode, exit: () -> Unit, player: (PlayerPage?) -> Unit) {
        val info = notes
        var cue by remember(target) { mutableStateOf<Cue?>(null) }
        var query by remember(target) { mutableStateOf("") }
        val matches = remember(info, query) {
            info?.transcript.orEmpty().filter { it.label.contains(query.trim(), ignoreCase = true) }
        }
        cue?.let { selected ->
            ConfirmVisit(selected.label, "Opening this timestamp in Spotify may stop playback. Check the start time there.",
                { cue = null }) { player(PlayerPage.Chapter(target.id, selected.seconds)) }
        }
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            item {
                Action("Back", exit)
                Title(target.title)
                ShareLink("episode", target.id, target.title)
                if (loading) Note("Checking episode details…")
                else if (failed || info == null) {
                    Note("Spotify didn’t confirm this episode. Retry or check availability in Spotify.")
                    Link("Retry") { openEpisode(target) }
                } else {
                    if (info.meta.isNotBlank()) Note(info.meta)
                    if (info.summary.isNotBlank()) Note(info.summary)
                    if (info.transcript.isEmpty() || info.chapters.isEmpty()) {
                        Note("If Spotify offers Transcript or Chapters, select the tab there and return to read its timestamped links.")
                    }
                }
                Note("Opening Spotify can stop playback.")
                if (returnStatus.isNotBlank()) Note(returnStatus)
                Action("Open episode in Spotify") { player(PlayerPage.Entry("/episode/" + target.id)) }
                if (!info?.chapters.isNullOrEmpty()) Title("Chapters", size = 20)
            }
            items(info?.chapters.orEmpty(), key = { "chapter:" + it.seconds }) { row ->
                CueLink(row) { cue = row }
            }
            if (!info?.transcript.isNullOrEmpty()) {
                item {
                    Title("Transcript", size = 20)
                    FilterField(query, "Find in loaded transcript") { query = it }
                    Note(if (matches.isEmpty()) "No matches in the loaded lines."
                        else "Showing " + matches.size + " of " + info.transcript.size + " loaded lines. Open Spotify for the full transcript.")
                }
                items(matches, key = { "line:" + it.seconds }) { row ->
                    CueLink(row) { cue = row }
                }
            }
        }
    }

    @Composable private fun CueLink(row: Cue, choose: () -> Unit) {
        val timestamp = "%d:%02d".format(row.seconds / 60, row.seconds % 60)
        Link(timestamp + "  " + row.label, choose)
    }

    private var showDesktop = false
    private var alternateLayout by mutableStateOf(false)
    private var showStatus by mutableStateOf("")
    private var showLink by mutableStateOf(false)
    private var showPath by mutableStateOf<String?>(null)
    private var show by mutableStateOf<Show?>(null)

    @OptIn(FlowPreview::class)
    private fun openShow(path: String, desktop: Boolean = false, book: Boolean = false) {
        val author = path.startsWith("/author/")
        require((path.startsWith("/show/") || author) && collectionPath.matches(path))
        expectBook = book || author
        request?.cancel()
        clearReturn()
        showLink = false
        showDesktop = desktop
        alternateLayout = false
        showStatus = ""
        if (path != showPath) {
            showOrder = "Site order"
            showFilter = ""
            showScroll = LazyListState()
        }
        showPath = path
        show = null
        failed = false
        loading = true
        if (remount) retire()
        request = scope.launch {
            try {
                mount(desktop)
                check(session.loadPath("browse", path))
                show = withTimeoutOrNull(15_000) {
                    observe().use { feed ->
                        feed.states.map { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Show unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@map null
                            val listing = data.optJSONObject("book")
                            if (listing != null && listing.optString("path") == path) {
                                val page = readBook(listing, author)
                                return@map Show(page.title, emptyList(), "", "", page)
                            }
                            if (expectBook || data.optString("showId") != path.substringAfterLast('/')) return@map null
                            val stage = data.optString("pending")
                            // Only offer another layout for a verified show with unreadable rows.
                            alternateLayout = !desktop && stage in setOf("card", "mixed", "plain", "links", "otherList", "unscoped", "section")
                            showStatus = when (stage) {
                                "notice" -> "Spotify reported a problem opening this show."
                                "address" -> "Spotify didn’t confirm the show address."
                                "heading" -> "No unique show title appeared."
                                "otherList" -> "Spotify showed a list outside the show header."
                                "unscoped" -> "Episode links appeared outside a verified list."
                                "section" -> "The episode heading had no separate list."
                                "layout" -> "This page didn’t show an episode section."
                                "plain" -> "Episode links had no identifiable title."
                                "card" -> "Spotify grouped episode details without a title heading."
                                "mixed" -> "Spotify combined episode titles with other details."
                                "links" -> "The list contained no linked episodes."
                                else -> ""
                            }
                            if (showStatus.isNotEmpty()) return@map null
                            val rows = data.getJSONArray("episodes")
                            require(rows.length() in 1..30)
                            Show(data.getString("title"), List(rows.length()) { i ->
                                val row = rows.getJSONObject(i)
                                val key = row.getString("id")
                                require(key.matches(Regex("[A-Za-z0-9]{22}")))
                                Episode(key, row.getString("title"))
                            }.distinctBy { it.id }, data.optString("description"), data.optString("rating"))
                        }.distinctUntilChanged().debounce { result ->
                            if (result?.book?.rows?.isEmpty() == true) 2400L else 800L
                        }.filterNotNull().first()
                    }
                }
                if (show == null) failed = true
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

    @Composable private fun Podcast(exit: () -> Unit, player: (PlayerPage?) -> Unit, visited: Boolean) {
        val path = showPath
        val result = show
        if (path != null && (expectBook || result?.book != null)) {
            Books(path, result?.book, loading, showScroll, showFilter, { showFilter = it }, { link ->
                if (result != null) {
                    if (bookOrigins.size == 6) bookOrigins.removeFirst()
                    bookOrigins.addLast(BookOrigin(path, result, showFilter, showScroll))
                    openShow(link.path, book = true)
                }
            }, exit, { openShow(path, desktop = true, book = true) }, player, returnStatus)
            return
        }
        val quiet = colors.muted
        var input by remember { mutableStateOf("") }
        val order = showOrder
        val filter = showFilter
        var about by remember(path) { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        val key = Regex("""https://open\.spotify\.com(?:/intl-[a-z-]+)?(/(?:show|author)/[A-Za-z0-9]{22})/?(?:[?#]\S*)?""")
            .matchEntire(input.trim())?.groupValues?.get(1)
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
            Action("Back", exit)
            Text(result?.name ?: if (path == null) "Podcast, audiobook or author" else "Show details", Modifier.semantics { heading() },
                TextStyle(colors.ink, 24.sp, FontWeight.Bold), maxLines = 2)
            if (path == null || result != null) {
                val label = if (path == null) "Paste a show or author link" else "Filter loaded episodes"
                BasicTextField(if (path == null) input else filter, {
                    if (path == null) input = it.take(512) else showFilter = it.take(90)
                }, Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics { contentDescription = label }
                    .background(colors.tile, RoundedCornerShape(16.dp)).padding(14.dp),
                    singleLine = true, textStyle = TextStyle(colors.ink, 16.sp),
                    cursorBrush = SolidColor(colors.ink), decorationBox = { field ->
                        Box {
                            if (if (path == null) input.isEmpty() else filter.isEmpty())
                                Text(label, style = TextStyle(quiet, 16.sp))
                            field()
                        }
                    })
            }
            if (path == null) {
                Text("Use a show or author link from Share on Spotify. The applet ignores tracking parameters.",
                    style = TextStyle(quiet, 16.sp))
                if (key != null) Action("Load details") {
                    focus.clearFocus(force = true)
                    input = ""
                    openShow(key)
                }
                return@Column
            }
            if (loading) Text("Looking for episodes…", style = TextStyle(quiet, 16.sp))
            else if (result == null) {
                Text(showStatus.ifEmpty { "Spotify didn’t show a verified episode list." }, style = TextStyle(quiet, 16.sp))
                Row {
                    Action("Retry") { openShow(path, showDesktop) }
                    if (alternateLayout) Action("Try desktop list") { openShow(path, desktop = true) }
                }
            }
            if (!loading) {
                if (result != null && result.rating.isNotBlank()) Note("Rating · " + result.rating)
                if (result != null && result.description.isNotBlank()) {
                    Link("About this show") { about = true }
                    if (about) androidx.compose.ui.window.Dialog(onDismissRequest = { about = false }) {
                        Column(Modifier.background(colors.bar, colors.shape).verticalScroll(rememberScrollState()).padding(20.dp)) {
                            Title(result.name)
                            Note(result.description)
                            Action("Close") { about = false }
                        }
                    }
                }
                if (visited) Text("Opening the show can stop playback.", style = TextStyle(quiet, 15.sp))
                Action(if (visited) "View show in Spotify" else "Open Spotify player") {
                    focus.clearFocus(force = true)
                    player(if (visited) PlayerPage.Entry(path) else null)
                }
            }
            if (result != null) {
                Choices(listOf("Site order", "Reverse", "Name"), order) { showOrder = it }
                val rows = remember(result, filter, order) {
                    val filtered = result.episodes.filter { it.title.contains(filter.trim(), ignoreCase = true) }
                    when (order) {
                        "Name" -> filtered.sortedBy { it.title.lowercase() }
                        "Reverse" -> filtered.reversed()
                        else -> filtered
                    }
                }
                Text(rows.size.toString() + " of " + result.episodes.size + " loaded episodes",
                    style = TextStyle(quiet, 15.sp))
                LazyColumn(Modifier.weight(1f), state = showScroll) {
                    items(rows, key = { it.id }) { episode ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).clickable(role = Role.Button) {
                                focus.clearFocus(force = true)
                                openEpisode(episode)
                            }.heightIn(min = 60.dp).padding(vertical = 10.dp, horizontal = 6.dp)) {
                                Text(episode.title, style = TextStyle(colors.ink, 17.sp))
                            }
                            ShareLink("episode", episode.id, episode.title)
                        }
                    }
                }
            }
        }
    }

    private var artistStatus by mutableStateOf("")
    private var artist by mutableStateOf<Credit?>(null)
    private data class Discography(
        val albums: List<Hit>, val popular: List<Track>, val bio: String,
        val appearances: List<Credit>, val related: List<Credit>
    ) {
        val empty get() = albums.isEmpty() && popular.isEmpty() && appearances.isEmpty() && related.isEmpty() && bio.isBlank()
    }
    private var releases by mutableStateOf<Discography?>(null)
    private var artistScroll = LazyListState()
    private data class Origin(val hit: Hit?, val album: Album?, val view: AlbumViewState, val credit: Credit, val releases: Discography, val scroll: LazyListState, val related: Boolean = false)
    private val origins = ArrayDeque<Origin>()

    @OptIn(FlowPreview::class)
    private fun openArtist(credit: Credit) {
        request?.cancel()
        clearReturn()
        confirmOpen = false
        artistScroll = LazyListState()
        artist = credit
        artistStatus = ""
        releases = null
        failed = false
        loading = true
        if (remount) retire()
        request = scope.launch {
            try {
                mount()
                check(session.loadPath("browse", PlayerPage.Artist(credit.id).path))
                withTimeoutOrNull(18_000) {
                    observe().use { sub ->
                        sub.states.map { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Artist unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@map null
                            if (data.optString("artistId") != credit.id) return@map null
                            artistStatus = when (data.optString("pending")) {
                                "address" -> "Spotify didn’t confirm the artist address."
                                "heading" -> "Spotify didn’t show a unique artist heading."
                                "notice" -> "Spotify reported a problem in the browse window."
                                else -> if (normalized(data.optString("name")) != normalized(credit.name))
                                    "The artist name didn’t match this credit." else ""
                            }
                            if (artistStatus.isNotEmpty()) {
                                releases = null
                                return@map null
                            }
                            val entries = data.getJSONArray("releases")
                            require(entries.length() <= 24)
                            val albums = List(entries.length()) { index ->
                                val item = entries.getJSONObject(index)
                                val id = item.getString("id")
                                require(id.matches(Regex("[A-Za-z0-9]{22}")))
                                Hit(id, item.getString("title"), credit.name, item.optString("art"))
                            }.distinctBy { it.id }
                            val tracks = data.getJSONArray("popular")
                            require(tracks.length() <= 10)
                            fun links(key: String): List<Credit> {
                                val rows = data.getJSONArray(key)
                                require(rows.length() <= 8)
                                return List(rows.length()) { index ->
                                    val row = rows.getJSONObject(index)
                                    val id = row.getString("id")
                                    require(id.matches(Regex("[A-Za-z0-9]{22}")))
                                    Credit(id, row.getString("title"))
                                }.distinctBy { it.id }
                            }
                            Discography(albums, List(tracks.length()) { index ->
                                val item = tracks.getJSONObject(index)
                                val id = item.getString("id")
                                require(id.matches(Regex("[A-Za-z0-9]{22}")))
                                Track(id, "", item.getString("title"), "", emptyList())
                            }.distinctBy { it.id }, data.optString("bio"), links("appearances"), links("related"))
                        }.distinctUntilChanged().debounce { result ->
                            // Give an empty but verified heading longer to populate.
                            if (result != null && result.albums.isEmpty()) 3000L else 800L
                        }.filterNotNull().first().let { releases = it }
                    }
                }
                if (releases == null) failed = true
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

    @Composable private fun ArtistDetails(credit: Credit, message: String?, exit: () -> Unit, visited: Boolean, player: (PlayerPage?) -> Unit) {
        val quiet = colors.muted
        val catalogue = releases
        var selection by remember(credit, catalogue) { mutableStateOf<Track?>(null) }
        selection?.let { track ->
            TrackPrompt(track, visited, { selection = null }, false, {}) {
                selection = null
                player(if (visited) PlayerPage.Song(track.id) else null)
            }
        }
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp), state = artistScroll) {
            item {
                Action(if (detail != null && origins.lastOrNull()?.related != true) "Back to album" else "Back", exit)
                message?.let { Text(it, style = TextStyle(quiet, 15.sp)) }
                Text(credit.name, Modifier.semantics { heading() }, TextStyle(colors.ink, 26.sp, FontWeight.Bold))
                val label = when {
                    loading -> "Checking public releases…"
                    failed -> artistStatus.ifEmpty { "Spotify couldn’t confirm this artist." }
                    catalogue == null || catalogue.empty -> "No linked music visible here."
                    else -> "From Spotify’s public artist page."
                }
                Text(label, Modifier.padding(vertical = 14.dp), TextStyle(quiet, 16.sp))
                if (!loading) Action(if (catalogue == null || catalogue.empty) "Retry" else "Refresh artist") { openArtist(credit) }
                ShareLink("artist", credit.id, credit.name)
            }
            if (catalogue != null) {
                fun rememberArtist(related: Boolean) {
                    if (origins.size == 6) origins.removeFirst()
                    origins.addLast(Origin(detail, album, filter, credit, catalogue, artistScroll, related))
                    artist = null
                }
                if (catalogue.popular.isNotEmpty()) item {
                    Text("Popular", Modifier.semantics { heading() }.padding(vertical = 12.dp),
                        TextStyle(colors.ink, 20.sp, FontWeight.Bold))
                }
                items(catalogue.popular, key = { "track-" + it.id }) { song ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).clickable(role = Role.Button) { selection = song }
                            .heightIn(min = 56.dp), contentAlignment = Alignment.CenterStart) {
                            Text(song.name, Modifier.padding(end = 10.dp), TextStyle(colors.ink, 17.sp))
                        }
                        ShareLink("track", song.id, song.name)
                    }
                }
                if (catalogue.albums.isNotEmpty()) item {
                    Text("Releases", Modifier.semantics { heading() }.padding(vertical = 12.dp),
                        TextStyle(colors.ink, 20.sp, FontWeight.Bold))
                }
                items(catalogue.albums, key = { it.id }) { hit ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        rememberArtist(false)
                        load(hit)
                    }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(hit.art, 48.dp)
                        Text(hit.title, Modifier.padding(start = 12.dp), TextStyle(colors.ink, 17.sp))
                    }
                }
                if (catalogue.appearances.isNotEmpty()) item { Title("Appears on", size = 20) }
                items(catalogue.appearances, key = { "appearance-" + it.id }) { entry ->
                    Link(entry.name) {
                        rememberArtist(false)
                        load(Hit(entry.id, entry.name, "", ""))
                    }
                }
                if (catalogue.bio.isNotBlank()) item {
                    Title("About", size = 20)
                    Note(catalogue.bio)
                }
                if (catalogue.related.isNotEmpty()) item { Title("Similar artists", size = 20) }
                items(catalogue.related, key = { "artist-" + it.id }) { entry ->
                    Link(entry.name) {
                        rememberArtist(true)
                        openArtist(entry)
                    }
                }
            }
            if (visited) item {
                Text("Opening the full artist page can stop playback.", Modifier.padding(top = 16.dp), TextStyle(quiet, 15.sp))
                Action("View in Spotify") { player(PlayerPage.Artist(credit.id)) }
            }
        }
    }

    private fun parseHits(data: JSONObject): List<Hit> {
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
        }.filter { kind.acceptsRow(it.type, it.byline) }
    }

    private var fallbackTerm: String? = null
    private var recognized by mutableStateOf(false)
    private var available by mutableStateOf(emptyList<SearchKind>())
    private val returned = Query("main", "returnedAlbums", emptyMap(), "memory", listOf("payload"), "memory")

    private fun accepts(data: JSONObject, term: String): Boolean {
        if (normalized(data.optString("term")) != normalized(term)) return false
        val filters = data.optJSONArray("filters")
        val shows = filters != null && (0 until filters.length()).any { filters.optString(it) == SearchKind.Shows.path }
        return kind.acceptsPage(data.optString("kind"), shows)
    }

    private fun rememberFilters(data: JSONObject) {
        val keys = data.optJSONArray("filters") ?: return
        if (keys.length() == 0) return
        recognized = true
        val types = List(keys.length()) { keys.optString(it) }
        available = SearchKind.entries.filter { it.path in types }
    }

    private suspend fun observePlayer() = session.observe(returned, Bounds(0, 1), { json ->
        Bindings.Row_returnedAlbums(json).field_payload.takeIf { it.isNotBlank() }?.let(::JSONObject)
    })

    // A navigation acknowledgement alone cannot prove which results loaded.
    suspend fun openSearch(page: PlayerPage.Search) {
        if (page.keepPlayer) return
        withTimeoutOrNull(2200) { session.openPath("main", page.path) }
        val found = withTimeoutOrNull(1400) {
            observePlayer().use { feed ->
                feed.states.first { state ->
                    if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                    val row = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value
                    row != null && accepts(row, page.term) && (row.has("hits") || row.optBoolean("matched"))
                }
            }
            true
        } == true
        if (query.trim() != page.term || kind != page.kind) error("Search changed")
        if (!found) check(session.loadPath("main", page.mobilePath))
    }
    private var checkingReturn by mutableStateOf(false)
    private var returnMissed by mutableStateOf(false)

    private fun normalized(term: String) = term.trim().replace(Regex("\\s+"), " ").lowercase()

    private var detailVisit: String? = null
    private var returnStatus by mutableStateOf("")

    // Read the tab the listener opened in the player. Do not switch tabs,
    // expand a list or follow any links on the listener's behalf.
    private fun refreshDetails(path: String) {
        val target = episode
        val book = show?.book
        val episodeVisit = target != null && path == "/episode/" + target.id
        if (!episodeVisit && (showPath != path || book == null)) return
        request?.cancel()
        returnStatus = "Checking the open Spotify page…"
        request = scope.launch {
            val query = Query("main", "returnedDetails", emptyMap(), "memory", listOf("payload"), "memory")
            val missing = if (episodeVisit) "No new timestamped links confirmed." else "No additional links confirmed."
            try {
                val refreshed = withTimeoutOrNull(5000) {
                    session.observe(query, Bounds(0, 1), { json ->
                        Bindings.Row_returnedDetails(json).field_payload.takeIf { it.isNotBlank() }?.let(::JSONObject)
                    }).use { feed ->
                        feed.states.first { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Page unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@first false
                            ensureActive()
                            if (episodeVisit && episode == target) {
                                val next = readEpisode(data, target) ?: return@first false
                                val previous = notes
                                if ((next.transcript.isEmpty() || next.transcript == previous?.transcript) &&
                                    (next.chapters.isEmpty() || next.chapters == previous?.chapters)) return@first false
                                notes = next.copy(
                                    summary = next.summary.ifBlank { previous?.summary.orEmpty() },
                                    meta = next.meta.ifBlank { previous?.meta.orEmpty() },
                                    chapters = next.chapters.ifEmpty { previous?.chapters.orEmpty() },
                                    transcript = next.transcript.ifEmpty { previous?.transcript.orEmpty() },
                                )
                                failed = false
                            } else {
                                val listing = data.optJSONObject("book") ?: return@first false
                                if (showPath != path || listing.optString("path") != path || book == null) return@first false
                                val page = readBook(listing, path.startsWith("/author/"))
                                if (normalized(page.title) != normalized(book.title) ||
                                    page.rows.size <= book.rows.size || page.rows.take(book.rows.size) != book.rows) return@first false
                                show = show?.copy(book = page)
                            }
                            true
                        }
                    }
                }
                returnStatus = if (refreshed == null) missing else "Updated from Spotify."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                returnStatus = missing
            }
        }
    }

    private fun clearReturn() {
        returnStatus = ""
        detailVisit = null
        fallbackTerm = null
        recognized = false
        available = emptyList()
        checkingReturn = false
        returnMissed = false
    }

    fun playerOpened(page: PlayerPage?) {
        stopSuggestions()
        forgetRecent()
        if (failed || returnStatus.isNotBlank()) request?.cancel()
        clearReturn()
        if (page is PlayerPage.Entry && !loading && (episode != null || show?.book != null)) detailVisit = page.path
        fallbackTerm = (page as? PlayerPage.Search)?.term ?: query.trim().takeIf { failed && !inDetail && it.isNotEmpty() }
    }

    fun playerClosed() {
        detailVisit?.let { path ->
            detailVisit = null
            refreshDetails(path)
            return
        }
        val term = fallbackTerm ?: return
        if (!failed || inDetail || query.trim() != term) return clearReturn()
        request?.cancel()
        checkingReturn = true
        request = scope.launch {
            try {
                val rows = withTimeoutOrNull(7000) {
                    observePlayer().use { feed ->
                        feed.states.map { state ->
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@map null
                            if (!accepts(data, term)) {
                                recognized = false
                                available = emptyList()
                                return@map null
                            }
                            ensureActive()
                            rememberFilters(data)
                            if (data.optBoolean("empty")) emptyList() else if (data.has("hits")) parseHits(data).takeIf { it.isNotEmpty() } else null
                        }.filterNotNull().first()
                    }
                } ?: return@launch
                ensureActive()
                if (failed && detail == null && query.trim() == term) {
                    hits = rows
                    noResults = rows.isEmpty()
                    scroll = LazyListState()
                    failed = false
                    confirmOpen = false
                    fallbackTerm = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the committed query and allow another read without a reload.
            } finally {
                if (isActive) {
                    checkingReturn = false
                    returnMissed = failed
                }
            }
        }
    }

    val inDetail get() = episode != null || showLink || showPath != null || artist != null || detail != null

    fun openPublic(path: String, title: String) {
        require(collectionPath.matches(path))
        val id = path.substringAfterLast('/')
        clearDetails()
        when (path.substringBeforeLast('/')) {
            "/album" -> load(Hit(id, title, "", ""))
            "/artist" -> openArtist(Credit(id, title))
            "/show", "/author" -> openShow(path)
            "/episode" -> openEpisode(Episode(id, title))
            else -> error("No public detail for this type")
        }
    }

    fun exitPublic() {
        clearDetails()
        failed = false
        loading = false
    }

    private fun clearDetails() {
        stopSuggestions()
        request?.cancel()
        clearReturn()
        interrupted = false
        confirmOpen = false
        showLink = false
        episode = null
        notes = null
        showPath = null
        show = null
        bookOrigins.clear()
        expectBook = false
        artist = null
        releases = null
        album = null
        origins.clear()
        detail = null
    }

    fun explore(topic: String) {
        clearDetails()
        kind = if (topic == "Podcasts") SearchKind.Shows else SearchKind.All
        category = "All"
        query = topic
        hits = emptyList()
        failed = false
        loading = false
        scroll = LazyListState()
        load()
    }

    fun hide() {
        confirmOpen = false
        stop()
        clearReturn()
        request?.cancel()
        retire()
    }

    fun stop() {
        stopSuggestions()
        if (returnStatus.isNotBlank()) {
            request?.cancel()
            returnStatus = ""
        }
        if (checkingReturn) {
            request?.cancel()
            checkingReturn = false
            returnMissed = true
        }
        if (failed) request?.cancel()
        if (!loading) return
        request?.cancel()
        interrupted = true
        remount = true
    }

    fun resume() {
        if (checkingReturn || (returnMissed && fallbackTerm != null)) return playerClosed()
        if (!interrupted) return
        interrupted = false
        episode?.let { openEpisode(it); return }
        showPath?.let { openShow(it, showDesktop, expectBook); return }
        artist?.let { openArtist(it) } ?: load(detail)
    }

    fun requireSignIn() {
        stopSuggestions()
        if (show?.book != null) expectBook = true
        show = null
        releases = null
        artistStatus = "Check your sign-in and retry."
        clearReturn()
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
        stopSuggestions()
        clearReturn()
        interrupted = false
        if (confirmOpen) {
            confirmOpen = false
            return true
        }
        request?.cancel()
        loading = false
        failed = false
        if (episode != null) {
            episode = null
            notes = null
            return true
        }
        if (bookOrigins.isNotEmpty()) {
            val origin = bookOrigins.removeLast()
            showPath = origin.path
            show = origin.show
            showScroll = origin.scroll
            showFilter = origin.filter
            expectBook = true
            return true
        }
        if (showLink || showPath != null) {
            if (showDesktop) retire()
            showLink = false
            showPath = null
            show = null
            expectBook = false
            return true
        }
        if (artist != null && origins.lastOrNull()?.related != true) {
            artist = null
            releases = null
            return true
        }
        if (origins.isNotEmpty()) {
            val origin = origins.removeLast()
            detail = origin.hit
            album = origin.album
            filter = origin.view
            artist = origin.credit
            artistScroll = origin.scroll
            releases = origin.releases
            return true
        }
        if (detail == null) {
            retire()
            return false
        }
        detail = null
        album = null
        return true
    }

    private fun load(hit: Hit? = null, suggestions: Boolean = false, mobile: Boolean = false) {
        val term = query.trim()
        if (hit == null && (term.isEmpty() || term == "." || term == "..")) return
        request?.cancel()
        clearReturn()
        if (remount) retire()
        failed = false
        confirmOpen = false
        offerMobile = false
        progress = Stage.Opening
        suggesting = suggestions
        noResults = false
        loading = true
        if (hit != null && detail?.id != hit.id) filter = AlbumViewState()
        detail = hit
        album = null
        if (hit == null) {
            hits = emptyList()
            scroll = LazyListState()
        }
        request = scope.launch {
            try {
                if (suggestions) delay(600)
                val desktop = !mobile && hit == null && kind !in listOf(SearchKind.Albums, SearchKind.Songs)
                val alternative = if (desktop && !suggestions) launch {
                    delay(4_000)
                    if (loading) offerMobile = true
                } else null
                mount(desktop)
                progress = Stage.Connecting
                val path = if (hit != null) PlayerPage.Release(hit.id).path else {
                    val page = PlayerPage.Search(term, kind)
                    when {
                        desktop -> page.desktopPath
                        mobile -> page.mobilePath
                        else -> page.path
                    }
                }
                if (!session.loadPath("browse", path)) {
                    retire()
                    mount(desktop)
                    check(session.loadPath("browse", path))
                }
                coroutineScope {
                    var noticeDeadline: Job? = null
                    val deadline = launch {
                        delay(if (hit == null) 15_000 else 25_000)
                        error("No verified result")
                    }
                    observe().use { sub ->
                        sub.states.collect { state ->
                            ensureActive()
                            if (state is FeedState.Failed || state is FeedState.Closed) error("Unavailable")
                            val data = (state as? FeedState.Rows)?.takeUnless { it.cached }
                                ?.items?.firstOrNull()?.value ?: return@collect
                            if (hit == null && !accepts(data, term)) return@collect
                            if (hit != null && data.optString("id") != hit.id) return@collect
                            if (data.has("notice")) {
                                if (loading && noticeDeadline == null) {
                                    progress = if (data.optString("notice") == "disabled") Stage.Disabled else Stage.Unavailable
                                    noticeDeadline = launch {
                                        delay(4_000)
                                        error("Persistent Spotify notice")
                                    }
                                }
                                return@collect
                            }
                            noticeDeadline?.cancel()
                            noticeDeadline = null
                            if (hit == null) {
                                if (data.has("pending")) {
                                    progress = when (data.getString("pending")) {
                                        "page" -> Stage.Page
                                        "layout" -> Stage.Layout
                                        "field" -> Stage.Field
                                        "input" -> Stage.Input
                                        "route" -> Stage.Route
                                        "mixed" -> Stage.Mixed
                                        "layoutRows" -> Stage.LayoutRows
                                        "list" -> Stage.ListLayout
                                        "titles" -> Stage.Titles
                                        "category" -> Stage.Category
                                        else -> Stage.Rows
                                    }
                                    return@collect
                                }
                                noResults = data.optBoolean("empty")
                                val rows = if (noResults) emptyList() else parseHits(data)
                                if (!noResults && rows.isEmpty()) {
                                    progress = Stage.Category
                                    return@collect
                                }
                                hits = rows
                                alternative?.cancel()
                                offerMobile = false
                                confirmOpen = false
                            } else {
                                if (data.optString("title").isBlank()) return@collect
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
        episode?.let {
            EpisodeDetails(it, exit, player)
            return
        }
        if (showLink || showPath != null) {
            Podcast(exit, player, visited)
            return
        }
        artist?.let {
            ArtistDetails(it, message, exit, visited, player)
            return
        }
        val focus = LocalFocusManager.current
        val green = colors.accent
        val quiet = colors.muted
        val current = detail
        val hint = kind.hint
        val groups = remember(hits) { listOf("All") + hits.map { it.group }.distinct() }
        val active = category.takeIf { it in groups } ?: "All"
        val visibleHits = remember(hits, active) { hits.filter { active == "All" || it.group == active } }
        var pick by remember(kind, query) { mutableStateOf<Hit?>(null) }
        pick?.takeIf { it in hits }?.let { hit ->
            if (hit.type != "track") {
                ConfirmVisit(hit.title, "Opening this " + hit.byline.lowercase() +
                    " can stop playback. Spotify shows available options and any restrictions.", { pick = null }) {
                    player(if (hit.type == "user") PlayerPage.Profile(hit.id) else PlayerPage.Entry("/" + hit.type + "/" + hit.id))
                }
            } else TrackPrompt(Track(hit.id, "", hit.title, "", emptyList()), visited, { pick = null }, false, {}) {
                pick = null
                player(if (visited) PlayerPage.Song(hit.id) else null)
            }
        }
        fun search() {
            focus.clearFocus(force = true)
            if ((loading && !suggesting) || checkingReturn) return
            val term = query.trim()
            if (term in setOf("", ".", "..")) return
            recent = (listOf(term) + recent.filterNot { it.equals(term, true) }).take(10)
            if (suggesting) {
                suggesting = false
                if (loading) return
            }
            if (hits.isNotEmpty() && !failed) {
                scroll.requestScrollToItem(0)
                return
            }
            load()
        }
        val recovery = if (!suggesting && (failed || loading)) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxSize().safeDrawingPadding()
            .imePadding().padding(horizontal = 20.dp, vertical = 12.dp).then(recovery)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Action("Back", exit)
                Spacer(Modifier.width(12.dp))
                if (current == null && !loading && !checkingReturn) Action("Show or author link") {
                    focus.clearFocus(force = true)
                    request?.cancel()
                    confirmOpen = false
                    stopSuggestions()
                    showLink = true
                }
                Action("Player") { focus.clearFocus(force = true); player(null) }
            }
            message?.let { Text(it, style = TextStyle(quiet, 15.sp)) }
            if (current != null && (album != null || failed)) {
                if (!visited) {
                    Text("Open Spotify first to check playback, then return here to load the album.",
                        style = TextStyle(quiet, 15.sp))
                    Action("Open Spotify player") { focus.clearFocus(force = true); player(null) }
                } else if (confirmOpen) {
                    Text("Opening this album reloads Spotify and can stop playback.", style = TextStyle(quiet, 15.sp))
                    Row {
                        Action("Cancel") { confirmOpen = false }
                        Action("Open album") {
                            confirmOpen = false
                            player(PlayerPage.Release(current.id))
                        }
                    }
                } else Action("Open full album in Spotify") {
                    focus.clearFocus(force = true)
                    confirmOpen = true
                }
            }
            if (current == null) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    SearchKind.values().forEach { option ->
                        Box(Modifier.semantics { selected = option == kind }) {
                            Action(if (option == kind) "✓ " + option.label else option.label) {
                                if (option != kind) {
                                    stopSuggestions()
                                    noResults = false
                                    request?.cancel()
                                    clearReturn()
                                    interrupted = false
                                    failed = false
                                    loading = false
                                    confirmOpen = false
                                    hits = emptyList()
                                    category = "All"
                                    kind = option
                                    if (query.isNotBlank()) search()
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(colors.tile, RoundedCornerShape(16.dp)),
                    verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(query, { next ->
                        if (next != query) {
                            request?.cancel()
                            loading = false
                            failed = false
                            hits = emptyList()
                            confirmOpen = false
                            clearReturn()
                            category = "All"
                            query = next.take(90)
                            noResults = false
                            scheduleSuggestions()
                        }
                    }, Modifier.weight(1f).semantics { contentDescription = hint }
                        .padding(14.dp), singleLine = true, textStyle = TextStyle(colors.ink, 16.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        cursorBrush = SolidColor(green), decorationBox = { field ->
                            Box {
                                if (query.isEmpty()) Text(hint, style = TextStyle(quiet, 16.sp))
                                field()
                            }
                        })
                    if (query.isNotEmpty()) Action("Clear") {
                        stopSuggestions()
                        noResults = false
                        request?.cancel()
                        clearReturn()
                        query = ""
                        hits = emptyList()
                        loading = false
                        failed = false
                        category = "All"
                    }
                    Action("Go", ::search)
                }
            }
            if (current == null && !checkingReturn && (suggesting || (!loading && !failed && hits.isEmpty()))) {
                var ask by remember { mutableStateOf(false) }
                if (ask) ConfirmVisit("Live suggestions",
                    "After three characters, the applet sends what you type to Spotify when you pause. Only submitted searches appear in recent searches.",
                    { ask = false }, "Enable suggestions") { live = true; scheduleSuggestions() }
                Action(if (live) "Turn off live suggestions" else "Enable live suggestions") {
                    if (live) { live = false; stopSuggestions() } else ask = true
                }
            }
            if (!suggesting && current == null && hits.isNotEmpty() && kind == SearchKind.All)
                Choices(groups, active) { category = it; scroll.requestScrollToItem(0) }
            Spacer(Modifier.height(10.dp))
            if (current == null && recognized && (failed || checkingReturn)) {
                Note("Spotify opened “" + query.trim() + "”. View the results there or choose a filter.")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Action("View results") {
                        request?.cancel()
                        checkingReturn = false
                        player(PlayerPage.Search(query.trim(), kind, keepPlayer = true))
                    }
                    for (option in available.filter { it != kind }) Action(option.label) {
                        request?.cancel()
                        kind = option
                        load()
                    }
                }
            }
            if (!suggesting && !checkingReturn && !recognized && current == null && (failed || loading) && query.trim() !in setOf("", ".", "..")) {
                if (offerMobile && !confirmOpen && progress != Stage.Disabled && progress != Stage.Unavailable) {
                    Action("Try mobile search") {
                        focus.clearFocus(force = true)
                        load(mobile = true)
                    }
                }
                if (confirmOpen) {
                    Text("Opening search in Spotify can reload the player and stop playback.",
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
                            player(PlayerPage.Search(query.trim(), kind))
                        }
                    }
                } else Action(if (progress == Stage.Disabled) "Reload player with search" else "Search in Spotify") {
                    focus.clearFocus(force = true)
                    confirmOpen = true
                }
            }
            when {
                recognized && failed && !checkingReturn -> Action("Check again") { playerClosed() }
                checkingReturn -> Text("Checking Spotify’s results…", style = TextStyle(quiet, 16.sp))
                loading && !suggesting -> Text(progress.label, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = TextStyle(quiet, 16.sp))
                failed && !suggesting -> {
                    if (returnMissed && fallbackTerm != null) Action("Check player again") { playerClosed() }
                    val reason = when {
                        returnMissed -> "No matching results yet. Your search is still here."
                        current != null -> "Spotify didn't confirm this album."
                        progress == Stage.Disabled || progress == Stage.Unavailable -> progress.label
                        hits.isNotEmpty() -> "Spotify stopped updating these results."
                        progress == Stage.Route -> "Spotify linked a different Songs tab. Open search in Spotify."
                        progress == Stage.Mixed -> "Couldn't separate tracks from other sections."
                        progress == Stage.LayoutRows -> "Spotify showed titles outside the results list."
                        progress == Stage.ListLayout -> "Spotify didn't show a single results list."
                        progress == Stage.Titles -> "Spotify didn't show new titles for this search."
                        progress == Stage.Category -> "Couldn't verify the result type. Try another category."
                        progress == Stage.Rows && kind == SearchKind.All -> "Couldn’t verify these results. Try Albums, Songs or search in Spotify."
                        progress == Stage.Rows -> "Spotify opened the search but didn't return matching results."
                        else -> "Spotify didn't confirm this search."
                    }
                    Text(reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = TextStyle(quiet, 16.sp))
                    Action("Retry") {
                        focus.clearFocus(force = true)
                        load(current)
                    }

                }
                current != null -> album?.let { AlbumDetails(it, filter, visited, player, Modifier.weight(1f), ::openArtist) }
                else -> LazyColumn(state = scroll, modifier = Modifier.weight(1f)) {
                    if (suggesting) item {
                        Note(when {
                            failed -> "Suggestions unavailable. Tap Go to retry the full search."
                            loading -> "Looking for suggestions…"
                            noResults -> "No suggestions for this search."
                            else -> "Suggestions from Spotify"
                        })
                    } else if (noResults) item { Note("Spotify found no matches. Try a different spelling or category.") }
                    if (hits.isEmpty()) {
                        val suggestions = recent.filter { it.contains(query.trim(), true) }
                        if (suggestions.isNotEmpty()) item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Title("Recent searches", Modifier.weight(1f), 18)
                                Link("Clear all", ::forgetRecent)
                            }
                        }
                        items(suggestions, key = { "term-" + it }) { term ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { Link(term) { stopSuggestions(); query = term; search() } }
                                Link("Remove") { recent = recent - term }
                            }
                        }
                        if (query.isBlank()) item {
                            Title("Browse all", Modifier.padding(vertical = 12.dp), 18)
                            val topics = listOf("New releases", "Podcasts", "Audiobooks", "Focus", "Workout", "Jazz", "Sleep")
                            topics.chunked(2).forEachIndexed { rowIndex, pair ->
                                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEachIndexed { column, topic ->
                                        CategoryTile(topic, rowIndex * 2 + column,
                                            Modifier.weight(1f).aspectRatio(1.6f)) {
                                            query = topic; kind = SearchKind.All; category = "All"; search()
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    items(if (suggesting) visibleHits.take(6) else visibleHits, key = { it.type + ":" + it.id }) { hit ->
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            focus.clearFocus(force = true)
                            suggesting = false
                            when (hit.type) {
                                "album" -> load(hit)
                                "episode" -> openEpisode(Episode(hit.id, hit.title))
                                "artist" -> openArtist(Credit(hit.id, hit.title))
                                "show" -> openShow("/show/" + hit.id, book = hit.group == "Books")
                                "author" -> openShow("/author/" + hit.id)
                                else -> pick = hit
                            }
                        }
                            .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(hit.art, 56.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, style = TextStyle(colors.ink, 17.sp, FontWeight.Medium))
                                Text(hit.byline, Modifier.padding(top = 4.dp), TextStyle(quiet, 14.sp))
                            }
                            ShareLink(hit.type, hit.id, hit.title)
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Action(text: String, run: () -> Unit) {
        Box(Modifier.clickable(role = Role.Button, onClick = run).heightIn(min = 48.dp)
            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(text, style = TextStyle(colors.accent, 16.sp, FontWeight.Bold))
        }
    }
}
