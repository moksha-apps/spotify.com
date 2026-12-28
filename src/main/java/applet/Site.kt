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
import org.json.JSONObject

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

    fun page(path: String): Page = pages.getOrPut(path) { Page(path) }
    fun view(path: String) = views.getOrPut(path) { ListView() }

    private fun forget() {
        pages.clear(); views.clear()
        queue = emptyList(); track = null; profile = ""; kept = emptyList()
    }

    fun reload() {
        broken = false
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
                !force && account == Account.Member && client.openPath("main", path) -> true
                player.now?.playing == true && !force && !interrupt -> { page.held = true; false }
                else -> client.loadPath("main", path)
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
        if (arrived) {
            at = path
            scope.launch { delay(9000); if (page.rows == null && at == path) page.stuck = true }
        } else if (!page.held) page.stuck = true
        return arrived
    }

    /** Presses play on Spotify's page for [path], or for one [item] on it. */
    suspend fun start(path: String, item: String?): Boolean {
        if (account != Account.Member) return false
        wanted = path
        move?.cancel()
        if (!go(path, interrupt = true)) return false
        val request = JSONObject().put("action", "Start").put("path", path)
        if (item != null) request.put("item", item)
        repeat(12) {
            val reply = try { client.control("main", "playback", request, ControlJson, ControlJson) }
                catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
            if (reply?.optBoolean("dispatched") == true) return withTimeoutOrNull(9000) {
                while (player.now?.playing != true) delay(200)
                true
            } == true
            delay(350)
        }
        return false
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
        val work = coroutineContext.job
        var epoch: String? = null
        try {
            client.onSignal { event ->
                if (event is SessionSignal.Account && event.context == "main") {
                    val lost = owner != null && (!event.verified || (epoch != null && epoch != event.epoch))
                    val found = owner == null && event.verified && account != Account.Checking
                    epoch = event.epoch
                    if (lost || found) {
                        if (lost) { forget(); owner = null; account = Account.Checking }
                        round++
                        work.cancel()
                    }
                }
            }.use {
                val member = withTimeoutOrNull(5000) { client.accountScope("main") }
                ensureActive()
                if (member != owner) forget()
                owner = member
                account = if (member == null) Account.Guest else Account.Member
                if (member != null) { launch { current(member) }; launch { albums() } }
                wanted?.let { path -> move = scope.launch { go(path) } }
                val query = Query("main", if (member == null) "guestHome" else "collection", mapOf("feedKey" to "current"),
                    if (member == null) "memory" else "account", emptyList(), if (member == null) "memory" else "private")
                client.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collect { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) {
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
        else if (member == null) account = Account.Guest
        notice = landing.takeIf { it == "cookies" || it == "offer" }.orEmpty()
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
