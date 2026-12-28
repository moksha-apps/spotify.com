package applet

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Silent means that Spotify took the press and nothing sounded. */
internal enum class Start { Playing, Silent, Refused }

internal enum class Account { Checking, Guest, Expired, Member }

/** The rows last read from one Spotify address, kept in memory for the account that loaded them. */
internal class Page(val path: String) {
    var rows by mutableStateOf<List<Item>?>(null)
    /** Spotify opened the page but drew nothing the applet can read. */
    var stuck by mutableStateOf(false)
    /** Spotify kept another page open, so this one was not read. */
    var held by mutableStateOf(false)
}

/** How one list is being looked at. It never leaves memory. */
internal class ListView {
    var term by mutableStateOf("")
    var place by mutableStateOf("")
    var date by mutableStateOf("")
    var kind by mutableStateOf("")
    var mine by mutableStateOf("")
    var order by mutableStateOf("")
    var layout by mutableStateOf("List")
    var searching by mutableStateOf(false)
    val scroll = LazyListState()
}

/**
 * The player's own page on Spotify. The applet reads one address of it at a time. Moving between
 * addresses keeps the document, so whatever is playing carries on.
 */
internal class Site(private val client: Session, private val scope: CoroutineScope, private val player: Player) {
    var account by mutableStateOf(Account.Checking); private set
    var owner by mutableStateOf<String?>(null); private set
    /** "cookies" or "offer" when Spotify covers its own page with one. */
    var notice by mutableStateOf(""); private set
    var offline by mutableStateOf(false); private set
    var broken by mutableStateOf(false); private set
    /** Rows Spotify had drawn when the connection went, to read only. */
    var kept by mutableStateOf(emptyList<Item>()); private set
    var profile by mutableStateOf(""); private set
    var track by mutableStateOf<String?>(null); private set
    var queue by mutableStateOf(emptyList<Item>()); private set
    var album by mutableStateOf<Album?>(null); private set
    var at by mutableStateOf("/"); private set
    private val pages = mutableStateMapOf<String, Page>()
    private val views = HashMap<String, ListView>()
    private var wanted by mutableStateOf<String?>(null)
    private var round by mutableIntStateOf(0)
    private var move: Job? = null
    /** Spotify has been asked several times and has not said who is signed in. */
    var unsure by mutableStateOf(false); private set
    /** Whether the person is looking at Spotify's page, which then belongs to them. */
    var visible = false
    private val turn = Mutex()

    /** Moves on the player's page never overlap. */
    suspend fun <T> alone(work: suspend () -> T): T = turn.withLock { work() }

    /**
     * Finds out who is signed in. The phone layout tells only through its own menu, so this waits until
     * Spotify is covered. The page's answer only says when to ask Moksha for the proven account.
     */
    private suspend fun identify() {
        var tries = 0
        while (owner == null) {
            if (!visible && !offline) {
                val state = alone { withTimeoutOrNull(16_000) { ask() } }
                if (state == "member" && client.accountScope("main") != null) { round++; return }
                else if (state == "guest") { unsure = false; if (account != Account.Expired) account = Account.Guest; return }
                else if (++tries >= 7) unsure = true
            }
            delay(if (tries < 7) 900 else 10_000)
        }
    }

    /** A slow answer outlives one request, so asking again waits for the same one. */
    private suspend fun ask(): String {
        while (true) {
            val reply = try { client.control("main", "account", JSONObject(), ControlJson, ControlJson) }
                catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
            reply?.optString("state")?.let { return it }
            delay(300)
        }
    }

    /** How long after a move of the applet's own Spotify's page may still be proving its account. */
    private var movedAt = 0L
    private var doubt: Job? = null
    private fun moving() = move?.isActive == true || android.os.SystemClock.uptimeMillis() - movedAt < 1500

    /**
     * Spotify's page loses its account for a moment each time the applet moves it. The lists stay only
     * if the same account is proven again soon. In every other case they go at once.
     */
    private fun lost() {
        if (!moving()) return leave()
        if (doubt?.isActive == true) return
        doubt = scope.launch {
            val same = withTimeoutOrNull(2500) {
                var name = client.accountScope("main")
                while (name == null) { delay(150); name = client.accountScope("main") }
                name
            }
            if (same != null && same == owner) round++ else leave()
        }
    }

    private fun leave() {
        forget(); owner = null; account = Account.Checking
        round++
    }

    /** Stays in the same document. Moving away can cost the page its account just as this is asked. */
    suspend fun slide(path: String): Boolean {
        repeat(2) {
            movedAt = android.os.SystemClock.uptimeMillis()
            val there = client.openPath("main", path)
            movedAt = android.os.SystemClock.uptimeMillis()
            if (there) return true
            doubt?.join()
            if (account != Account.Member) return false
        }
        return false
    }

    fun page(path: String): Page = pages.getOrPut(path) { Page(path) }
    fun view(path: String) = views.getOrPut(path) { ListView() }

    private fun forget() {
        pages.clear(); views.clear()
        queue = emptyList(); track = null; profile = ""; kept = emptyList()
    }

    fun reload() {
        broken = false
        unsure = false
        pages.values.forEach { it.stuck = false; it.held = false }
        round++
    }

    /** The page the person navigated to themselves is now the one being read. */
    fun moved() { wanted = null; round++ }

    /** Reads [path] next. Nothing loads for a page Spotify is already showing. */
    fun want(path: String, force: Boolean = false) {
        if (account == Account.Checking || (path == wanted && !force && !page(path).stuck)) return
        wanted = path
        move?.cancel()
        move = scope.launch { go(path, force) }
    }

    /** True once Spotify is at [path]. Loads a new document only when nothing would be interrupted. */
    suspend fun go(path: String, force: Boolean = false, interrupt: Boolean = false): Boolean {
        val page = page(path)
        page.held = false
        page.stuck = false
        val arrived = try {
            when {
                !force && at == path && page.rows != null -> true
                !force && account == Account.Member && slide(path) -> true
                // The account is being proven again, and a new document would only start that over.
                !force && account == Account.Checking -> return false
                player.now?.playing == true && !force && !interrupt -> { page.held = true; false }
                else -> { heard = false; client.loadPath("main", path) }
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
        if (arrived) {
            at = path
            scope.launch { delay(9000); if (page.rows == null && at == path) page.stuck = true }
        } else if (!page.held) page.stuck = true
        return arrived
    }

    /** Whether something has played since Spotify's page loaded, which Android asks about once per page. */
    private var heard = false

    /** Presses play on Spotify's page for [path], or for one [item] on it. */
    suspend fun start(path: String, item: String?): Start {
        if (account != Account.Member) return Start.Refused
        heard = heard || player.now?.playing == true
        wanted = path
        move?.cancel()
        if (!go(path, interrupt = true)) return Start.Refused
        val request = JSONObject().put("action", "Start").put("path", path)
        if (item != null) request.put("item", item)
        repeat(12) {
            val reply = try { client.control("main", "playback", request, ControlJson, ControlJson) }
                catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
            if (reply?.optBoolean("dispatched") == true) {
                heard = withTimeoutOrNull(if (heard) 9000 else 2500) { while (!player.sounding()) delay(300); true } == true
                return if (heard) Start.Playing else Start.Silent
            }
            delay(350)
        }
        return Start.Refused
    }

    suspend fun run() {
        while (currentCoroutineContext().isActive) {
            val turn = round
            broken = false
            coroutineScope {
                val work = launch { read() }
                val watch = launch { snapshotFlow { round }.collectLatest { if (it != turn) work.cancel() } }
                work.join()
                watch.cancel()
            }
            if (round == turn) snapshotFlow { round }.first { it != turn }
        }
    }

    private suspend fun read() = coroutineScope {
        var epoch: String? = null
        try {
            client.onSignal { event ->
                if (event is SessionSignal.Account && event.context == "main") {
                    val lost = owner != null && (!event.verified || (epoch != null && epoch != event.epoch))
                    epoch = event.epoch
                    if (lost) lost()
                }
            }.use {
                val member = withTimeoutOrNull(5000) { client.accountScope("main") }
                ensureActive()
                if (member == null && owner != null && doubt?.isActive == true) return@use
                if (member != owner) forget()
                owner = member
                if (member != null) { account = Account.Member; unsure = false }
                else {
                    if (account == Account.Member) account = Account.Checking
                    launch { identify() }
                }
                if (member != null) { launch { current(member) }; launch { albums() } }
                wanted?.let { path -> if (move?.isActive != true && (at != path || member == null)) move = scope.launch { go(path) } }
                val query = Query("main", if (member == null) "guestHome" else "collection", mapOf("feedKey" to "current"),
                    if (member == null) "memory" else "account", emptyList(), if (member == null) "memory" else "private")
                client.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collect { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) {
                            // The list ends with the old proof. The new one starts it again.
                            if (moving() || doubt?.isActive == true) { delay(3000); if (owner != member) return@collect }
                            broken = true
                            throw CancellationException("The list ended")
                        }
                        if (state is FeedState.Rows && !state.cached && owner == member) take(state.items.map { it.value }, member)
                    }
                }
            }
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { broken = true }
    }

    private fun take(rows: List<JSONObject>, member: String?) {
        val top = rows.firstOrNull() ?: return
        offline = top.optBoolean("offline")
        if (offline) { kept = rows.mapNotNull(::readKept); return }
        val landing = top.optString("landing")
        if (landing == "expired") account = Account.Expired
        else if (landing == "guest") account = Account.Guest
        notice = landing.takeIf { it == "cookies" || (it == "offer" && member == null) }.orEmpty()
        val path = top.optString("page")
        if (path.isEmpty()) return
        at = path
        val items = rows.mapNotNull(::readItem)
        items.firstNotNullOfOrNull { it.profile.takeIf(collectionPath::matches) }?.let { profile = it }
        val page = page(path)
        if (path == "/queue") queue = items.filter { it.queueGroup.isNotEmpty() }
        if (items.isNotEmpty()) { page.rows = items; page.stuck = false }
    }

    /** The song Spotify says is playing. Losing it must leave everything else usable. */
    private suspend fun current(member: String) {
        try {
            val query = Query("main", "currentTrack", mapOf("feedKey" to "current"), "account", emptyList(), "private")
            client.observeObjects(query, Bounds(0, 1)).use { feed ->
                feed.states.collect { state ->
                    val id = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.singleOrNull()?.value?.optString("track")
                    if (id != track) {
                        track = null
                        if (!id.isNullOrEmpty() && client.accountScope("main") == member) track = id
                    }
                }
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { } finally { track = null }
    }

    private suspend fun albums() {
        try { client.observeAlbum { album = it } }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { album = null }
    }
}
