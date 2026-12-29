package applet

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import org.json.JSONObject

internal object ControlJson : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

private suspend fun Session.transport(input: JSONObject): JSONObject =
    control("main", "playback", input, ControlJson, ControlJson)

internal enum class LocalPause { Paused, Unobserved, Failed }

/**
 * One [attempt] presses Spotify's pause button at most once, however often it is asked. The second value
 * says whether something was playing just before.
 */
internal suspend fun Session.pauseLocalMedia(attempt: String): Pair<LocalPause, Boolean> {
    val reply = transport(JSONObject().put("action", "stopLocal").put("attempt", attempt))
    return when {
        reply.optInt("observed") == 0 -> LocalPause.Unobserved
        reply.optBoolean("paused") -> LocalPause.Paused
        else -> LocalPause.Failed
    } to reply.optBoolean("sounding")
}

/** Whether anything on the page says that it plays, whoever is signed in there. */
internal suspend fun Session.sounding(): Boolean = transport(JSONObject().put("action", "sounding")).optBoolean("sounding")

/** True once the page confirms that nothing on it is playing. */
internal suspend fun Session.idle(): Boolean = transport(JSONObject().put("action", "idle")).optBoolean("idle")

internal data class TransportState(
    val generation: String, val item: String, val label: String, val elapsed: String, val duration: String,
    val forward: Int, val rewind: Int, val title: String, val cover: String, val rate: String, val speeds: List<String>,
    val next: Boolean, val back: Boolean, val shuffle: String, val repeat: String, val canSeek: Boolean, val episode: Boolean,
    val byline: String = "", val resume: Boolean = false,
) {
    val playing get() = label == "Pause"
    val at get() = seconds(elapsed)
    val length get() = seconds(duration).coerceAtLeast(1)
    // The site names what a press will do, so "Turn off" means it is on now.
    val shuffled get() = turnsOff(shuffle)
    /** 0 for no repeat, 1 for the whole list, 2 for this one. */
    val repeats get() = when {
        repeat.isBlank() || repeat.matches(Regex("(?i)(enable|turn on) repeat( all)?|repeat all")) -> 0
        turnsOff(repeat) -> 2
        else -> 1
    }
}

private fun turnsOff(label: String) = label.contains("Disable", true) || label.contains("off", true)

internal fun seconds(value: String) = value.split(":").fold(0) { total, part -> 60 * total + part.toInt() }

private fun TransportState.confirms(action: String, before: TransportState): Boolean {
    if (action.startsWith("Speed:")) return generation == before.generation && rate == action.substringAfter(":")
    if (action.startsWith("Seek:")) return generation == before.generation &&
        kotlin.math.abs(seconds(elapsed) - action.substringAfter(":").toInt()) <= 2
    if (action == "Play" || action == "Pause") return generation == before.generation && label != action
    if (action == "Shuffle") return generation == before.generation && shuffle.isNotBlank() && shuffle != before.shuffle
    if (action == "Repeat") return generation == before.generation && repeat.isNotBlank() && repeat != before.repeat
    val jump = if (action == "Next") before.forward else -before.rewind
    if (jump != 0) {
        val target = (seconds(before.elapsed) + jump).coerceIn(0, seconds(before.duration))
        return generation == before.generation && elapsed != before.elapsed &&
            kotlin.math.abs(seconds(elapsed) - target) <= 2
    }
    if (item != before.item) return true
    if (generation != before.generation) return false
    // Previous can restart the current item instead of selecting another one.
    return action == "Previous" && elapsed in setOf("0:00", "0:01", "0:02") &&
        before.elapsed !in setOf("0:00", "0:01", "0:02")
}

/** What a control shows while the site has not answered yet. It never outlives the request. */
private fun TransportState.hoped(action: String) = when {
    action == "Play" -> copy(label = "Pause")
    action == "Pause" -> copy(label = "Play")
    action.startsWith("Seek:") -> copy(elapsed = clock(action.substringAfter(":").toInt()))
    action.startsWith("Speed:") -> copy(rate = action.substringAfter(":"))
    else -> this
}

internal fun clock(total: Int): String {
    val tail = (total % 60).toString().padStart(2, '0')
    return if (total < 3600) "${total / 60}:$tail" else "${total / 3600}:${(total / 60 % 60).toString().padStart(2, '0')}:$tail"
}

/** The site's own player, read once a second. Every control names the exact player it was drawn for. */
internal class Player(private val client: Session, private val sound: Sound) {
    var devices by mutableStateOf(DeviceControls()); private set
    /** The last state the site confirmed. */
    private var confirmed by mutableStateOf<TransportState?>(null)
    private var asked by mutableStateOf<Pair<String, TransportState>?>(null)
    /** The site answered in a way that does not settle the last change. */
    var uncertain by mutableStateOf(false); private set
    /** The player disappeared before the last change could be checked. */
    var unknown by mutableStateOf(false); private set
    /** Tells the person what a shuffle or repeat press did, once the site agrees. */
    var said: (String) -> Unit = {}
    /** Runs a step on Spotify's page while it is covered and nothing else is moving it. */
    var unseen: suspend (suspend () -> Unit) -> Unit = {}
    /** Whether Spotify's page has proven the account the applet shows. */
    var ours: () -> Boolean = { true }
    /** Asks Spotify's page once more whose it is, right before anything is sent to it. */
    var proven: suspend () -> Boolean = { true }
    /** Play, which goes the same way as every other start. */
    var resuming: (TransportState) -> Unit = {}
    /** Something was playing when the applet last left the front. */
    var interrupted = false
    private var opened = 0L
    /** What the page last named as playing, whoever it belongs to. */
    val item get() = confirmed?.item
    /** Spotify shows only its small bar, which has no clock. */
    var folded = false; private set

    val pending get() = asked != null
    /** A press of Play is on its way, and Pause can still take it back. */
    val starting get() = sound.pending
    /** Something plays that the applet cannot name, because its page has not said whose it is. */
    val unnamed get() = now == null && confirmed?.playing == true
    /** Spotify shows a player, and what is in it stays out of sight until both pages agree on the account. */
    val withheld get() = confirmed != null && !ours()
    /** The clock ticks every second. These two change only with the song and with play and pause. */
    val song by derivedStateOf { now?.item }
    val sounding by derivedStateOf { now?.playing == true }
    val now: TransportState? get() = confirmed?.takeIf { ours() }?.let { state ->
        asked?.takeIf { it.second.generation == state.generation }?.let { state.hoped(it.first) } ?: state
    }
    val summary get() = when {
        confirmed?.playing == true -> "The player and browser clocks match. Check sound on the device."
        devices.output == Output.Unspecified ->
            "Local playback is unconfirmed. Check for a paused item, ad or protected media prompt in Spotify."
        else -> devices.output.detail
    }

    private var requests: Channel<Pair<String, TransportState>>? = null

    fun can(action: String): Boolean {
        // Pausing never waits for an answer to anything else.
        if (action == "Pause") return starting || confirmed?.playing == true
        val state = confirmed?.takeIf { ours() } ?: return false
        if (pending || uncertain || starting) return false
        if (action == "Play") return !state.playing && state.resume
        if (!sound.allowed) return false
        return when (action) {
            "Next" -> state.playing && state.next
            "Previous" -> state.playing && state.back
            "Shuffle" -> state.playing && state.shuffle.isNotBlank()
            "Repeat" -> state.playing && state.repeat.isNotBlank()
            else -> state.playing && if (action.startsWith("Seek")) state.canSeek else state.speeds.isNotEmpty()
        }
    }

    fun send(action: String) {
        if (action == "Pause") {
            asked = confirmed?.takeIf { it.playing }?.let { action to it }
            return sound.stop()
        }
        if (!can(action)) return
        val request = action to (confirmed ?: return)
        if (action == "Play") resuming(request.second)
        else if (requests?.trySend(request)?.isSuccess == true) asked = request
    }

    /** Presses Play once on the exact player [state] was read from. False when it certainly did not happen. */
    suspend fun press(state: TransportState) = client.transport(command("Play", state)).optBoolean("dispatched")

    /** Reads the player at once. Null when it cannot say. */
    suspend fun look(): TransportState? {
        show(try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null })
        return confirmed
    }

    fun dismiss() { unknown = false }

    /** Whether something is playing right now, asked at once and not at the next regular look. */
    suspend fun sounding(): Boolean = look()?.let { it.playing && it.at > 0 } == true

    suspend fun run(lifecycle: Lifecycle) = lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        val inbox = Channel<Pair<String, TransportState>>(Channel.CONFLATED)
        requests = inbox
        try { poll(inbox) } finally {
            requests = null
            interrupted = confirmed?.playing == true
            show(null)
            asked = null
            // Nobody saw what became of the last change, and it is never sent again.
            if (uncertain) { uncertain = false; unknown = true }
            inbox.close()
        }
    }

    private fun show(read: Pair<DeviceControls, TransportState?>?) {
        devices = read?.first ?: DeviceControls()
        confirmed = read?.second
        if (asked?.first == "Pause" && confirmed?.playing != true) asked = null
        sound.saw(confirmed?.playing)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun poll(inbox: Channel<Pair<String, TransportState>>) = coroutineScope {
        var emptyReads = 0
        var awaiting: Pair<String, TransportState>? = null
        var rejected = false
        show(try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null })
        while (isActive) {
            val request = select<Pair<String, TransportState>?> {
                inbox.onReceive { it }
                onTimeout(when {
                    confirmed != null -> 1000L
                    devices.output != Output.Unspecified || emptyReads < 3 -> 1500L
                    else -> 6000L
                }) { null }
            }
            try {
                if (request != null) {
                    val (action, expected) = request
                    if (!sound.allowed || !proven() || !sound.allowed) { if (asked === request) asked = null; continue }
                    rejected = false
                    unknown = false
                    awaiting = request
                    if (client.transport(command(action, expected)).optBoolean("dispatched")) delay(650) else {
                        awaiting = null
                        rejected = true
                        uncertain = true
                    }
                }
                show(read())
                val result = confirmed
                if (request == null && rejected && result != null) { uncertain = false; rejected = false }
                awaiting?.let { (action, expected) ->
                    // A replacement item retires the command without confirming or replaying it.
                    uncertain = result == null || (result.generation == expected.generation && !result.confirms(action, expected))
                    if (!uncertain) awaiting = null
                    if (result != null && result.generation == expected.generation && result.confirms(action, expected)) when (action) {
                        "Shuffle" -> said(if (result.shuffled) "Shuffle on" else "Shuffle off")
                        "Repeat" -> said(when (result.repeats) { 0 -> "Repeat off"; 1 -> "Repeating everything"; else -> "Repeating this one" })
                    }
                }
                emptyReads = if (result == null) emptyReads + 1 else 0
                // A pause that did not take shows what still plays, so it can be asked again.
                if (asked === request || (asked?.first == "Pause" && !sound.stopping)) asked = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (request != null) { uncertain = true; if (asked === request) asked = null }
                emptyReads++
                show(null)
            }
            if (emptyReads >= 3 && (uncertain || awaiting != null)) {
                // Never treat a later player as confirmation of an earlier command.
                awaiting = null
                rejected = false
                uncertain = false
                unknown = true
            }
        }
    }

    private fun command(action: String, expected: TransportState): JSONObject {
        val input = JSONObject().put("action", action.substringBefore(":")).put("generation", expected.generation)
        return when (action.substringBefore(":")) {
            "Seek" -> input.put("expected", action.substringAfter(":"))
            "Speed" -> input.put("previousRate", expected.rate).put("expected", action.substringAfter(":"))
            "Shuffle" -> input.put("expected", expected.shuffle)
            "Repeat" -> input.put("expected", expected.repeat)
            "Next" -> input.put("expected", expected.forward.toString())
            "Previous" -> input.put("expected", expected.rewind.toString())
            else -> input
        }
    }

    private suspend fun read(): Pair<DeviceControls, TransportState?>? {
        val result = withTimeoutOrNull(2500) { client.transport(JSONObject()) } ?: return null
        val output = Output.from(result.optString("output"))
        // The phone layout keeps its clock in the full player, so that one is opened behind the applet.
        folded = result.optBoolean("folded")
        if (folded && SystemClock.elapsedRealtime() - opened > 4000) {
            opened = SystemClock.elapsedRealtime()
            unseen { client.transport(JSONObject().put("action", "Open")) }
        }
        val controls = DeviceControls(output, result.optBoolean("picker"), result.optBoolean("volume"))
        if (!output.allowsClock || !result.has("generation")) return controls to null
        return controls to TransportState(
            result.getString("generation"), result.getString("item"), result.getString("label"),
            result.getString("elapsed"), result.getString("duration"), result.optInt("forward"), result.optInt("rewind"),
            result.optString("title"), result.optString("cover"), result.optString("rate"),
            result.optJSONArray("speeds")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty(),
            result.getBoolean("next"), result.getBoolean("back"),
            result.optString("shuffleLabel"), result.optString("repeatLabel"),
            result.optBoolean("canSeek"), result.optBoolean("episode"), result.optString("byline"), result.optBoolean("resume"))
    }
}

internal val LocalPlayer = staticCompositionLocalOf<Player?> { null }
