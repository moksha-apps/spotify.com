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
 * How pressing play ended. Playing: the item was seen to play and is heard. Unsure: something may have been sent and
 * nobody saw what came of it. Every other end sent nothing. Ask: Android has still to ask about protected audio.
 * Loud: Spotify's page was not ready to be silent, or had to be replaced first. Unproven: whose page it is isn't certain.
 */
internal enum class Start { Playing, Unsure, Refused, Unproven, Ask, Loud }

/** What a start can be asked for: one public song, in the row where a public list shows it. */
private val song = Regex("/track/[A-Za-z0-9]{22}")
private val list = Regex("/(album|artist|playlist)/[A-Za-z0-9]{22}")

/**
 * Spotify's page that plays. Its document asks Android for protected audio as it loads, and moving the
 * page before that is answered loses the question. So it stays where it is until the person has
 * answered, and until then nothing it reports counts as belonging to the account in the lists.
 */
internal class Stage(private val client: Session, private val scope: CoroutineScope, private val sound: Sound, private val asks: Boolean,
    val attempts: Attempts) {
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
    var at = ""; private set
    private val turn = Mutex()

    /** Moves on this page never overlap. */
    suspend fun <T> alone(work: suspend () -> T): T = turn.withLock { work() }

    /** The person has had the page in front and closed it. What they answered there is for the next press to find out. */
    fun settle() { settled = true }

    /** A new document asks Android again and has to prove its account again. */
    private fun fresh(path: String) {
        at = path
        seat++
        settled = !asks
        owner = null
        track = null
        spoke = false
        away = true
        round++
    }

    /** Asks before a page is thrown away on which the person may have left something unfinished. */
    var spare: suspend (lasting: Boolean) -> Boolean = { true }
    /** The person has had this page in front since it loaded. */
    private var used = false
    private var uses = 0

    /** Asks now for a [renew] that follows. Null when the person keeps the page. The answer counts until they use it again. */
    suspend fun consent(): Int? {
        val now = uses
        return if (!used || spare(true)) now else null
    }
    /** The last [load] put another document in place, silent, wherever Spotify then sent it. */
    var replaced = false; private set
    /** Goes up whenever this page may have moved, so that what was checked before counts no more. */
    var seat = 0; private set
    /** Goes up whenever this page loses its proof or gives another one. */
    var proofs by mutableIntStateOf(0); private set

    /**
     * Replaces the page, which is the only way anything here does. What played or was pressed ends with the
     * old document. True only once a new one stands at [path], silent. A [press] that needs the new page
     * keeps its place and nothing else. [allowed] is asked right before the page is sent anywhere. [agreed] is
     * what [consent] gave, for a person who has already been asked.
     */
    suspend fun load(path: String, press: Sound.Press? = null, agreed: Int = -1, allowed: suspend () -> Boolean = { true }): Boolean {
        replaced = false
        if (used && agreed != uses && !spare(false)) return false
        if (!(if (press != null) press.hush() else sound.quiet())) return false
        val old = where(path)?.optString("page").orEmpty()
        val since = System.currentTimeMillis()
        // Asking the person and the page took a while, and the press can be over.
        if (!allowed() || press?.live == false) return false
        away = true
        if (!client.loadPath("main", path)) return false
        fresh("")
        // Asking to go somewhere is not being there. Only another document proves it.
        val page = withTimeoutOrNull(20_000) {
            while (true) {
                delay(250)
                val now = where(path) ?: continue
                val name = now.optString("page")
                if (name.isNotEmpty() && if (old.isEmpty()) now.optLong("born") >= since else name != old) return@withTimeoutOrNull name
            }
            @Suppress("UNREACHABLE_CODE") ""
        } ?: return false
        used = false
        if (!sound.replaced(page)) return false
        replaced = true
        // Spotify can still settle on the address for a moment.
        withTimeoutOrNull(3_000) { while (!stands(path)) delay(250); at = path }
        return at == path
    }

    /** Puts a new document in place of one that takes no touch, before the person gets to see it. */
    suspend fun unseal(path: String) = !sound.sealed || load(path) || replaced

    /** Null when the page can't say, also when it is broken. A broken page has to be replaceable too. */
    private suspend fun where(path: String): JSONObject? = try {
        withTimeoutOrNull(2_000) { control(JSONObject().put("action", "where").put("path", path.substringBefore('?'))) }
    } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    /** Whether the document in place right now is the one for [path]. */
    private suspend fun stands(path: String) = where(path)?.optBoolean("there") == true

    /** Whether Spotify's page stands at [path] right now and proves that it is [member]'s, or nobody's for a guest. */
    suspend fun confirms(path: String, member: String?): Boolean {
        val before = where(path)?.takeIf { it.optBoolean("there") }?.optString("page") ?: return false
        if (withTimeoutOrNull(2_000) { client.accountScope("main") } != member) return false
        // The same page both times, so the account and the place belong together.
        return where(path)?.let { it.optBoolean("there") && it.optString("page") == before } == true
    }

    /** Stays in the same document, so whatever is playing carries on. [allowed] is asked before each try. */
    suspend fun slide(path: String, allowed: suspend () -> Boolean = { true }): Boolean {
        seat++
        // It would keep refusing every touch, also the person's own.
        if (sound.sealed) return false
        repeat(3) {
            if (!allowed()) return false
            away = true
            val there = client.openPath("main", path)
            if (there) { at = path; if (owner == null) round++; return true }
            // Moving away can cost the page its proof just as this is asked.
            if (withTimeoutOrNull(2000) { while (client.accountScope("main") == null) delay(150); true } == null) return false
        }
        return false
    }

    /** Follows a move to [path] that [send] asks of the page itself. True once the page stands there. */
    suspend fun depart(path: String, send: suspend () -> Boolean?): Boolean {
        seat++
        away = true
        val there = send() == true && withTimeoutOrNull(3_000) { while (!stands(path)) delay(100); true } == true
        if (there) at = path
        return there
    }

    /** The person had the page to themselves, so it can be anywhere now. */
    fun returned(login: Boolean) {
        visits++
        owner = null
        track = null
        used = true
        uses++
        away = true
        if (login) return fresh("")
        seat++
        at = ""
        round++
    }

    /** Whose page this is has to be proven again. */
    fun apart() { owner = null; track = null }

    /** Waits until both pages name [member]. Never call it while holding the page, which the proof may need. */
    private suspend fun agree(member: String) =
        withTimeoutOrNull(10_000) { snapshotFlow { owner == member && site.agreed }.first { it } } == true

    suspend fun run() = coroutineScope {
        snapshotFlow { sound.here }.first { it }
        launch { landing() }
        launch { standing() }
        launch { albums() }
        // A page that was out of sight has to name the account again, which is no objection by itself.
        away = true
        var epoch: String? = null
        client.onSignal { event ->
            if (event is SessionSignal.Account && event.context == "main") {
                // Also after its own moves, what this page reports counts as nobody's until it names the account again.
                if (if (event.verified) epoch != null && event.epoch != epoch else epoch != null) proofs++
                if (!event.verified) { apart(); sound.lapse(); if (!away && isActive) silent() }
                else if (event.epoch != epoch) {
                    // A proof that comes without a loss before it has to name the same account.
                    val member = site.holder
                    if (epoch != null) { apart(); launch { if (name() != member) sound.lapse() } }
                    round++
                }
                epoch = event.epoch.takeIf { event.verified }
            }
        }.use {
            launch { watch() }
            snapshotFlow { Triple(settled && !visible, site.holder, round) }.collectLatest { (ready, member) ->
                if (member == null) return@collectLatest
                if (ready) prove(member)
                if (owner == member) current(member)
            }
        }
    }

    /** The page is open. Asking whose it is never opens it. */
    val here get() = sound.here

    /** The account this page itself can prove, or null while it cannot say. */
    suspend fun who(): String? {
        if (!settled || visible || !sound.here) return null
        val visit = visits
        var said: String? = null
        val name = (if (named == visit) client.accountScope("main") else null) ?: alone {
            withContext(NonCancellable) {
                // Asking walks the page to the profile and back.
                away = true
                said = withTimeoutOrNull(16_000) { client.ask("main", if (named == visit) 0 else visit) }
                if (said != "member" || visit != visits) null
                else client.accountScope("main")?.also { named = visit }
            }
        }
        // A page that is slow, or that Moksha has yet to read again, has not said that it knows nobody.
        if (name != null) { spoke = true; away = false } else if (visit == visits && said != null && said != "member") silent()
        return name
    }

    private suspend fun name() = try { withTimeoutOrNull(3_000) { client.accountScope("main") } }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    /** For as long as something is heard, the page keeps having to say whose it is. */
    private suspend fun watch() = snapshotFlow { sound.allowed && !visible }.collectLatest { on ->
        var missed = 0
        while (on) {
            delay(10_000)
            val name = name()
            if (name != null && name == site.holder) missed = 0
            else if (name != null || ++missed >= 2) sound.lapse()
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

    /** Whether the page says that nobody is signed in. Its rows change all the time and say nothing about that. */
    private suspend fun standing() = client.standings("main", "signedOut") { site.told("main", it) }

    /** This page spoke against the account. What it proved before counts no more, and it is asked again from the beginning. */
    fun objected() {
        apart()
        sound.lapse()
        if (site.tenant != null) { visits++; round++ }
    }

    /** This document has named the account by itself. */
    private var spoke = false
    /** The page was sent somewhere or was in the person's hands, which costs it its proof without saying anything. */
    private var away = false

    /** The page has named somebody and now names nobody, though nothing here moved it. */
    private fun silent() {
        if (!spoke || visible) return
        spoke = false
        site.objects("main")
    }

    /** Puts a new document in place for a person who asked for one and [agreed]. False when none came. */
    suspend fun renew(agreed: Int) = try { alone { load("/", agreed = agreed) || replaced } }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }

    /** What covers the page. Guests also get their public rows from here. */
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
     * Presses play on Spotify's page for one song or episode, in the list at [path] or as [item] on it, as [member]
     * asked while [press] stands. One press by the person is one try: whatever takes its document, its account or its
     * time away ends it, and nothing sends it again. Without [clean] an earlier press could still start something,
     * so the page has to be replaced, and then only another press goes on.
     */
    suspend fun start(path: String, item: String?, member: String, press: Sound.Press, clean: Boolean): Start {
        val live = { press.live && site.holder == member }
        // The button of a whole list doesn't say which song it starts, and neither does a page that isn't a list.
        val wanted = item?.takeIf { song.matches(it) && list.matches(path) }
        if (!PLAYABLE || wanted == null) return Start.Refused
        if (attempts.kept()) return Start.Unsure
        suspend fun renewed(): Start {
            alone { live() && load(path, press) }
            return if (!live()) Start.Refused else if (!settled) Start.Ask else Start.Loud
        }
        // A document that a press was armed in takes no other one.
        if (!clean || sound.sealed) return renewed()
        if (!settled) return Start.Ask
        withTimeoutOrNull(PRESSABLE) { snapshotFlow { owner == member || !live() }.first { it } }
        if (!live()) return Start.Refused
        if (owner != member) return Start.Unproven
        if (at != path && !alone { live() && slide(path) }) return renewed()
        if (!agree(member)) return Start.Unproven
        return alone {
            if (!ours(member, press)) return@alone Start.Unproven
            val page = client.sight("main", path, item)?.page.orEmpty()
            if (page.isEmpty() || !press.bind(page) || !press.ready()) return@alone Start.Loud
            var first: Sight? = null
            var key: Submission? = null
            for (look in 1..12) {
                if (!ours(member, press)) return@alone Start.Unproven
                val now = client.sight("main", path, item)
                if (now != null && now.page != page) return@alone Start.Refused
                if (now?.ready != true) { delay(350); continue }
                first = now
                // Whatever comes of it, this is the only time it is sent. The lists' page stays where it is meanwhile.
                key = reserve { tap(now, path, item, member, press) }
                break
            }
            hear(key ?: return@alone Start.Refused, first ?: return@alone Start.Unsure, path, item, wanted, member, press)
        }
    }

    /** Keeps the lists' page where it is while something runs. Null, without running it, when that page is on its way. */
    var reserve: suspend (suspend () -> Submission?) -> Submission? = { it() }

    /** The lists' page names the neutral output for [member] at this moment, and nothing that plays. Its document, or null. */
    private suspend fun neutral(path: String, item: String?, member: String): String? =
        client.sight("browse", path, item)?.takeIf { it.quiet && client.accountScope("browse") == member }?.page

    /** The press stands, and both pages name [member] right now. */
    private fun ours(member: String, press: Sound.Press) = press.live && owner == member && site.holder == member && site.agreed

    /**
     * Opens the sound once [wanted] is seen to play in the very row that [first] saw ready, with one more look at both
     * pages. The one at what plays comes last. Until then it stays silent. Without that proof the start stays unconfirmed.
     */
    private suspend fun hear(key: Submission, first: Sight, path: String, item: String?, wanted: String, member: String, press: Sound.Press): Start {
        val seen = proof(first, wanted, { ours(member, press) }) { client.sight("main", path, item) } ?: return Start.Unsure
        val open = press.open({ client.sight("main", path, item) }) {
            val agreed = neutral(path, item, member) != null && client.accountScope("main") == member
            // The checks before it take time, so only [Sight.follows] ties it to what was seen. Its own age counts at the opening.
            client.sight("main", path, item)?.takeIf { agreed && ours(member, press) && it.at > seen.at && it.follows(seen) }
        }
        // Until it is really heard the start stays kept, whatever was seen before.
        if (!open) return Start.Unsure
        attempts.end(key)
        return Start.Playing
    }

    private suspend fun control(input: JSONObject) = try { client.control("main", "playback", input, ControlJson, ControlJson) }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    /**
     * Sends one real press, and gives the key it is kept under. Null when it certainly never reached Spotify. It is
     * followed to its end even when it is cancelled here, since only its record says whether it was sent. Until then
     * nothing else gets the page.
     */
    private suspend fun tap(first: Sight, path: String, item: String?, member: String, press: Sound.Press): Submission? = withContext(NonCancellable) {
        val target = MessageDigest.getInstance("SHA-256").digest((path + " " + item.orEmpty()).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val key = try {
            if (client.accountScope("main") != member) return@withContext null
            Submission("main", "startPlaying", target, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                client.actionRevision("main", "startPlaying", target))
        } catch (_: Exception) { return@withContext null }
        val beside = neutral(path, item, member)
        if (!PLAYABLE || beside.isNullOrEmpty() || !ours(member, press)) return@withContext null
        // A note that may be there without being whole goes again. Nothing was sent, and no other note is touched.
        if (!attempts.begin(key)) { attempts.end(key); return@withContext null }
        // The lists' page is asked again, and the page's own clock last, since the time that is left is told in that clock.
        val clock = if (neutral(path, item, member) == beside && ours(member, press)) client.sight("main", path, item) else null
        if (clock?.ready != true || !clock.beside(first) || !ours(member, press) || !press.arm(clock) || !press.live) {
            press.unsent()
            attempts.end(key)
            return@withContext null
        }
        val status = try {
            val input = JSONObject().put("path", path).put("turn", press.turn)
            if (item != null) input.put("item", item)
            val handle = client.perform(key, input, ControlJson)
            val watch = launch {
                press.over.await()
                try { handle.cancel() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
            }
            try { handle.await().status } finally { watch.cancel() }
        } catch (_: Exception) { try { client.lookup(key)?.status } catch (_: Exception) { null } }
        // A press is never repeated by itself, so Moksha's own record of it is done with.
        if (status != null) try { client.markReviewed(key) } catch (_: Exception) { }
        // Only these two say that no touch went out. Anything else, and no answer at all, may have reached Spotify.
        if (status != "cancelled" && status != "rejected") return@withContext key
        press.unsent()
        attempts.end(key)
        null
    }
}

/** The page's own word on its account, as soon as it has one: "member", "guest", "broken", or "waiting" after a while. */
internal suspend fun Session.news(context: String): String {
    while (true) {
        val reply = try { control(context, "account", JSONObject().put("news", true), ControlJson, ControlJson) }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        reply?.optString("state")?.let { return it }
        // No document answers yet.
        delay(100)
    }
}

/** Runs [work] and gives it up as soon as [over] ends. Null then. */
internal suspend fun <T> unless(over: suspend () -> Unit, work: suspend () -> T): T? = coroutineScope {
    val job = async { work() }
    val end = launch { over(); job.cancel() }
    try { job.await() } catch (stop: CancellationException) { currentCoroutineContext().ensureActive(); null } finally { end.cancel() }
}

/**
 * What a page says about its account: "guest", "expired", "clear", or "unknown" while it is still loading. [count]
 * is how often the document [page] has said that nobody is signed in, and [kind] what it said the last time. The
 * count never goes down, so a denial that was taken back at once is still in whatever is heard next. [claim] numbers
 * the account the page names, and is 0 while it names none. Only an answer to a question carries it.
 */
internal class Word(val state: String, val count: Int, val kind: String, val page: String, val claim: Int = 0) {
    constructor(from: JSONObject) : this(from.optString("state"), from.optInt("count"), from.optString("kind"), from.optString("page"), from.optInt("claim"))
    val against get() = state == "guest" || state == "expired"
}

/** What the page says at this moment. */
internal suspend fun Session.standing(context: String): Word =
    Word(control(context, "account", JSONObject().put("standing", true), ControlJson, ControlJson))

/**
 * Asks the page to go to a search. The page checks in the same step that it is still the document [word] came from,
 * with the same account, and that the request isn't old. False when it stayed, null when nothing says what it did.
 */
internal suspend fun Session.depart(context: String, path: String, word: Word): Boolean? = try {
    val to = JSONObject().put("path", path).put("page", word.page).put("claim", word.claim).put("before", System.currentTimeMillis() + 2_000)
    control(context, "account", JSONObject().put("depart", to), ControlJson, ControlJson).optBoolean("moved")
} catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

/** Tells [heard] each time that changes, as soon as the page shows it. */
internal suspend fun Session.standings(context: String, feed: String, heard: (Word) -> Unit) {
    val query = Query(context, feed, mapOf("feedKey" to "current"), "memory", emptyList(), "memory")
    while (true) {
        try {
            observeObjects(query, Bounds(0, 1)).use { rows ->
                rows.states.collect { state ->
                    if (state is FeedState.Closed || state is FeedState.Failed) throw IllegalStateException()
                    (state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value?.let(::Word)?.takeIf { it.state.isNotEmpty() }?.let(heard)
                }
            }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
        delay(1000)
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
