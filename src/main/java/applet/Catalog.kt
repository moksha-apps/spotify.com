package applet

import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.*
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

internal data class Hit(val id: String, val title: String, val byline: String, val art: String, val type: String = "album", val note: String = "") {
    val path get() = "/$type/$id"
    val book get() = type == "author" || (type == "show" && byline == "Audiobook")
    val group get() = when (type) {
        "show" -> if (byline == "Audiobook") "Books" else "Shows"
        "track" -> "Songs"
        "user" -> "Profiles"
        else -> type.replaceFirstChar { it.uppercase() } + "s"
    }
}

internal data class Episode(val id: String, val title: String, val date: String = "", val duration: String = "", val summary: String = "") {
    val meta get() = listOf(date, duration).filter { it.isNotBlank() }.joinToString(" · ")
}
internal data class Show(
    val name: String, val episodes: List<Episode>, val description: String, val rating: String, val book: BookPage? = null,
    val author: String = "", val more: Boolean = false, val links: List<Outside> = emptyList(),
)
/** An address on Spotify's page that leads away from Spotify. */
internal data class Outside(val title: String, val url: String) {
    val host: String get() = android.net.Uri.parse(url).host.orEmpty().removePrefix("www.")
}

private fun outside(data: JSONObject) = data.optJSONArray("links")?.map(6) { Outside(it.getString("title"), it.getString("url")) }.orEmpty()
    .filter { it.url.startsWith("https://") && it.host.isNotEmpty() }
internal data class Cue(val seconds: Int, val label: String)
internal data class Notes(val title: String, val summary: String, val meta: String, val chapters: List<Cue>, val transcript: List<Cue>)
/** One of an artist’s best known songs. [plays] is Spotify’s own count, when its page shows one. */
internal data class Popular(val id: String, val title: String, val art: String, val plays: String, val explicit: Boolean)
internal data class Discography(
    val albums: List<Hit>, val popular: List<Popular>, val bio: String, val appearances: List<Hit>, val related: List<Hit>, val listeners: String, val links: List<Outside> = emptyList(),
)

internal fun normalized(term: String) = term.trim().replace(Regex("\\s+"), " ").lowercase()

private fun <T> JSONArray.map(limit: Int, read: (JSONObject) -> T): List<T> {
    require(length() <= limit)
    return List(length()) { read(getJSONObject(it)) }
}

private fun JSONObject.id() = getString("id").also { require(spotifyId.matches(it)) }

/**
 * Spotify's second page, beside the one that plays. Signed in, it stays in the desktop layout, which
 * holds the person's lists as well as public details. It never plays: it is muted, and protected audio
 * is refused to it. It does one thing at a time.
 */
internal class Catalog(private val session: Session, private val host: FrameLayout, private val scope: CoroutineScope) {
    private class Arrival(val wide: Boolean) {
        lateinit var job: Deferred<Unit>
        /** The page is there and silent, whatever it shows so far. */
        val opened = CompletableDeferred<Unit>()
        /** The page has said whose it is, so it can be read. */
        val known = CompletableDeferred<Unit>()
    }

    /** Whether the page has to keep the desktop layout, which is the one that names the account. */
    var steady: () -> Boolean = { true }
    /** Another page is about to take the place of the one that is open, or none at all. Its account proof ends before it does. */
    var closed: () -> Unit = {}
    /** This page may sound and could not be closed, so nothing of the session may stay open. */
    var loose: () -> Unit = {}
    /** Where the page is. */
    var at by mutableStateOf("/")
    private var arrival: Arrival? = null
    private var stale = false
    /** How many more documents may take the place of one that failed, for whatever reason, before the person is asked. */
    private var spare = 2
    private var mounted = false
    /** The page that is open was asked for and is meant to stay. */
    private var staying = false
    private var movedAt = 0L
    private var trip: Job? = null
    private var request: Job? = null
    private var open: Place? = null

    /** The applet is moving the page, which then has to prove its account again. */
    val moving get() = resting || SystemClock.uptimeMillis() - movedAt < 1500
    /** The page is closed while Android may ask about protected audio on the page that plays. */
    val resting get() = rests > 0
    private var rests by mutableIntStateOf(0)

    private val spec = Query("browse", "results", emptyMap(), "memory", listOf("payload"), "memory")

    suspend fun observe() = session.observe(spec, Bounds(0, 1), { json ->
        Bindings.Row_results(json).field_payload.takeIf { it.isNotEmpty() }?.let(::JSONObject)
    })

    /**
     * Opens the page once for everyone who asks. Leaving a screen does not undo it halfway. Whoever only waits
     * for the account need not wait until the page is [drawn]. After a failure, one that nobody [asked] for has to be spared.
     */
    suspend fun mount(desktop: Boolean = false, drawn: Boolean = true, asked: Boolean = true) {
        while (true) {
            awake()
            val wide = desktop || steady()
            val last = arrival
            if (last != null && last.wide == wide && !stale && !last.job.isCancelled) {
                try { return if (drawn) last.job.await() else last.opened.await() }
                catch (stop: CancellationException) { currentCoroutineContext().ensureActive(); continue }
            }
            if (last != null && !last.job.isCompleted) { last.job.join(); continue }
            check(asked || last == null || stale || last.wide != wide || spend()) { "Browse unavailable" }
            retire()
            stale = false
            movedSince = false
            arrival = Arrival(wide).also { next ->
                next.job = scope.async { arrive(next) }
                next.job.invokeOnCompletion { why ->
                    if (why is CancellationException) next.opened.cancel(why) else if (why != null) next.opened.completeExceptionally(why)
                }
            }
        }
    }

    /** Takes one of the few automatic reopenings. False when they are used up. */
    fun spend() = (spare > 0).also { if (it) spare-- }

    /** The person asked, so everything may be tried again. Opening a page in place of one that failed is their own try. */
    fun refill() {
        spare = 2
        if (arrival?.job?.isCancelled == true) stale = true
    }

    /** Tells one document from the one that takes its place. */
    var document = 0; private set
    /** The document that may still say whose it is. Null as soon as another one is to take its place. */
    val standing get() = document.takeIf { staying }

    /** Whatever the open page has proven ends here, before anything else happens to it. */
    private fun retire() {
        if (!staying) return
        staying = false
        closed()
    }

    /** The page has said whose it is, or that it has nothing but a notice. Nobody has to wait for its rows to know that it answers. */
    fun answered() { arrival?.known?.complete(Unit) }

    /** The page still stands where it opened, which is Home, and has not been asked to go anywhere. */
    val fresh get() = at == "/" && !movedSince
    private var movedSince = false

    suspend fun awake() { if (resting) snapshotFlow { resting }.first { !it } }

    /**
     * Closes the page while [work] runs. Android treats protected audio asked for by two pages of one
     * site as a single question, so an open page would share an answer that was meant for the player.
     * Gives null, and runs nothing, when the page could not be closed.
     */
    suspend fun <T : Any> rest(work: suspend () -> T): T? {
        rests++
        val again = arrival != null
        try {
            release()
            trip?.cancel()
            arrival?.job?.cancelAndJoin()
            arrival = null
            if (!detach()) return null
            return work()
        } finally {
            movedAt = SystemClock.uptimeMillis()
            rests--
            if (again && !resting) scope.launch {
                try { mount() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
            }
        }
    }

    private suspend fun arrive(own: Arrival) {
        while (true) {
            check(detach())
            open(own.wide)
            if (silent) own.opened.complete(Unit)
            // mount starts its own navigation. Wait for that document before replacing it.
            if (silent && withTimeoutOrNull(20_000) { ready(own) } == true) return
            if (!spend()) break
        }
        detach()
        error("Browse unavailable")
    }

    /** The page that is open has confirmed its mute. */
    private var silent = false

    /**
     * Opens the page and silences it as one step, which nothing can interrupt. It must never sound, so
     * without a confirmed mute it is closed again within the same step.
     */
    private suspend fun open(wide: Boolean) = withContext(NonCancellable) {
        silent = false
        mounted = true
        document++
        try {
            session.mount("browse", host, View(host.context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
            }, android.graphics.Color.BLACK, if (wide) SiteOptions(desktop = DesktopPage()) else SiteOptions()) { }
            at = "/"
            silent = try { session.setAudioMuted("browse", true) } catch (_: Exception) { false }
            staying = silent && !stale
        } finally { if (!silent) detach() }
    }

    /** Closes the page. One that may still sound and won't close takes the session with it. */
    private suspend fun detach(): Boolean = withContext(NonCancellable) {
        retire()
        if (!mounted) return@withContext true
        val gone = withTimeoutOrNull(4000) {
            while (!(try { session.unmount("browse") } catch (_: Exception) { false })) delay(100)
            true
        } == true
        if (gone) mounted = false else if (!silent) loose()
        gone
    }

    /** The page has answered, or shows something. An answer counts whenever it comes, so a page that gave one is kept. */
    private suspend fun ready(own: Arrival): Boolean = merge(
        flow { own.known.await(); emit(true) },
        // Reading rows only to see that the page works would slow down the page that is about to name its account.
        flow { if (own.wide) delay(4_000); emit(drawn()) },
    ).first()

    private suspend fun drawn(): Boolean {
        try {
            observe().use { sub ->
                sub.states.first { state ->
                    if (state is FeedState.Failed || state is FeedState.Closed) error("Browse unavailable")
                    // A restored search can already contain a term. It is ready for
                    // navigation, but the next read must still match the new query.
                    val row = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value
                    row != null && (row.optBoolean("ready") || (row.has("term") && row.has("kind")))
                }
            }
            return true
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { delay(1000); return false }
    }

    /** The next use starts on a new page, for a sign-in that may have changed. */
    fun renew() {
        retire()
        stale = true
        release()
        trip?.cancel()
        arrival?.job?.takeIf { it.isActive }?.cancel()
    }

    private var held by mutableStateOf(false)

    /** Runs [work] while the page stays where it is, and whatever wants to move it waits. Null when it is on its way already. */
    suspend fun <T> reserve(work: suspend () -> T?): T? {
        if (held || moving || trip?.isActive == true) return null
        held = true
        try { return work() } finally { held = false }
    }

    private suspend fun free() { if (held) snapshotFlow { held }.first { !it } }

    /** [allowed] is asked right before anything is sent, each time. */
    suspend fun load(path: String, desktop: Boolean, allowed: suspend () -> Boolean = { true }) {
        free()
        movedSince = true
        if (steady() && slide(path, allowed)) return
        check(allowed())
        movedAt = SystemClock.uptimeMillis()
        if (!session.loadPath("browse", written(path))) {
            stale = true
            mount(desktop)
            check(allowed() && session.loadPath("browse", written(path)))
        }
        at = path
    }

    /**
     * Lets [send] ask the page to go to a search, a single time. A move that nobody confirms may have happened all
     * the same, so the results it shows decide, and nothing goes out again. [over] ends when the reason to go has.
     * False when the page certainly stayed, null when the move wasn't confirmed.
     */
    suspend fun once(path: String, over: suspend () -> Unit, send: suspend (String) -> Boolean?): Boolean? {
        free()
        val was = at
        movedSince = true
        movedAt = SystemClock.uptimeMillis()
        // It may stand there from now on, so whatever is wanted next has to ask for its own address.
        at = path
        val there = unless(over) { send(written(path)) }
        movedAt = SystemClock.uptimeMillis()
        if (there == false) at = was
        return there
    }

    /** A search that stood at [path] is asked for again. The desktop page is only read again, and the other one opens anew. */
    fun again(path: String) { if (!steady() && at == path) stale = true }

    /** Stays in the same document, which keeps the page signed in and quick. */
    private suspend fun slide(path: String, allowed: suspend () -> Boolean): Boolean {
        repeat(2) {
            if (withTimeoutOrNull(3000) { while (session.accountScope("browse") == null) delay(150); true } == null) return false
            check(allowed())
            movedAt = SystemClock.uptimeMillis()
            val there = session.openPath("browse", written(path))
            movedAt = SystemClock.uptimeMillis()
            if (there) { at = path; return true }
        }
        return false
    }

    /** Some of the person's pages have another address in the desktop layout. */
    private fun address(path: String) = when (path) { "/recently-played" -> "/recents"; "/settings" -> "/preferences"; else -> path }

    /**
     * Spotify adds this to the address of every song page itself. A move that leaves it out ends at
     * another address than the one asked for, and counts as failed although the song is there.
     */
    private fun written(path: String) = if (path.startsWith("/track/") && '?' !in path) "$path?autoplay_ok=1" else path

    /**
     * Takes the page to one of the person's own lists. Whatever was loading there gives way. [again] loads a page that
     * already stands there once more, and [anew] loads it wherever the page stands. A search has its own way in, which
     * asks for a proof, so its address is refused here.
     */
    suspend fun travel(path: String, again: Boolean, anew: Boolean = false): Boolean {
        if (path.startsWith("/search/")) return false
        release()
        trip?.cancel()
        val going = scope.async {
            mount()
            if (anew || again && at == path) {
                free()
                movedSince = true
                movedAt = SystemClock.uptimeMillis()
                check(session.loadPath("browse", written(address(path))))
                at = path
            } else { load(address(path), true); at = path }
            true
        }
        trip = going
        return try { going.await() } catch (stop: CancellationException) { going.cancel(); throw stop } catch (_: Exception) { false }
    }

    /** Runs [work] in place of whatever was loading. After a failure the next one starts on a fresh page. [cut] runs when something else ends it. */
    fun replace(work: suspend CoroutineScope.() -> Unit, failed: () -> Unit, cut: () -> Unit = {}, done: () -> Unit) {
        release()
        request = scope.launch {
            try {
                trip?.join()
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!steady()) stale = true
                failed()
            } finally {
                if (isActive) done()
            }
        // It can be cancelled before it has begun, which nothing inside it would notice.
        }.also { it.invokeOnCompletion { why -> if (why is CancellationException) cut() } }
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
        renew()
        scope.launch {
            try { session.showWebsite("browse", false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Closing the site may race its own dismissal. */ }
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
            "artist" -> {
                place.artist = settle({ artist(it, place) }) { if (it.albums.isEmpty()) 3000L else 800L }
                // The pictures further down the page arrive after its names.
                withTimeoutOrNull(15_000) { rows { artist(it, place) }.distinctUntilChanged().collect { place.artist = it } }
            }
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
        fun links(key: String, type: String) = data.getJSONArray(key).map(8) { Hit(it.id(), it.getString("title"), "", it.optString("art"), type) }.distinctBy { it.id }
        return Discography(
            data.getJSONArray("releases").map(24) { Hit(it.id(), it.getString("title"), place.title, it.optString("art"), note = it.optString("note").replace(" • ", " · ")) }.distinctBy { it.id },
            data.getJSONArray("popular").map(10) { Popular(it.id(), it.getString("title"), it.optString("art"), it.optString("plays"), it.optBoolean("explicit")) }.distinctBy { it.id },
            data.optString("bio"), links("appearances", "album"), links("related", "artist"), data.optString("listeners"), outside(data))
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
        val rows = data.getJSONArray("episodes").map(30, ::episode).distinctBy { it.id }
        require(rows.isNotEmpty())
        return Show(data.getString("title"), rows, data.optString("description"), data.optString("rating"),
            author = data.optString("author"), more = data.optBoolean("more"), links = outside(data))
    }

    private fun episode(row: JSONObject) =
        Episode(row.id(), row.getString("title"), row.optString("date"), row.optString("duration"), row.optString("summary"))

    /** Adds the next episodes Spotify lists. False when its page gave none. */
    suspend fun more(place: Place): Boolean {
        val job = scope.async {
            if (at != place.path) load(place.path, place.desktop)
            repeat(20) {
                val reply = session.control("browse", "moreEpisodes", JSONObject().put("id", place.id), ControlJson, ControlJson)
                val show = place.show ?: return@async false
                when (reply?.optString("state")) {
                    "more" -> {
                        val rows = show.episodes + reply.getJSONArray("episodes").map(200, ::episode)
                        place.show = show.copy(episodes = rows.distinctBy { it.id })
                        return@async true
                    }
                    "all" -> { place.show = show.copy(more = false); return@async true }
                    "slow" -> return@async false
                }
                delay(400)
            }
            false
        }
        trip?.cancel()
        trip = job
        return try { job.await() } catch (stop: CancellationException) { currentCoroutineContext().ensureActive(); false } catch (_: Exception) { false }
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
