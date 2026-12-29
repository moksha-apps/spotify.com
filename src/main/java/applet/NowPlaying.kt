package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope

/** The sleep timer choice that waits for the song or episode instead of a clock. */
internal const val END = -1

/** A start that may have reached Spotify and was not seen to play here. */
internal const val UNSURE = "Playback couldn’t be confirmed. Check Spotify on your devices."

/** What the player needs from the activity around it. */
internal class PlayerActions(
    val stops: String, val timer: (Int) -> Unit, val quiet: Boolean, val unmute: () -> Unit,
    val site: () -> Unit, val queue: (() -> Unit)?, val about: (TransportState) -> Unit,
    /** Asks again for what was chosen and didn't start. */
    val again: (() -> Unit)? = null,
    /** Opens the page of the episode that is playing, with its chapters and transcript. */
    val notes: ((TransportState) -> Unit)? = null,
    /** What kind of thing didn't start, for [again]. Empty for a whole list. */
    val missed: String = "",
    /** The kind and name of the list a song plays from, when that is certain. */
    val from: (TransportState) -> Pair<String, String>? = { null },
    /** The sleep timer's choice in minutes, [END], or 0. */
    val sleep: Int = 0,
)

/** How far the full player is open, from 0 (a bar above the tabs) to 1. One value moves everything. */
internal class PlayerDoor(scope: CoroutineScope) {
    val open = Slide(0f, scope)
    /** Where it stands or is going, which is also where a drag that is taken away returns to. */
    private var goal by mutableFloatStateOf(0f)
    val lowering get() = goal == 0f
    private var taken = false
    /** A finger is pulling the player out of the bar, so the bar keeps that finger. */
    var held by mutableStateOf(false)
    /** Nothing plays, so there is nothing to open. */
    var empty = false
    var tall by mutableIntStateOf(1)
    var small by mutableStateOf(Rect.Zero)
    var large by mutableStateOf(Rect.Zero)
    val shut by derivedStateOf { open.value == 0f }
    val full by derivedStateOf { open.value > .5f }
    /** The player hides everything under it. */
    val whole by derivedStateOf { open.value >= 1f }
    val between by derivedStateOf { open.value > 0f && open.value < 1f }

    fun raise() { goal = if (empty) 0f else 1f; open.to(goal) }
    fun lower() { goal = 0f; open.to(goal) }
    fun settle() = open.to(goal)
    /** The system took the finger away, or a new one came down. */
    fun taken(yes: Boolean) { taken = yes; if (yes && between) open.to(goal) }
    fun drag(by: Float) { if (!empty) open.set(open.value - by / tall) }
    fun release(speed: Float) {
        if (taken) return open.to(goal)
        val up = !empty && if (kotlin.math.abs(speed) > 900f) speed < 0 else open.value > .5f
        goal = if (up) 1f else 0f
        open.to(goal, speed = -speed / tall)
    }
}

@Composable internal fun rememberPlayerDoor(): PlayerDoor {
    val scope = rememberCoroutineScope()
    return remember { PlayerDoor(scope) }
}

@Composable private fun Modifier.pull(door: PlayerDoor, bar: Boolean = false): Modifier {
    DisposableEffect(door) { onDispose { if (bar) door.held = false } }
    return taken(door::taken).draggable(rememberDraggableState { door.drag(it) }, Orientation.Vertical,
        onDragStarted = { if (bar) door.held = true }, onDragStopped = { door.held = false; door.release(it) })
}

/** The night bar above the tabs. It is the same surface that becomes the full player. */
@Composable internal fun MiniPlayer(player: Player, door: PlayerDoor, visited: Boolean, actions: PlayerActions) {
    val now = player.now
    val withheld = player.withheld
    val elsewhere = now == null && !withheld && player.devices.output != Output.Unspecified
    // Spotify's small bar says too little to read, so this says only where to look.
    val folded = now == null && !withheld && !elsewhere && player.devices.folded
    if (now == null && !elsewhere && !folded && !visited && !player.unknown && !player.starting && !player.stopping && !player.open && !player.unsettled && !player.unsure && !withheld) return
    Column(Modifier.fillMaxWidth().background(Night.page)) {
        val moved = animateFloatAsState(if (now == null) 0f else now.at / now.length.toFloat(),
            if (reducedMotion()) snap() else tween(if (now?.playing == true) 1000 else Motion.STATE, easing = LinearEasing), label = "elapsed")
        if (now != null) Canvas(Modifier.fillMaxWidth().height(3.dp)) {
            drawRect(Night.line); drawRect(Night.accent, size = Size(size.width * moved.value, size.height))
        }
        val note = when {
            player.starting -> "Press pause to stop it"
            player.stopping -> "Stopping…"
            player.unsure -> UNSURE
            player.unresolved -> "Silent here, still playing on Spotify"
            player.uncertain || player.unknown -> "Check the last change in Spotify"
            actions.quiet -> "This applet is muted"
            player.unsettled && !player.open -> "Spotify may still start the last song"
            withheld -> "Waiting for Spotify to confirm your account"
            now == null && player.open -> "Press pause to stop it"
            folded -> "Not available here. Open it on Spotify."
            now == null -> player.devices.output.detail
            actions.stops.isNotEmpty() -> "Stops ${actions.stops}"
            now.byline.isNotEmpty() -> now.byline
            else -> "${now.elapsed} of ${now.duration}"
        }
        Row(Modifier.fillMaxWidth().then(if (now == null) Modifier else Modifier.pull(door, bar = true))
            .press(if (now == null) "Open the Spotify player" else "Open the player", sink = false) {
                if (now == null) actions.site() else door.raise()
            }.heightIn(min = 61.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (now != null) Box(Modifier.size(44.dp).onGloballyPositioned { if (door.shut) door.small = it.boundsInRoot() }) {
                if (door.shut) Cover(now.cover, 44.dp, name = now.title)
            }
            else Glyph(if (elsewhere) Icon.Speaker else Icon.Note, Night.accent, Modifier.padding(horizontal = 10.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                // A title that has to go is gone at once. Only one song's name fades into the next.
                key(now == null) { AnimatedContent(if (player.starting && now == null) "Starting" else now?.title?.ifBlank { "Now playing" }
                    ?: if (player.unnamed) "Something is playing" else if (withheld) "Spotify’s player" else player.devices.output.title,
                    transitionSpec = { Motion.swap() }, label = "title") {
                    Text(it, style = TextStyle(Night.text, 14.sp, FontWeight.Bold, lineHeight = 18.sp), maxLines = 1)
                } }
                Text(note, style = small(Night.muted), maxLines = if (note == UNSURE) 2 else 1)
            }
            when {
                // Whatever else there is to say, what sounds or is about to can always be stopped here.
                player.can("Pause") -> IconButton(Icon.Pause, "Pause", tint = Night.text) { player.pause() }
                player.unknown -> IconButton(Icon.Close, "Dismiss", tint = Night.muted) { player.dismiss() }
                now != null && (now.resume || player.pending) -> IconButton(Icon.Play, "Play", tint = Night.text,
                    enabled = player.can("Play")) { player.send("Play", now) }
                else -> IconButton(Icon.Out, "Open the Spotify player", tint = Night.text, action = actions.site)
            }
        }
    }
}

/** The full player. It slides out of the bar, and the cover travels between the two. */
@Composable internal fun FullPlayer(player: Player, door: PlayerDoor, actions: PlayerActions, covered: () -> Boolean) {
    val latest = player.now
    var kept by remember { mutableStateOf(latest) }
    val starting = player.starting && latest == null
    val withheld = player.withheld || starting
    val open = player.open && latest == null
    // The last song stays while the page slides away, and for as long as it is still this account's.
    if (latest != null) kept = latest else if (withheld || open || !player.owned) kept = null
    val empty = latest == null && !withheld && !open
    SideEffect { door.empty = latest == null }
    LaunchedEffect(empty) { if (empty && !door.shut) door.lower() }
    val still = reducedMotion()
    Box(Modifier.fillMaxSize().onSizeChanged { door.tall = it.height.coerceAtLeast(1) }) {
        val now = kept
        if (door.shut) return@Box
        var from by remember { mutableFloatStateOf(1f) }
        BackGesture(true, { if (!still && !door.lowering) door.open.set(from * (1f - it * .25f)) }, door::settle, { from = door.open.value }, door::lower)
        Box(Modifier.fillMaxSize().graphicsLayer {
            if (still) alpha = door.open.value else translationY = size.height * (1f - door.open.value)
        }.inert { door.lowering || covered() }.background(Night.page).pointerInput(Unit) { detectTapGestures { } }
            .semantics { paneTitle = "Player" }) { if (now == null) Withheld(player, door, if (starting) "Starting" else if (withheld) "Waiting for Spotify to confirm your account" else if (open) "Something is playing" else "") else NightPage(player, now, door, actions) }
        if (now == null) return@Box
        // While the page moves, one floating copy of the cover stands in for both.
        if (door.between && !still && door.small != Rect.Zero && door.large != Rect.Zero) {
            val density = LocalDensity.current
            Box(Modifier.graphicsLayer {
                val at = lerp(door.small, door.large, door.open.value)
                translationX = at.left; translationY = at.top
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = at.width / door.large.width; scaleY = scaleX
            }) { Cover(now.cover, with(density) { door.large.width.toDp() }, name = now.title, large = true) }
        }
    }
}

/** The open player while a press is on its way or the two pages do not agree on the account. Pausing always works. */
@Composable private fun Withheld(player: Player, door: PlayerDoor, title: String) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally) {
    Row(Modifier.fillMaxWidth().pull(door).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(Icon.Down, "Close the player", tint = Night.text, action = door::lower)
    }
    Spacer(Modifier.weight(1f))
    Text(title, Modifier.padding(horizontal = 24.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite },
        TextStyle(Night.text, 18.sp, FontWeight.Bold, lineHeight = 24.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
    if (player.can("Pause")) Text("Press pause to stop it.", Modifier.padding(top = 6.dp, bottom = 24.dp), small(Night.muted))
    if (player.can("Pause")) PlayButton(true, "Pause", 72.dp, Night.accent, Night.onAccent) { player.pause() }
    Spacer(Modifier.weight(1f))
}

@Composable private fun NightPage(player: Player, now: TransportState, door: PlayerDoor, actions: PlayerActions) {
    val over = LocalOverlay.current
    val still = reducedMotion()
    var scrub by remember(now.generation) { mutableStateOf<Float?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val short = maxHeight < 640.dp
        val side = minOf(maxWidth - 48.dp, maxOf(maxHeight - 356.dp, maxHeight * .36f), 420.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().pull(door).heightIn(min = 56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icon.Down, "Close the player", tint = Night.text, action = door::lower)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val from = actions.from(now)
                    Text(if (from != null) "Playing from ${from.first}" else if (now.episode) "Playing an episode" else "Playing a song", style = small(Night.muted))
                    Text(from?.second ?: player.devices.output.title.takeIf { player.devices.output == Output.Here } ?: "On this phone",
                        style = small(Night.text, FontWeight.Bold), maxLines = 1)
                }
                IconButton(Icon.More, "More for ${now.title}", tint = Night.text) { actions.about(now) }
            }
            Box(Modifier.pull(door).padding(top = 8.dp).size(side).onGloballyPositioned {
                if (door.open.value == 1f || door.large == Rect.Zero) door.large = it.boundsInRoot()
                    .let { at -> at.translate(0f, -(1f - door.open.value) * door.tall) }
            }, contentAlignment = Alignment.Center) {
                // While it moves, the floating copy stands in for this one.
                if (still || !door.between || door.small == Rect.Zero || door.large == Rect.Zero) Box(Modifier.graphicsLayer { alpha = if (scrub != null) .12f else 1f }) {
                    AnimatedContent(now.cover to now.title, transitionSpec = { Motion.swap() }, label = "cover") { (art, name) ->
                        Cover(art, side, name = name, large = true)
                    }
                }
                scrub?.let { at ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(clock((at * now.length).toInt()), style = TextStyle(Night.text, 44.sp, fontFamily = Mono))
                        Text("of ${now.duration}", style = mono(Night.muted))
                    }
                }
            }
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
                AnimatedContent(now.title to now.byline, Modifier.padding(top = 20.dp), transitionSpec = { Motion.swap() }, label = "song") { (title, by) ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(title.ifBlank { "Now playing" }, Modifier.semantics { heading() },
                            TextStyle(Night.text, 22.sp, FontWeight.Bold, lineHeight = 28.sp), maxLines = 2)
                        if (by.isNotEmpty()) Text(by, Modifier.padding(top = 2.dp), body(Night.muted), maxLines = 1)
                    }
                }
                if (now.episode && now.item.isNotEmpty()) actions.notes?.let { open ->
                    Box(Modifier.press(null) { open(now) }.heightIn(min = 44.dp), Alignment.CenterStart) {
                        Text("Chapters and transcript", style = small(Night.accent, FontWeight.Bold))
                    }
                }
                if (actions.stops.isNotEmpty()) Row(Modifier.padding(top = 10.dp).press("Change the sleep timer") { sleepSheet(over, actions) },
                    Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Glyph(Icon.Moon, Night.accent, size = 16.dp)
                    Text("Stops ${actions.stops}", style = mono(Night.accent))
                }
                Timeline(now, player.can("Seek"), scrub, { scrub = it }) { player.send("Seek:$it", now) }
                Controls(player, now)
                Trouble(player, actions)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().widthIn(max = 460.dp).padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 4.dp)
                .hairline(Night.line, true).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).press("Choose where it plays") { deviceSheet(over, player, actions) }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Glyph(if (player.devices.output == Output.Here) Icon.Phone else Icon.Device, Night.accent, size = 20.dp)
                    Text(if (player.devices.output == Output.Here) "This phone" else "Devices", style = small(Night.accent, FontWeight.Bold), maxLines = 1)
                }
                if (now.episode && now.speeds.isNotEmpty()) Box(Modifier.semantics { contentDescription = "Speed, ${now.rate} times" }
                    .press(null, player.can("Speed")) { speedSheet(over, player) }.size(48.dp), contentAlignment = Alignment.Center) {
                    Text("${now.rate}×", style = TextStyle(Night.text, 14.sp, FontWeight.Bold))
                }
                IconButton(Icon.Moon, "Sleep timer", tint = if (actions.stops.isNotEmpty()) Night.accent else Night.text, size = 22.dp) { sleepSheet(over, actions) }
                ShareButton(if (now.episode) "episode" else "track", now.item, now.title, Night.text)
                actions.queue?.let { IconButton(Icon.Queue, "Queue", tint = Night.text, size = 22.dp, action = it) }
            }
        }
    }
}

/** A bar with a square handle. It follows the finger and only asks the site to move on release. */
@Composable private fun Timeline(now: TransportState, enabled: Boolean, scrub: Float?, drag: (Float?) -> Unit, seek: (Int) -> Unit) {
    val moved = animateFloatAsState(now.at / now.length.toFloat(),
        if (reducedMotion()) snap() else tween(if (now.playing) 1000 else Motion.STATE, easing = LinearEasing), label = "elapsed")
    val held by rememberUpdatedState(scrub)
    val length by rememberUpdatedState(now.length)
    val haptic = LocalHapticFeedback.current
    val grow = animateFloatAsState(if (scrub == null) 1f else 1.5f, Motion.move(), label = "handle")
    fun commit(at: Float) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); seek((at * length).toInt().coerceIn(0, length - 1)) }
    Column(Modifier.padding(top = 14.dp)) {
        Canvas(Modifier.fillMaxWidth().height(44.dp).semantics {
            contentDescription = "Position"; stateDescription = "${now.elapsed} of ${now.duration}"
            progressBarRangeInfo = ProgressBarRangeInfo(now.at.toFloat(), 0f..now.length.toFloat())
            if (enabled) setProgress { seek(it.toInt()); true }
        }.then(if (!enabled) Modifier else Modifier.pointerInput(now.generation) {
            detectTapGestures { commit((it.x / size.width).coerceIn(0f, 1f)) }
        }.pointerInput(now.generation) {
            detectHorizontalDragGestures({ drag((it.x / size.width).coerceIn(0f, 1f)) },
                { held?.let(::commit); drag(null) }, { drag(null) }) { change, by ->
                change.consume(); drag(((held ?: 0f) + by / size.width).coerceIn(0f, 1f))
            }
        })) {
            val at = scrub ?: moved.value
            val line = 4.dp.toPx(); val y = size.height / 2; val knob = 12.dp.toPx() * grow.value
            drawRect(Night.line, Offset(0f, y - line / 2), Size(size.width, line))
            drawRect(Night.accent, Offset(0f, y - line / 2), Size(size.width * at, line))
            if (enabled) drawRect(Color.White, Offset((size.width * at - knob / 2).coerceIn(0f, size.width - knob), y - knob / 2), Size(knob, knob))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(scrub?.let { clock((it * now.length).toInt()) } ?: now.elapsed, Modifier.weight(1f), mono(Night.muted))
            Text(now.duration, style = mono(Night.muted))
        }
    }
}

@Composable private fun Controls(player: Player, now: TransportState) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (now.shuffle.isNotBlank()) IconButton(Icon.Shuffle, now.shuffle, tint = if (now.shuffled) Night.accent else Night.text,
            enabled = player.can("Shuffle"), chosen = now.shuffled) { player.send("Shuffle", now) } else Spacer(Modifier.size(48.dp))
        IconButton(if (now.rewind > 0) Icon.Rewind15 else Icon.Previous, if (now.rewind > 0) "Back ${now.rewind} seconds" else "Previous",
            tint = Night.text, size = 30.dp, target = 56.dp, enabled = player.can("Previous"),
            seconds = now.rewind.takeIf { it > 0 }?.toString()) { player.send("Previous", now) }
        val on = player.can("Pause")
        PlayButton(on, if (on) "Pause" else "Play", 72.dp, Night.accent, Night.onAccent) {
            if (on) player.pause() else player.send("Play", now)
        }
        IconButton(if (now.forward > 0) Icon.Forward15 else Icon.Next, if (now.forward > 0) "Forward ${now.forward} seconds" else "Next",
            tint = Night.text, size = 30.dp, target = 56.dp, enabled = player.can("Next"),
            seconds = now.forward.takeIf { it > 0 }?.toString()) { player.send("Next", now) }
        if (now.repeat.isNotBlank()) IconButton(if (now.repeats == 2) Icon.RepeatOne else Icon.Repeat, now.repeat,
            tint = if (now.repeats > 0) Night.accent else Night.text, enabled = player.can("Repeat"), chosen = now.repeats > 0) { player.send("Repeat", now) }
        else Spacer(Modifier.size(48.dp))
    }
}

/** Says why the controls are off, with the way forward. Silent when all is well. */
@Composable private fun Trouble(player: Player, actions: PlayerActions) {
    val now = player.now
    val again = actions.again
    if (again != null && !actions.quiet) return Column(Modifier.fillMaxWidth().padding(top = 16.dp).border(1.dp, Night.line, colors.shape).padding(start = 14.dp, top = 12.dp)) {
        Text((if (actions.missed.isEmpty()) "What you chose didn’t start." else "This ${actions.missed} didn’t start.") +
            if (player.unsettled) " Spotify may still start it, without sound." else "", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, small(Night.text))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            for ((name, act) in listOf("Try again" to again, "See original page" to actions.site))
                Box(Modifier.press(null, action = act).heightIn(min = 48.dp), Alignment.Center) { Text(name, style = small(Night.accent, FontWeight.Bold)) }
        }
    }
    val (text, action) = when {
        actions.quiet -> "This applet is muted. Unmute it, then press play." to "Unmute"
        player.stopping -> return Text("Stopping. Spotify hasn’t confirmed it yet.", Modifier.fillMaxWidth().padding(top = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, small(Night.muted))
        player.unsure -> UNSURE to "See original"
        player.unresolved -> "This applet is silent, but Spotify still shows this as playing. It may be on another device. Pause it in Spotify." to "See original"
        player.off -> "Playing is off in this version. You can see what Spotify shows, but not control it here." to "See original"
        player.unsettled && !player.open && !player.starting -> "Spotify may still start the last song, without sound. Its own page shows whether it did." to "See original"
        player.uncertain -> "Spotify hasn’t confirmed the last change. Check it on the original page." to "See original"
        now != null && !now.playing && !now.resume && !player.pending && !player.starting -> "Paused. Start it again on the original page." to "See original"
        else -> return
    }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).border(1.dp, Night.line, colors.shape).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, small(Night.text))
        Box(Modifier.press(null, action = if (actions.quiet) actions.unmute else actions.site).heightIn(min = 48.dp)
            .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(action, style = small(Night.accent, FontWeight.Bold)) }
    }
}

internal fun speedSheet(over: Overlay, player: Player) = over.open("Speed") {
    val now = player.now
    if (now == null) Note("Nothing is playing.", Modifier.padding(Gutter))
    else Column(Modifier.padding(Gutter), Arrangement.spacedBy(16.dp)) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp)) {
            for (speed in now.speeds.sortedBy { it.toDoubleOrNull() ?: 0.0 })
                Chip("$speed×", speed == now.rate) { if (speed != now.rate) player.send("Speed:$speed", now) }
        }
        Button("Done", Modifier.fillMaxWidth(), action = over::close)
    }
}

internal fun sleepSheet(over: Overlay, actions: PlayerActions) = over.open("Stop playing in") {
    val now = LocalPlayer.current?.now
    fun set(minutes: Int, said: String) { actions.timer(minutes); over.close(); over.say(said, "Undo") { actions.timer(0) } }
    if (actions.stops.isNotEmpty()) MenuRow("Turn off", icon = Icon.Close, note = "Stops ${actions.stops}") { actions.timer(0); over.close() }
    for (minutes in listOf(5, 10, 15, 30, 45, 60)) RadioRow(if (minutes == 60) "1 hour" else "$minutes minutes", actions.sleep == minutes) {
        set(minutes, "Playback stops in " + if (minutes == 60) "1 hour" else "$minutes minutes")
    }
    if (now != null) RadioRow(if (now.episode) "End of episode" else "End of song", actions.sleep == END) {
        set(END, if (now.episode) "Playback stops when this episode ends" else "Playback stops when this song ends")
    }
    Text("It pauses this phone only. Leaving the applet cancels the timer and pauses playback.",
        Modifier.padding(Gutter), small())
}

internal fun deviceSheet(over: Overlay, player: Player, actions: PlayerActions) = over.open("Play on") {
    val output = player.devices.output
    MenuRow(if (output == Output.Here) "This phone" else output.title, icon = if (output == Output.Here) Icon.Phone else Icon.Speaker,
        note = output.detail, trailing = { if (output.allowsClock && player.sounding) Playing(true, colors.accent) })
    if (player.devices.hint.isNotEmpty()) Text(player.devices.hint, Modifier.padding(Gutter), small())
    Text("To play somewhere else, open Spotify on a speaker, TV or computer signed in to the same account. Then choose it on Spotify’s page.",
        Modifier.padding(Gutter), small())
    MenuRow("Choose a device on Spotify’s page", icon = Icon.Out, line = false) { over.close(); actions.site() }
}
