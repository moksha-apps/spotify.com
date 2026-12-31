package applet

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.*
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Whether the applet may start or change what plays. While this is false nothing here arms, presses or opens the
 * sound, and the page refuses the same commands by itself. Muting and pausing always work.
 */
internal const val PLAYABLE = false

/**
 * Owns the sound of Spotify's page from the press that asks for it until the page is quiet again.
 *
 * The page is silent from the moment it opens. A press by the person makes a [Hold], which lasts for as
 * long as what it started may be heard. While the hold is new the page stays silent: the press is sent,
 * and only once the right song is seen to move does the sound open. Whatever ends the hold ends it for
 * good, and only another press makes a new one.
 *
 * Each hold has a number that only grows. The page knows the number as well and ignores a press, a tap
 * or a control that carries an older one, so nothing that arrives late can do anything.
 *
 * [able] is false in a browser that cannot silence a page. Nothing is started from here then.
 */
internal class Sound(
    private val client: Session, private val scope: CoroutineScope, val able: Boolean, muted: Boolean, private val save: (Boolean) -> Unit,
) {
    internal enum class Phase { Asked, Sent, Heard }

    /** One stretch of sound. */
    internal class Hold(val turn: Int, val wanted: String?, val due: () -> Boolean) {
        /** Until then Spotify's button may be pressed for it. It counts from the tap, whatever is waited for in between. */
        val until = SystemClock.elapsedRealtime() + PRESSABLE
        /** The document it is meant for, once that one has proven whose it is. */
        var page = ""
        var phase by mutableStateOf(Phase.Asked)
        /** When the song that is heard is over, by the phone's clock. It only ever comes closer. */
        var ends = Long.MAX_VALUE
        val over = CompletableDeferred<Unit>()
    }

    /** The person keeps this applet muted. It holds until they say otherwise. */
    var chosen by mutableStateOf(muted); private set
    /** The page that plays is open. Until then nothing can sound, so there is nothing to silence or pause. */
    var here by mutableStateOf(false); private set
    /** Opens that page for whoever needs it, silent. False when it could not be. */
    var bring: suspend () -> Boolean = { false }
    /** The browser confirmed that the page is silent. */
    var silent by mutableStateOf(false); private set
    private var hold by mutableStateOf<Hold?>(null)
    /** The number of the newest hold or stop. A control drawn under another number does nothing. */
    var turn by mutableIntStateOf(0); private set
    /** The page may be heard. */
    val allowed get() = hold?.phase == Phase.Heard
    /** A press that is not heard yet. */
    val pending get() = hold.let { it != null && it.phase != Phase.Heard }
    /** The song or episode that press is for, when it is known. */
    val wanted get() = hold?.wanted
    /** The last stop has not been confirmed. */
    var stopping by mutableStateOf(false); private set
    /** The page is silent, and Spotify still looked as if it plays when the last stop ended. Nothing here can pause that. */
    var unresolved by mutableStateOf(false); private set
    /** Runs whenever a hold ends, and takes back whatever was offered under it. */
    var ended: () -> Unit = {}
    /** Whether the person has Spotify's own page in front, where they may play what they like, silently. */
    var visible: () -> Boolean = { false }
    /** Runs once a stop is confirmed. */
    var quieted: () -> Unit = {}
    /** A mute failed, or with [late] true has not come in time. It waits for nothing here, so that the page can go instead. */
    var lost: (late: Boolean) -> Unit = {}

    private var work: Job? = null
    private var halting: Job? = null
    private var guard: Job? = null
    private val gate = Mutex()
    private var rests = 0
    private var begun = false

    /**
     * A start that may have reached Spotify's [page] and could still play. It goes once the page says that
     * it never landed or that its own item played and stands paused, or when another document took over.
     */
    private class Loose(val turn: Int, val page: String)
    private var loose by mutableStateOf<Loose?>(null)
    val unsettled get() = loose != null
    /** A press was armed in the document that is there now. It lets nothing else be touched, so it has to go before anybody uses it. */
    var sealed by mutableStateOf(false); private set

    /** What one press may do, for as long as it stands. */
    inner class Press internal constructor(private val own: Hold) {
        val turn = own.turn
        val live get() = hold === own && own.due() && (own.phase != Phase.Asked || SystemClock.elapsedRealtime() < own.until)
        /** Nothing has ended the press or taken its place, though its time may be up. */
        val stands get() = hold === own && own.due()
        /** Completes when the press is over. */
        val over: Deferred<Unit> get() = own.over

        /** Makes sure that the page is silent, whatever it does. */
        suspend fun hush() = live && mute() && live

        /** Makes sure that the page is silent and that nothing plays on it. */
        suspend fun ready() = live && mute() && calm() && live

        /** Ties the press to the document [page]. Another document, or a loss of its proof, ends the press from now on. */
        fun bind(page: String): Boolean { if (live) own.page = page; return live }

        /**
         * Tells the page to accept this press until its time is up, and notes it as sent. False when it certainly will
         * not be. [clock] is a last look at the page, so that the page can hold the limit by its own clock.
         */
        suspend fun arm(clock: Sight): Boolean {
            if (!PLAYABLE || !live || !silent || loose != null || clock.page != own.page) return false
            val until = clock.now + (own.until - clock.got)
            sealed = true
            val page = control(JSONObject().put("action", "arm").put("turn", turn).put("page", own.page).put("until", until))?.optString("page").orEmpty()
            if (page != own.page || !live) return false
            loose = Loose(turn, page)
            own.phase = Phase.Sent
            return true
        }

        /** The press certainly never reached Spotify. */
        fun unsent() { if (loose?.turn == turn) loose = null }

        /**
         * Lets the page be heard, once [check] saw what was asked for playing. It is asked last, and once more
         * afterwards. For as long as anything is heard [look] keeps reading what plays.
         */
        suspend fun open(look: suspend () -> Sight?, check: suspend () -> Sight?): Boolean = open(own, look, check)
    }

    private suspend fun open(own: Hold, look: suspend () -> Sight?, check: suspend () -> Sight?): Boolean {
        fun live() = hold === own && own.due()
        // Whatever is asked of the page is asked while it is silent, and a stop never waits for that.
        if (!PLAYABLE || !live() || !silent) return false
        val seen = check() ?: return false
        val opened = withContext(NonCancellable) { gate.withLock {
            // Waiting for the gate counts as well. What was seen too long ago opens nothing.
            val now = SystemClock.elapsedRealtime()
            own.ends = seen.over
            if (!live() || now - seen.asked > FRESH || now >= own.ends - LEAD) return@withLock false
            silent = false
            if (put(false) && live()) {
                own.phase = Phase.Heard
                loose = null
                rests = 0
                true
            } else { shut(); false }
        } }
        if (opened) scope.launch { attend(own, seen, look) }
        // The proof can have ended in the moment between the question and the sound.
        return opened && check() != null && live()
    }

    /**
     * Ends the sound a little before the song is over, by the phone's own clock, whether or not the page still answers.
     * Meanwhile [look] reads the page again and again. A reading can only bring the end closer. One that no longer goes
     * on from what was [seen] at the opening ends the sound at once, and so does a page that has not answered for [FRESH].
     */
    private suspend fun attend(own: Hold, seen: Sight, look: suspend () -> Sight?) = coroutineScope {
        var last = seen
        val reading = launch {
            while (hold === own) {
                delay(TICK)
                val now = look() ?: continue
                if (hold !== own) return@launch
                // Against the opening as well, so that many small stops add up.
                if (!now.follows(last) || !now.follows(seen)) return@launch stop()
                own.ends = minOf(own.ends, now.over)
                last = now
            }
        }
        while (hold === own) {
            val now = SystemClock.elapsedRealtime()
            if (now >= own.ends - LEAD || now - last.asked > FRESH) stop() else delay(minOf(TICK / 5, own.ends - LEAD - now))
        }
        reading.cancel()
    }

    /** Silences a page that has just opened. False when that could not be confirmed. */
    suspend fun begin(): Boolean {
        here = true
        if (!able) return true
        repeat(3) { if (mute()) { begun = true; return true }; delay(150) }
        return false
    }

    /**
     * Runs one press of Play for [wanted]. [clean] is false when an earlier press may still start something,
     * and then the page has to be replaced first. The hold ends unless [run] says that it worked.
     */
    fun play(wanted: String?, due: () -> Boolean, run: suspend (press: Press, clean: Boolean) -> Boolean) {
        if (!PLAYABLE) return
        val before = listOfNotNull(work, halting)
        end()
        halting?.cancel()
        val own = Hold(++turn, wanted, due)
        hold = own
        work = scope.launch {
            var good = false
            try {
                if (!here && !bring()) return@launch
                // The page forgets the press before this one, and then that press is followed to its end.
                val quiet = async { mute() || mute() }
                pause()
                before.joinAll()
                if (!quiet.await()) return@launch
                good = run(Press(own), settle())
            } finally {
                if (hold === own) { if (good && own.phase == Phase.Heard) stopping = false else stop() }
            }
        }
    }

    /** Ends the hold, silences the page at once and pauses what plays on it. */
    fun stop() {
        hold?.takeIf { it.phase == Phase.Heard }?.let { ending = it.ends to SystemClock.elapsedRealtime() }
        end()
        val mine = turn
        stopping = true
        unresolved = false
        halting?.cancel()
        halting = scope.launch {
            if (hush() && turn == mine) { stopping = false; quieted() }
        }
        // It asks the browser for nothing and doesn't wait for the gate, which an unmute that hangs would hold.
        // Pressing Stop again never puts it off.
        if (able && begun && !silent && guard?.isActive != true) guard = scope.launch {
            delay(CUT)
            if (!silent && !allowed) lost(true)
        }
    }

    /** Ends a press that is not heard yet. Music that already plays goes on. */
    fun cancel() { if (pending) stop() }

    /** The page that plays no longer proves whose it is. A press that already relied on it ends too. */
    fun lapse() { if (allowed || hold?.page?.isNotEmpty() == true) stop() }

    private fun end() {
        turn++
        val own = hold
        hold = null
        work?.cancel()
        work = null
        rests = 0
        own?.over?.complete(Unit)
        ended()
    }

    fun choose(quiet: Boolean) {
        chosen = quiet
        save(quiet)
        if (quiet) stop()
    }

    /**
     * What the page itself plays, each time it is read. Null when it does not say, or when what it shows
     * plays somewhere else. That is never a pause here, and [attend] decides about it by itself.
     */
    fun saw(playing: Boolean?) {
        when (playing) {
            true -> {
                rests = 0
                if (hold == null && !stopping && !visible()) if (unresolved && silent) recheck() else stop()
            }
            // Paused, by whatever means. Starting again takes a new press.
            false -> { unresolved = false; if (allowed && ++rests >= 3) stop() }
            null -> Unit
        }
    }

    /** The page is silent and only looks as if it plays. Audio that has turned up there since is paused. */
    private fun recheck() {
        if (halting?.isActive == true) return
        halting = scope.launch { if (pause() != LocalPause.Unresolved) { unresolved = false; quieted() } }
    }

    /** Stops everything and waits for it. True when the page is certainly silent. */
    suspend fun quiet(): Boolean {
        if (hold != null || stopping) stop()
        withTimeoutOrNull(5_000) { snapshotFlow { stopping }.first { !it } }
        return !able || (hold == null && mute())
    }

    /**
     * Another document has proven to be in the page's place, and nothing pressed before can sound in it.
     * It starts silent like the first one. False when that could not be confirmed.
     */
    suspend fun replaced(page: String): Boolean {
        if (loose?.page != page) loose = null
        sealed = false
        if (hold?.page.let { !it.isNullOrEmpty() && it != page }) stop()
        unresolved = false
        return !able || (!allowed && (mute() || mute()))
    }

    /** The session is gone, and its sound with it. */
    fun close() {
        end()
        halting?.cancel()
        guard?.cancel()
        stopping = false
    }

    /**
     * Silences and pauses the page until both are confirmed. It tries quickly at first and then less often.
     * A page that only looks as if it plays, with nothing to pause, stays silent and is left at that.
     */
    private suspend fun hush(): Boolean = coroutineScope {
        if (!here) return@coroutineScope true
        val start = SystemClock.elapsedRealtime()
        var tries = 0
        while (true) {
            val mute = async { mute() }
            val end = pause()
            mute.await()
            val spent = SystemClock.elapsedRealtime() - start
            // An earlier press can still take a moment to show itself.
            if ((silent || !able) && end != LocalPause.Failed && (loose == null || spent > 6_000)) {
                unresolved = end == LocalPause.Unresolved
                return@coroutineScope true
            }
            tries++
            if (spent > 90_000) return@coroutineScope false
            delay(if (tries < 15) 200 else 2_000)
        }
        @Suppress("UNREACHABLE_CODE") false
    }

    /** Whether an earlier press is certainly over. */
    private suspend fun settle(): Boolean {
        pause()
        if (loose == null) return true
        return withTimeoutOrNull(3_000) { while (loose != null) { pause(); if (loose != null) delay(200) }; true } == true
    }

    private suspend fun calm() = withTimeoutOrNull(4_000) {
        while (!idle()) { pause(); delay(200) }
        true
    } == true

    private suspend fun idle() = try { withTimeoutOrNull(2_500) { client.idle() } == true }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }

    /** Pauses the page and disarms every press up to the newest one that is over. */
    private suspend fun pause(): LocalPause {
        if (!here) return LocalPause.Quiet
        val floor = hold?.let { it.turn - 1 } ?: turn
        val reply = try { withTimeoutOrNull(2_500) { client.pauseLocalMedia(floor) } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null } ?: return LocalPause.Failed
        loose?.let { if (it.turn <= floor && (reply.page != it.page || reply.landed != it.turn)) loose = null }
        return reply.end
    }

    private suspend fun control(input: JSONObject) = try { client.control("main", "playback", input, ControlJson, ControlJson) }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }

    private suspend fun mute(): Boolean = withContext(NonCancellable) { gate.withLock {
        // A sound that was opened while this waited belongs to a newer press.
        if (allowed) return@withLock false
        !here || shut()
    } }

    /** One more try for whoever is about to close the page. */
    suspend fun cut() = mute() || allowed

    /** When the song that was heard last is over, and when its sound was told to stop, until that is confirmed. */
    private var ending: Pair<Long, Long>? = null

    /** Until this succeeds [silent] is false, and nothing new is pressed or heard. */
    private suspend fun shut(): Boolean {
        silent = put(true)
        if (silent) ending?.let { (over, asked) ->
            ending = null
            // Milliseconds against the end of the song, and nothing about what it was. Below zero is before it.
            Log.i("MokshaSound", "end asked ${asked - over} silent ${SystemClock.elapsedRealtime() - over}")
        }
        // While the page opens, [begin] tries again by itself and says how it ended.
        if (able && !silent && begun) lost(false)
        return silent
    }

    /** An answer that does not come counts as a failure. */
    private suspend fun put(muted: Boolean) = able && (muted || PLAYABLE) && try { withTimeoutOrNull(1_000) { client.setAudioMuted("main", muted) } == true }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
}

/** How long before the end of a song the page is told to be silent. It is an estimate of what that takes, and has to be measured. */
private const val LEAD = 800L

/** How long a stop may go unconfirmed before the page itself is closed. */
private const val CUT = 1_000L

/** How often the page is read while it is heard. */
private const val TICK = 250L
