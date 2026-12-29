package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Decides when Spotify's page may be heard. It is silent from the moment it opens, and sound is on only
 * while a press by the person stands: Play on a list, Play in the player, or their yes on Spotify's own
 * page. Everything else ends that press. Time passing or a quiet page never brings the sound back.
 *
 * [able] is false in a browser that cannot silence a page. Nothing is started from here then.
 */
internal class Sound(
    private val client: Session, private val scope: CoroutineScope, val able: Boolean, muted: Boolean, private val save: (Boolean) -> Unit,
) {
    /** The person keeps this applet muted. It holds until they say otherwise. */
    var chosen by mutableStateOf(muted); private set
    /** The browser confirmed that the page is silent. */
    var silent by mutableStateOf(false); private set
    /** A press by the person stands, and its sound is on. */
    var allowed by mutableStateOf(false); private set
    /** A press that has not started anything yet. */
    private var current by mutableStateOf<Press?>(null)
    val pending get() = current != null
    /** Runs whenever a press ends early. */
    var ended: () -> Unit = {}
    /** The page could be neither silenced nor stopped, so it has to go. */
    var lost: () -> Unit = {}
    /** The person has Spotify's own page in front. */
    var visible: () -> Boolean = { false }

    /** The last stop is still being carried out. */
    val stopping get() = halting?.isActive == true
    private var turn = 0
    private var work: Job? = null
    private var halting: Job? = null
    private val gate = Mutex()
    private var attempt = UUID.randomUUID().toString()
    private var rests = 0

    /**
     * A press that may have reached Spotify. It stays noted until what it started was seen and then
     * stopped, or until its page was replaced, because it can still start something later.
     */
    private class Sent { var landed = false }
    private var sent: Sent? = null

    inner class Press(private val mine: Int, private val due: () -> Boolean) {
        private var mark: Sent? = null
        val live get() = mine == turn && current === this && due()

        /** Makes sure that nothing plays, then turns the sound on. False leaves it off. */
        suspend fun open(): Boolean {
            if (!live || !calm()) return false
            return withContext(NonCancellable) { gate.withLock {
                if (!live) return@withLock false
                silent = false
                if (put(false) && live) { allowed = true; true } else { silent = put(true); false }
            } }
        }

        /** Notes the press right before it is sent. False when it was cancelled in the meantime. */
        fun send(): Boolean {
            if (!live || !allowed || sent != null) return false
            mark = Sent().also { sent = it }
            return true
        }

        /** The press certainly never reached Spotify. */
        fun unsent() { if (mark != null && sent === mark) sent = null }
        fun landed() { mark?.landed = true }
    }

    /** Silences a page that has just opened. False when that could not be confirmed. */
    suspend fun begin(): Boolean {
        if (!able) return true
        repeat(3) { if (mute()) return true; delay(150) }
        return false
    }

    /**
     * Runs one press of Play. [clean] is false when an earlier press may still start something, and then
     * the page has to be replaced first. The sound goes off again unless [run] says that it worked.
     */
    fun play(due: () -> Boolean, run: suspend (press: Press, clean: Boolean) -> Boolean) {
        val before = halting
        end()
        val press = Press(turn, due)
        current = press
        work = scope.launch {
            var good = false
            try {
                before?.cancelAndJoin()
                if (!mute() && !mute()) return@launch
                good = run(press, settle())
            } finally {
                if (current === press) { current = null; if (!good || !allowed) stop() }
            }
        }
    }

    /** Ends every press, silences the page at once and pauses what plays on it. */
    fun stop() {
        end()
        halting?.cancel()
        halting = scope.launch {
            mute()
            var last = LocalPause.Failed
            withTimeoutOrNull(if (sent != null) 8_000 else 3_000) {
                while (true) {
                    last = pause()
                    if (sent == null && (last == LocalPause.Paused || (last == LocalPause.Unobserved && silent))) break
                    delay(200)
                }
            }
            if (able && !silent && !mute() && last != LocalPause.Paused) lost()
            else if (!able && last == LocalPause.Failed) lost()
        }
    }

    /** Ends a press that has not started anything yet. Music that already plays goes on. */
    fun cancel() { if (pending) stop() }

    private fun end() {
        turn++
        work?.cancel()
        work = null
        current = null
        allowed = false
        rests = 0
        ended()
    }

    fun choose(quiet: Boolean) {
        chosen = quiet
        save(quiet)
        if (quiet) stop()
    }

    /** The person has Spotify's page in front, hears nothing and wants to. */
    fun allow() {
        if (!able || !visible()) return
        halting?.cancel()
        end()
        if (chosen) { chosen = false; save(false) }
        val mine = turn
        scope.launch {
            gate.withLock {
                if (mine != turn) return@withLock
                silent = false
                if (put(false) && mine == turn && visible()) { allowed = true; sent = null } else silent = put(true)
            }
        }
    }

    /** What the page plays, each time it is read. Null when it does not say. */
    fun saw(playing: Boolean?) {
        if (playing == true) sent?.landed = true
        if (visible()) return
        if (playing == true && !allowed) { if (!pending && !stopping) stop() }
        // Paused from somewhere else. Starting again takes a new press here.
        if (playing == false && allowed && !pending) { if (++rests >= 3) stop() } else rests = 0
    }

    /** A new document took the page's place, and nothing pressed before can sound in it. */
    fun replaced() { sent = null }

    /** Whether an earlier press is certainly over. */
    private suspend fun settle(): Boolean {
        pause()
        if (sent == null) return true
        return withTimeoutOrNull(3_000) { while (sent != null) { pause(); if (sent != null) delay(200) }; true } == true
    }

    private suspend fun calm() = withTimeoutOrNull(4_000) {
        while (!idle()) { pause(); delay(200) }
        true
    } == true

    private suspend fun idle() = try { withTimeoutOrNull(2_500) { client.idle() } == true }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }

    private suspend fun pause(): LocalPause {
        val (end, sounding) = try { withTimeoutOrNull(2_500) { client.pauseLocalMedia(attempt) } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { null } ?: return LocalPause.Failed
        if (sounding) sent?.landed = true
        // Whatever plays after a confirmed pause is a new start and needs its own press.
        if (end == LocalPause.Paused) attempt = UUID.randomUUID().toString()
        // It was heard to start and now nothing plays, so it is over.
        if (end != LocalPause.Failed && !sounding && sent?.landed == true) sent = null
        return end
    }

    private suspend fun mute(): Boolean = withContext(NonCancellable) { gate.withLock { silent = put(true); silent } }

    private suspend fun put(muted: Boolean) = able && try { client.setAudioMuted("main", muted) }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
}
