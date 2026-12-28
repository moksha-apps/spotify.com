package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.onTimeout
import org.json.JSONObject

internal object ControlJson : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

private suspend fun Session.transport(input: JSONObject): JSONObject =
    control("main", "playback", input, ControlJson, ControlJson)

internal enum class LocalPause { Paused, Unobserved, Failed }

internal suspend fun Session.pauseLocalMedia(): LocalPause {
    val reply = transport(JSONObject().put("action", "stopLocal"))
    return when {
        reply.optInt("observed") == 0 -> LocalPause.Unobserved
        reply.optBoolean("paused") -> LocalPause.Paused
        else -> LocalPause.Failed
    }
}

private data class TransportState(
    val generation: String, val item: String, val label: String, val elapsed: String, val duration: String,
    val forward: Int, val rewind: Int, val title: String, val cover: String, val rate: String, val speeds: List<String>,
    val next: Boolean, val back: Boolean, val shuffle: String, val repeat: String, val canSeek: Boolean, val episode: Boolean,
)

private fun seconds(value: String) = value.split(":").fold(0) { total, part -> 60 * total + part.toInt() }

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

private data class PlayerSnapshot(val devices: DeviceControls = DeviceControls(), val player: TransportState? = null) {
    val summary get() = when {
        player?.label == "Pause" -> "The player and browser clocks match. Check sound on the device."
        devices.output == Output.Unspecified -> "Local playback is unconfirmed. Check for a paused item, ad or protected media prompt in Spotify."
        else -> devices.output.detail
    }
}

internal val LocalPlayerSummary = compositionLocalOf { "" }

private suspend fun Session.readTransport(): PlayerSnapshot {
    val result = withTimeoutOrNull(2500) { transport(JSONObject()) } ?: return PlayerSnapshot()
    val output = Output.from(result.optString("output"))
    val devices = DeviceControls(output, result.optBoolean("picker"), result.optBoolean("volume"))
    if (!output.allowsClock || !result.has("generation")) return PlayerSnapshot(devices)
    return PlayerSnapshot(devices, TransportState(
        result.getString("generation"), result.getString("item"), result.getString("label"),
        result.getString("elapsed"), result.getString("duration"),
        result.optInt("forward"), result.optInt("rewind"),
        result.optString("title"), result.optString("cover"), result.optString("rate"),
        result.optJSONArray("speeds")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty(),
        result.getBoolean("next"), result.getBoolean("back"),
        result.optString("shuffleLabel"), result.optString("repeatLabel"), result.optBoolean("canSeek"), result.optBoolean("episode")))
}

@OptIn(ExperimentalCoroutinesApi::class)
@Composable internal fun Transport(
    client: Session, lifecycle: Lifecycle, quiet: Boolean, remaining: Int,
    timer: (Int) -> Unit, report: (String) -> Unit, open: () -> Unit,
) {
    var expanded by remember(client) { mutableStateOf(false) }
    var snapshot by remember(client) { mutableStateOf(PlayerSnapshot()) }
    SideEffect { report(snapshot.summary) }
    var uncertain by remember(client) { mutableStateOf(false) }
    var unknown by remember(client) { mutableStateOf(false) }
    var pending by remember(client) { mutableStateOf(false) }
    var sendCommand by remember(client) { mutableStateOf<((String, TransportState) -> Unit)?>(null) }
    val muted by rememberUpdatedState(quiet)
    var awaiting by remember(client) { mutableStateOf<Pair<String, TransportState>?>(null) }
    var rejected by remember(client) { mutableStateOf(false) }
    LaunchedEffect(client, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var emptyReads = 0
            val requests = kotlinx.coroutines.channels.Channel<Pair<String, TransportState>>(1)
            sendCommand = { action, expected ->
                if ((!muted || action == "Pause") && expected == snapshot.player && !pending && requests.trySend(action to expected).isSuccess) pending = true
            }
            try {
                snapshot = try { client.readTransport() } catch (e: CancellationException) { throw e } catch (_: Exception) { PlayerSnapshot() }
                while (isActive) {
                    val request = kotlinx.coroutines.selects.select<Pair<String, TransportState>?> {
                        requests.onReceive { it }
                        onTimeout(when {
                            snapshot.player != null -> 1000L
                            snapshot.devices.output != Output.Unspecified || emptyReads < 3 -> 1500L
                            else -> 6000L
                        }) { null }
                    }
                    try {
                        if (request != null) {
                            val (action, expected) = request
                            if (muted && action != "Pause") {
                                pending = false
                                continue
                            }
                            val input = JSONObject().put("action", action).put("generation", expected.generation)
                            if (action.startsWith("Seek:")) input.put("action", "Seek").put("expected", action.substringAfter(":"))
                            if (action.startsWith("Speed:")) input.put("action", "Speed")
                                .put("previousRate", expected.rate).put("expected", action.substringAfter(":"))
                            if (action == "Shuffle") input.put("expected", expected.shuffle)
                            if (action == "Repeat") input.put("expected", expected.repeat)
                            if (action == "Next") input.put("expected", expected.forward.toString())
                            if (action == "Previous") input.put("expected", expected.rewind.toString())
                            rejected = false
                            unknown = false
                            awaiting = request
                            val sent = client.transport(input).optBoolean("dispatched")
                            if (sent) delay(650) else {
                                awaiting = null
                                rejected = true
                                uncertain = true
                            }
                        }
                        snapshot = client.readTransport()
                        val result = snapshot.player
                        if (request == null && rejected && result != null) {
                            uncertain = false
                            rejected = false
                        }
                        awaiting?.let { (action, expected) ->
                            // A replacement item retires the command without confirming or replaying it.
                            uncertain = result == null || (result.generation == expected.generation &&
                                !result.confirms(action, expected))
                            if (!uncertain) awaiting = null
                        }
                        emptyReads = if (result == null) emptyReads + 1 else 0
                        if (request != null) pending = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (request != null) {
                            uncertain = true
                            pending = false
                        }
                        emptyReads++
                        snapshot = PlayerSnapshot()
                    }
                    if (emptyReads >= 3 && (uncertain || awaiting != null)) {
                        // Never treat a later player as confirmation of an earlier command.
                        awaiting = null
                        rejected = false
                        uncertain = false
                        unknown = true
                    }
                }
            } finally {
                sendCommand = null
                snapshot = PlayerSnapshot()
                pending = false
                requests.close()
            }
        }
    }
    if (unknown) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Playback change unconfirmed. Open the player to check.", Modifier.weight(1f),
            style = TextStyle(colors.ink, 14.sp))
        Box(Modifier.clickable(role = Role.Button) { unknown = false }.heightIn(min = 48.dp)
            .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("Dismiss", style = TextStyle(colors.accent, 15.sp))
        }
    }
    if (uncertain) Text("Check playback in Spotify.", style = TextStyle(colors.ink, 14.sp))
    val current = snapshot.player?.takeIf { it.label == "Pause" }
    val devices = snapshot.devices
    if (remaining > 0 && !devices.output.allowsClock) LaunchedEffect(devices.output) { timer(0) }
    if (!expanded && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) return
    Row(Modifier.fillMaxWidth().background(colors.tile).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Link(if (current == null) devices.output.title else current.title.ifBlank { current.elapsed + " / " + current.duration }) { expanded = true }
        }
        if (remaining > 0) Link("Cancel " + remaining + "m") { timer(0) }
        if (current != null && !pending && !uncertain) Link("Pause") { sendCommand?.invoke("Pause", current) }
        else Link("Open", open)
    }
    if (!expanded) return
    Dialog(onDismissRequest = { expanded = false }) {
        Column(Modifier.fillMaxWidth().background(colors.bar, colors.shape)
            .verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title(if (current == null) devices.output.title else "Now playing")
            if (current == null) {
                Note(snapshot.summary)
            } else {
                if (current.cover.isNotBlank()) Cover(current.cover, 148.dp)
                if (current.title.isNotBlank()) Title(current.title, size = 18)
                Note(current.elapsed + " / " + current.duration)
                if (current.canSeek && !quiet) {
                    var position by remember(current.generation) { mutableStateOf("") }
                    FilterField(position, "Jump to m:ss") { position = it.take(7) }
                    val target = position.takeIf { it.matches(Regex("[0-9]{1,4}:[0-5][0-9]")) }?.let(::seconds)
                    if (target != null && target < seconds(current.duration) && !pending && !uncertain) {
                        Link("Jump to " + position) { sendCommand?.invoke("Seek:" + target, current); position = "" }
                    } else if (position.isNotEmpty()) Note("Enter minutes and seconds within this item.")
                }
                if (!uncertain) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        for ((action, available) in listOf("Previous" to current.back, current.label to true, "Next" to current.next)) {
                            if (quiet && action != "Pause") continue
                            Box(Modifier.weight(1f).clickable(enabled = available && !pending, role = Role.Button) { sendCommand?.invoke(action, current) }
                                .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                val caption = when {
                                    action == "Next" && current.forward > 0 -> "+${current.forward}s"
                                    action == "Previous" && current.rewind > 0 -> "−${current.rewind}s"
                                    else -> action
                                }
                                Text(caption, style = TextStyle(if (available && !pending) colors.accent
                                    else colors.muted, 15.sp, FontWeight.Bold))
                            }
                        }
                    }
                    if (!quiet && (current.shuffle.isNotBlank() || current.repeat.isNotBlank())) {
                        Row(Modifier.fillMaxWidth()) {
                            for ((action, label) in listOf("Shuffle" to current.shuffle, "Repeat" to current.repeat)) {
                                if (label.isBlank()) continue
                                Box(Modifier.weight(1f)
                                    .clickable(enabled = !pending, role = Role.Button) { sendCommand?.invoke(action, current) }
                                    .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = TextStyle(colors.ink, 14.sp))
                                }
                            }
                        }
                    }
                }
                if (current.episode && !quiet) {
                    if (!pending && !uncertain && current.speeds.isNotEmpty()) {
                        Title("Playback speed", size = 18)
                        Choices(current.speeds.map { it + "×" }, current.rate + "×") {
                            val rate = it.removeSuffix("×")
                            if (rate != current.rate) sendCommand?.invoke("Speed:" + rate, current)
                        }
                    } else if (current.rate.toDoubleOrNull() != null) Note("Speed · " + current.rate + "×")
                    Title("Sleep timer", size = 18)
                    if (remaining > 0) Link("Cancel timer · " + remaining + " min") { timer(0) }
                    else Choices(listOf("5 min", "15 min", "30 min", "60 min"), "") {
                        timer(it.substringBefore(" ").toInt())
                    }
                    Note("Pauses local audio only. Leaving the app cancels the timer and requests pause.")
                }
            }
            if (uncertain) Note("Check the last change in Spotify before trying again.")
            if (devices.hint.isNotEmpty()) Note(devices.hint)
            if (current == null && !devices.output.allowsClock) Note("Local controls are off. Opening Spotify won’t retry a transfer.")
            Link("Open Spotify player") { expanded = false; open() }
            Link("Close") { expanded = false }
        }
    }
}
