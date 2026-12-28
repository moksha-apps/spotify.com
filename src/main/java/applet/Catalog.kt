package applet

import android.view.View
import android.widget.FrameLayout
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.DesktopPage
import computer.nirvana.moksha.runtime.SiteOptions
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

internal data class Hit(val id: String, val title: String, val byline: String, val art: String, val type: String = "album") {
    val path get() = "/$type/$id"
    val book get() = type == "author" || (type == "show" && byline == "Audiobook")
    val group get() = when (type) {
        "show" -> if (byline == "Audiobook") "Books" else "Shows"
        "track" -> "Songs"
        "user" -> "Profiles"
        else -> type.replaceFirstChar { it.uppercase() } + "s"
    }
}

internal data class Episode(val id: String, val title: String)
internal data class Show(
    val name: String, val episodes: List<Episode>, val description: String, val rating: String, val book: BookPage? = null,
)
internal data class Cue(val seconds: Int, val label: String)
internal data class Notes(val title: String, val summary: String, val meta: String, val chapters: List<Cue>, val transcript: List<Cue>)
internal data class Discography(
    val albums: List<Hit>, val popular: List<Track>, val bio: String, val appearances: List<Credit>, val related: List<Credit>,
)

internal fun normalized(term: String) = term.trim().replace(Regex("\\s+"), " ").lowercase()

private fun <T> JSONArray.map(limit: Int, read: (JSONObject) -> T): List<T> {
    require(length() <= limit)
    return List(length()) { read(getJSONObject(it)) }
}

private fun JSONObject.id() = getString("id").also { require(spotifyId.matches(it)) }

/**
 * Public details from a second Spotify page, so looking around never disturbs the player.
 * It does one thing at a time: a new request ends the one before it.
 */
internal class Catalog(private val session: Session, private val host: FrameLayout, private val scope: CoroutineScope) {
    private var remount = false
    private var mounted = false
    private var started = false
    private var desktopLayout = false
    private var request: Job? = null
    private var retirement: Job? = null
    private var open: Place? = null

    fun retire() {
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

    suspend fun observe() = session.observe(spec, Bounds(0, 1), { json ->
        Bindings.Row_results(json).field_payload.takeIf { it.isNotEmpty() }?.let(::JSONObject)
    })

    suspend fun mount(desktop: Boolean = false) {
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

    suspend fun load(path: String, desktop: Boolean) {
        if (session.loadPath("browse", path)) return
        retire()
        mount(desktop)
        check(session.loadPath("browse", path))
    }

    /** Runs [work] in place of whatever was loading. After a failure the next one starts on a fresh page. */
    fun replace(work: suspend CoroutineScope.() -> Unit, failed: () -> Unit, done: () -> Unit) {
        release()
        if (remount) retire()
        request = scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                remount = true
                failed()
            } finally {
                if (isActive) done()
            }
        }
    }

    /** Ends the current request. A half-loaded place loads again when it is next shown. */
    fun release() {
        request?.cancel()
        open?.loading = false
        open = null
    }

    fun close(place: Place) { if (open === place) release() }

    fun requireSignIn() {
        open?.let { it.reason = "Check your sign-in, then try again."; it.failed = true }
        release()
        remount = true
        scope.launch {
            try { session.showWebsite("browse", false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Closing the site may race its own dismissal. */ }
            retire()
        }
    }

    fun show(place: Place, again: Boolean = false) {
        if (!place.public || (open === place && place.loading) || (!again && (place.filled || place.failed))) return
        replace({
            mount(place.desktop)
            load(place.path, place.desktop)
            withTimeoutOrNull(if (place.kind == "album") 25_000L else 18_000L) { read(place) }
            place.failed = !place.filled
        }, { place.failed = !place.filled }) {
            place.loading = false
            if (open === place) open = null
        }
        open = place
        place.failed = false
        place.reason = ""
        place.alternate = false
        place.loading = true
    }

    private suspend fun read(place: Place) {
        when (place.kind) {
            "album" -> {
                val album = rows { row ->
                    row.takeIf { it.optString("id") == place.id && !it.has("notice") && it.optString("title").isNotBlank() }?.let(::parseAlbum)
                }.first()
                place.album = album
                place.title = album.title
            }
            "artist" -> place.artist = settle({ artist(it, place) }) { if (it.albums.isEmpty()) 3000L else 800L }
            "episode" -> {
                val notes = settle({ readEpisode(it, place) }) { if (it.summary.isBlank()) 2000L else 700L }
                place.notes = notes
                place.title = notes.title
            }
            else -> {
                val show = settle({ show(it, place) }) { if (it.book?.rows?.isEmpty() == true) 2400L else 800L }
                place.show = show
                place.title = show.name
            }
        }
    }

    private fun <T : Any> rows(parse: (JSONObject) -> T?): Flow<T> = flow {
        observe().use { feed ->
            feed.states.collect { state ->
                if (state is FeedState.Failed || state is FeedState.Closed) error("Details unavailable")
                val data = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value
                data?.let(parse)?.let { emit(it) }
            }
        }
    }

    /** The page fills in over a moment. Wait until it stops changing before showing it. */
    @OptIn(FlowPreview::class)
    private suspend fun <T : Any> settle(parse: (JSONObject) -> T?, pause: (T) -> Long): T =
        rows(parse).distinctUntilChanged().debounce { pause(it) }.first()

    private fun artist(data: JSONObject, place: Place): Discography? {
        if (data.optString("artistId") != place.id) return null
        val name = data.optString("name")
        if (place.title.isBlank()) place.title = name
        place.reason = when (data.optString("pending")) {
            "address" -> "Spotify didn’t confirm the artist address."
            "heading" -> "Spotify didn’t show a single artist name."
            "notice" -> "Spotify reported a problem on its page."
            else -> if (normalized(name) != normalized(place.title)) "The artist name didn’t match the one you opened." else ""
        }
        if (place.reason.isNotEmpty()) return null
        fun links(key: String) = data.getJSONArray(key).map(8) { Credit(it.id(), it.getString("title")) }.distinctBy { it.id }
        return Discography(
            data.getJSONArray("releases").map(24) { Hit(it.id(), it.getString("title"), place.title, it.optString("art")) }.distinctBy { it.id },
            data.getJSONArray("popular").map(10) { Track(it.id(), "", it.getString("title"), "", emptyList()) }.distinctBy { it.id },
            data.optString("bio"), links("appearances"), links("related"))
    }

    private fun show(data: JSONObject, place: Place): Show? {
        val listing = data.optJSONObject("book")
        if (listing != null && listing.optString("path") == place.path) {
            place.reason = ""
            place.book = true
            val page = readBook(listing, place.kind == "author")
            return Show(page.title, emptyList(), "", "", page)
        }
        if (place.book || data.optString("showId") != place.id) return null
        val stage = data.optString("pending")
        // Only offer another layout for a verified show with unreadable rows.
        place.alternate = !place.desktop && stage in setOf("card", "mixed", "plain", "links", "otherList", "unscoped", "section")
        place.reason = when (stage) {
            "notice" -> "Spotify reported a problem opening this show."
            "address" -> "Spotify didn’t confirm the show address."
            "heading" -> "No single show title appeared."
            "otherList" -> "Spotify showed a list outside the show header."
            "unscoped" -> "Episode links appeared outside a verified list."
            "section" -> "The episode heading had no separate list."
            "layout" -> "This page didn’t show an episode section."
            "plain" -> "Episode links had no title the applet can read."
            "card" -> "Spotify grouped episode details without a title heading."
            "mixed" -> "Spotify combined episode titles with other details."
            "links" -> "The list contained no linked episodes."
            else -> ""
        }
        if (place.reason.isNotEmpty()) return null
        val rows = data.getJSONArray("episodes").map(30) { Episode(it.id(), it.getString("title")) }.distinctBy { it.id }
        require(rows.isNotEmpty())
        return Show(data.getString("title"), rows, data.optString("description"), data.optString("rating"))
    }

    private fun readEpisode(data: JSONObject, place: Place): Notes? {
        val title = data.optString("title")
        if (data.optString("episodeId") != place.id || title.isBlank()) return null
        val known = place.notes?.title ?: place.title
        if (known.isNotBlank() && normalized(title).take(160) != normalized(known).take(160)) return null
        val meta = listOf(data.optString("date"), data.optString("duration")).filter { it.isNotBlank() }.joinToString(" · ")
        return Notes(title, data.optString("description"), meta, cues(data, "chapters"), cues(data, "transcript"))
    }

    private fun cues(data: JSONObject, name: String): List<Cue> {
        var previous = -1
        return data.getJSONArray(name).map(if (name == "chapters") 100 else 48) { row ->
            val seconds = row.getInt("seconds")
            val label = row.getString("title")
            require(seconds > previous && seconds < 86400 && label.isNotBlank() && label.length <= 160)
            previous = seconds
            Cue(seconds, label)
        }
    }

    /** After a visit to Spotify, takes in chapters or transcript lines its page now lists. */
    suspend fun refresh(place: Place): Boolean {
        if (place.notes == null && place.show?.book == null) return false
        val query = Query("main", "returnedDetails", emptyMap(), "memory", listOf("payload"), "memory")
        return try {
            withTimeoutOrNull(5000) {
                session.observe(query, Bounds(0, 1), { json ->
                    Bindings.Row_returnedDetails(json).field_payload.takeIf { it.isNotBlank() }?.let(::JSONObject)
                }).use { feed ->
                    feed.states.first { state ->
                        if (state is FeedState.Failed || state is FeedState.Closed) error("Page unavailable")
                        val data = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value
                        data != null && if (place.kind == "episode") newNotes(data, place) else newRows(data, place)
                    }
                }
                true
            } == true
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
    }

    private fun newNotes(data: JSONObject, place: Place): Boolean {
        val previous = place.notes ?: return false
        val next = readEpisode(data, place) ?: return false
        if ((next.transcript.isEmpty() || next.transcript == previous.transcript) &&
            (next.chapters.isEmpty() || next.chapters == previous.chapters)) return false
        place.notes = next.copy(
            summary = next.summary.ifBlank { previous.summary },
            meta = next.meta.ifBlank { previous.meta },
            chapters = next.chapters.ifEmpty { previous.chapters },
            transcript = next.transcript.ifEmpty { previous.transcript },
        )
        return true
    }

    private fun newRows(data: JSONObject, place: Place): Boolean {
        val book = place.show?.book ?: return false
        val listing = data.optJSONObject("book")?.takeIf { it.optString("path") == place.path } ?: return false
        val page = readBook(listing, place.kind == "author")
        if (normalized(page.title) != normalized(book.title) || page.rows.size <= book.rows.size ||
            page.rows.take(book.rows.size) != book.rows) return false
        place.show = place.show?.copy(book = page)
        return true
    }
}
