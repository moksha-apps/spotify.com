package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

private object ControlJson : Codec<JSONObject> {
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
    val forward: Int, val rewind: Int,
    val next: Boolean, val back: Boolean, val shuffle: String, val repeat: String,
)

private fun TransportState.confirms(action: String, before: TransportState): Boolean {
    if (action == "Play" || action == "Pause") return generation == before.generation && label != action
    if (action == "Shuffle") return generation == before.generation && shuffle.isNotBlank() && shuffle != before.shuffle
    if (action == "Repeat") return generation == before.generation && repeat.isNotBlank() && repeat != before.repeat
    val jump = if (action == "Next") before.forward else -before.rewind
    if (jump != 0) {
        fun seconds(value: String) = value.split(":").fold(0) { total, part -> 60 * total + part.toInt() }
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

private suspend fun Session.readTransport(): TransportState? {
    val result = transport(JSONObject())
    if (!result.has("generation")) return null
    return TransportState(
        result.getString("generation"), result.getString("item"), result.getString("label"),
        result.getString("elapsed"), result.getString("duration"),
        result.optInt("forward"), result.optInt("rewind"),
        result.getBoolean("next"), result.getBoolean("back"),
        result.optString("shuffleLabel"), result.optString("repeatLabel"))
}

@OptIn(ExperimentalCoroutinesApi::class)
@Composable internal fun Transport(client: Session, lifecycle: Lifecycle, quiet: Boolean) {
    var state by remember(client) { mutableStateOf<TransportState?>(null) }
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
                if ((!muted || action == "Pause") && expected == state && !pending && requests.trySend(action to expected).isSuccess) pending = true
            }
            try {
                while (isActive) {
                    val request = kotlinx.coroutines.selects.select<Pair<String, TransportState>?> {
                        requests.onReceive { it }
                        onTimeout(if (state != null) 1000L else if (emptyReads < 3) 1500L else 6000L) { null }
                    }
                    try {
                        if (request != null) {
                            val (action, expected) = request
                            if (muted && action != "Pause") {
                                pending = false
                                continue
                            }
                            val input = JSONObject().put("action", action).put("generation", expected.generation)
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
                        val result = client.readTransport()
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
                        state = result
                        if (result != null) unknown = false
                        if (request != null) pending = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (request != null) {
                            uncertain = true
                            pending = false
                        }
                        emptyReads++
                        state = null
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
                state = null
                pending = false
                requests.close()
            }
        }
    }
    if (unknown) Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText("Playback change unconfirmed. Open the player to check.", Modifier.weight(1f),
            style = TextStyle(Color.White, 14.sp))
        Box(Modifier.clickable(role = Role.Button) { unknown = false }.heightIn(min = 48.dp)
            .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            BasicText("Dismiss", style = TextStyle(Color(0xff50e79a), 15.sp))
        }
    }
    if (uncertain) BasicText("Check playback in Spotify.", style = TextStyle(Color.White, 14.sp))
    val current = state ?: return
    if (current.label != "Pause") return
    Column(Modifier.fillMaxWidth().background(Color(0xff20322a), RoundedCornerShape(18.dp))
        .padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText("${current.elapsed} / ${current.duration}", style = TextStyle(Color.White, 14.sp))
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
                    BasicText(caption, style = TextStyle(if (available && !pending) Color(0xff50e79a)
                        else Color(0xffa1aaa5), 15.sp, FontWeight.Bold))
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
                        BasicText(label, style = TextStyle(Color.White, 14.sp))
                    }
                }
            }
        }
    }
}
