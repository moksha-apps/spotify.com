package applet

import android.os.SystemClock
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/**
 * How pressing play ended. Silent: Spotify took the press and nothing sounded. Ask: Android has still
 * to ask about protected audio. Alone: one song plays without the list it came from. Other: something
 * plays, and it is not what was chosen. Loud: the page could not be made ready to be heard.
 */
internal enum class Start { Playing, Alone, Other, Silent, Refused, Unproven, Ask, Loud }

/**
 * Spotify's page that plays. Its document asks Android for protected audio as it loads, and moving the
 * page before that is answered loses the question. So it stays where it is until the person has
 * answered, and until then nothing it reports counts as belonging to the account in the lists.
 */
internal class Stage(private val client: Session, private val scope: CoroutineScope, private val player: Player, private val sound: Sound, private val asks: Boolean) {
    lateinit var site: Site
    /** The account proven on this page itself. */
    var owner by mutableStateOf<String?>(null); private set
    /** Android's question is dealt with, so the page may move. */
    var settled by mutableStateOf(!asks); private set
    /** "cookies" or "offer" when Spotify covers its own page with one. */
    var notice by mutableStateOf(""); private set
    var track by mutableStateOf<String?>(null); private set
    var album by mutableStateOf<Album?>(null); private set
    /** Whether the person is looking at Spotify's page, which then belongs to them. */
    var visible by mutableStateOf(false)
    private var round by mutableIntStateOf(0)
    /** Counts the person's visits to the page. A proof from before the last one no longer counts. */
    private var visits = 0
    private var named = 0
    /** Music has played since this page loaded, so protected audio works in it. */
    var heard = false; private set
    var at = ""; private set
    private val turn = Mutex()

    /** Moves on this page never overlap. */
    suspend fun <T> alone(work: suspend () -> T): T = turn.withLock { work() }

    /** Skips [work] when something else has the page, so whoever waits for the player never waits for itself. */
    suspend fun spare(work: suspend () -> Unit) {
        if (!turn.tryLock()) return
        try { work() } finally { turn.unlock() }
    }

    /** The person has had the page in front and closed it. What they answered there is for the next press to find out. */
    fun settle() { settled = true }

    /** A new document asks Android again and has to prove its account again. */
    private fun fresh(path: String) {
        at = path
        settled = !asks
        heard = false
        owner = null
        track = null
        round++
    }

    suspend fun load(path: String): Boolean = client.loadPath("main", path).also { if (it) { sound.replaced(); fresh(path) } }

    /** Stays in the same document, so whatever is playing carries on. */
    suspend fun slide(path: String): Boolean {
        repeat(3) {
            val there = client.openPath("main", path)
            if (there) { at = path; if (owner == null) round++; return true }
            // Moving away can cost the page its proof just as this is asked.
            if (withTimeoutOrNull(2000) { while (client.accountScope("main") == null) delay(150); true } == null) return false
        }
        return false
    }

    /** The person had the page to themselves, so it can be anywhere now. */
    fun returned(login: Boolean) {
        visits++
        owner = null
        track = null
        if (login) return fresh("")
        at = ""
        round++
    }

    /** Whose page this is has to be proven again. */
    fun apart() { owner = null; track = null }

    /** Waits until both pages name [member]. Never call it while holding the page, which the proof may need. */
    private suspend fun agree(member: String) =
        withTimeoutOrNull(10_000) { snapshotFlow { owner == member && site.agreed }.first { it } } == true

    suspend fun run() = coroutineScope {
        launch { landing() }
        launch { albums() }
        var epoch: String? = null
        client.onSignal { event ->
            if (event is SessionSignal.Account && event.context == "main") {
                // Also after its own moves, what this page reports counts as nobody's until it names the account again.
                if (!event.verified) apart() else if (event.epoch != epoch) round++
                epoch = event.epoch.takeIf { event.verified }
            }
        }.use {
            snapshotFlow { Triple(settled && !visible, site.holder, round) }.collectLatest { (ready, member) ->
                if (member == null) return@collectLatest
                if (ready) prove(member)
                if (owner == member) current(member)
            }
        }
    }

    /** The account this page itself can prove, or null while it cannot say. */
    suspend fun who(): String? {
        if (!settled || visible) return null
        val visit = visits
        if (named != visit) return alone {
            withContext(NonCancellable) {
                if (withTimeoutOrNull(16_000) { client.ask("main", visit) } != "member" || visit != visits) null
                else client.accountScope("main")?.also { named = visit }
            }
        }
        return client.accountScope("main") ?: alone {
            withContext(NonCancellable) { if (withTimeoutOrNull(16_000) { client.ask("main") } == "member") client.accountScope("main") else null }
        }
    }

    /** Asks the page who it belongs to until it says so, less and less often. */
    private suspend fun prove(member: String) {
        var tries = 0
        while (true) {
            val name = who()
            if (name != null) {
                if (name == member) owner = name
                else if (site.holder == member) { owner = null; track = null; site.conflict() }
                return
            }
            owner = null
            delay(minOf(900L * ++tries, 15_000L))
        }
    }

    /** What covers the page, and whether it has signed out. Guests also get their public rows from here. */
    private suspend fun landing() {
        val query = Query("main", "guestHome", mapOf("feedKey" to "current"), "memory", emptyList(), "memory")
        while (true) {
            try {
                client.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collectLatest { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) throw IllegalStateException()
                        val rows = (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.map { it.value } ?: return@collectLatest
                        val top = rows.firstOrNull() ?: return@collectLatest
                        val said = top.optString("landing")
                        notice = said.takeIf { it == "cookies" || (it == "offer" && site.account != Account.Member) }.orEmpty()
                        if (site.account == Account.Guest) site.take(rows) { site.account == Account.Guest }
                        else if (said == "guest" || said == "expired") {
                            // The page can draw its signed-out header for a moment while it loads.
                            delay(2500)
                            site.signedOut()
                        }
                    }
                }
            } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
            delay(3000)
        }
    }

    /** The song Spotify says is playing. Losing it must leave everything else usable. */
    private suspend fun current(member: String) {
        try {
            val query = Query("main", "currentTrack", mapOf("feedKey" to "current"), "account", emptyList(), "private")
            client.observeObjects(query, Bounds(0, 1)).use { feed ->
                feed.states.collect { state ->
                    if (state !is FeedState.Rows || state.cached) return@collect
                    val id = state.items.singleOrNull()?.value?.optString("track").orEmpty()
                    if (id != track.orEmpty()) track = id.takeIf { it.isNotEmpty() && client.accountScope("main") == member }
                }
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { track = null }
    }

    private suspend fun albums() {
        while (true) {
            try { client.observeAlbum { album = it } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { album = null }
            delay(5000)
        }
    }

    /**
     * Presses play on Spotify's page for [path], or for one [item] on it, as [member] asked while [press]
     * stands. Without [clean] an earlier press could still start something, so the page is replaced first.
     */
    suspend fun start(path: String, item: String?, member: String, press: Sound.Press, clean: Boolean): Start {
        val live = { press.live && site.holder == member }
        // This page never shows the queue. Playing the song by itself would replace that queue.
        if (path == "/queue") return Start.Refused
        if (!clean && !(live() && alone { load(path) })) return Start.Loud
        if (!settled) return Start.Ask
        if (!live()) return Start.Refused
        if (owner != member) withTimeoutOrNull(25_000) { snapshotFlow { owner }.first { it == member } } ?: return Start.Unproven
        if (at != path && !alone { live() && slide(path) }) {
            if (!live() || !load(path)) return Start.Refused
            if (!settled) return Start.Ask
        }
        press(path, item, member, press)?.let { return it }
        // Spotify draws only part of a long list. The song's own page still plays it.
        if (item == null || !Regex("/(track|episode)/[A-Za-z0-9]{22}").matches(item) || !alone { live() && slide(item) }) return Start.Refused
        val alone = press(item, null, member, press) ?: return Start.Refused
        return if (alone == Start.Playing) Start.Alone else alone
    }

    /** Presses Play in Spotify's own player, for the song [state] was read from. */
    suspend fun resume(state: TransportState, member: String, press: Sound.Press): Start {
        if (!agree(member)) return Start.Unproven
        return again(state, member, press)
    }

    private suspend fun again(state: TransportState, member: String, press: Sound.Press): Start = alone {
        val live = { press.live && owner == member && site.holder == member && site.agreed }
        if (!live()) return@alone Start.Unproven
        if (!press.open()) return@alone Start.Loud
        // Making sure that nothing plays retired the player that was drawn, so the same song is looked up again.
        val now = player.look()?.takeIf { it.item == state.item && !it.playing && it.resume } ?: return@alone Start.Refused
        if (!live() || client.accountScope("main") != member || !press.send()) return@alone Start.Refused
        val done = try { player.press(now) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { true }
        if (!done) { press.unsent(); return@alone Start.Refused }
        listen(state.item, press)
    }

    /** Waits until the page's clock says that something plays, and that it is [wanted]. */
    private suspend fun listen(wanted: String?, press: Sound.Press): Start {
        var other = 0
        val end = withTimeoutOrNull(if (heard) 12_000L else 30_000L) {
            while (true) {
                if (player.sounding()) {
                    press.landed()
                    if (wanted == null || player.item == wanted) return@withTimeoutOrNull Start.Playing
                    if (++other >= 3) return@withTimeoutOrNull Start.Other
                } else {
                    other = 0
                    // The clock lives in Spotify's full player, which stays closed while its page is pressed.
                    if (player.folded) control(JSONObject().put("action", "Open"))
                }
                delay(300)
            }
            @Suppress("UNREACHABLE_CODE") Start.Silent
        } ?: Start.Silent
        if (end != Start.Silent) heard = true
        return end
    }

    /** Null when Spotify shows no button for it. */
    private suspend fun press(path: String, item: String?, member: String, press: Sound.Press): Start? {
        // A song's own page can only play that song. For a list Spotify chooses the first one.
        val wanted = (item ?: path).takeIf { Regex("/(track|episode)/[A-Za-z0-9]{22}").matches(it) }?.substringAfterLast('/')
        val request = JSONObject().put("action", "Ready").put("path", path)
        if (item != null) request.put("item", item)
        repeat(12) {
            if (!press.live || site.holder != member) return Start.Refused
            // Someone else's page must never play for this account.
            if (!agree(member)) return Start.Unproven
            alone<Start?> {
                val live = { press.live && owner == member && site.holder == member && site.agreed }
                val reply = if (live()) control(request) else null
                if (reply?.optBoolean("covered") == true) control(JSONObject().put("action", "Close"))
                if (reply?.optBoolean("ready") != true) return@alone null
                if (!press.open()) return@alone Start.Loud
                // Without an answer the press may still have gone through, so the clock decides.
                if (!tap(path, item, member, press, live)) return@alone Start.Refused
                listen(wanted, press)
            }?.let { return it }
            delay(350)
        }
        return null
    }

    private suspend fun control(input: JSONObject) = try { client.control("main", "playback", input, ControlJson, ControlJson) }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    /** Sends one real press. False when it certainly did not happen. */
    private suspend fun tap(path: String, item: String?, member: String, press: Sound.Press, live: () -> Boolean): Boolean {
        val target = MessageDigest.getInstance("SHA-256").digest((path + " " + item.orEmpty()).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return try {
            if (client.accountScope("main") != member) return false
            val key = Submission("main", "startPlaying", target, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                client.actionRevision("main", "startPlaying", target))
            if (!live() || !press.send()) return false
            // Followed to its end even when it is cancelled here, since only its record says whether it was sent.
            scope.async {
                val status = try { client.perform(key, JSONObject().put("path", path).apply { if (item != null) put("item", item) }, ControlJson).await().status }
                    catch (stop: CancellationException) { throw stop } catch (_: Exception) { client.lookup(key)?.status }
                // A press is never repeated by itself, so its record is done with.
                if (status != null) client.markReviewed(key)
                val sent = status == null || status == "confirmed" || status == "uncertain" || status == "dispatched"
                if (!sent) press.unsent()
                sent
            }.await()
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
    }
}

/** A slow answer outlives one request, so asking again waits for the same one. */
internal suspend fun Session.ask(context: String, visit: Int = 0): String {
    while (true) {
        val reply = try { control(context, "account", JSONObject().put("visit", visit), ControlJson, ControlJson) }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        reply?.optString("state")?.let { return it }
        delay(300)
    }
}
