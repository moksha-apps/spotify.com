package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Shared rows, bars, buttons, fields and states. A screen should not draw its own.

internal val Gutter = 16.dp

internal fun Modifier.hairline(color: Color, top: Boolean = false) = drawBehind {
    val y = if (top) .5.dp.toPx() else size.height - .5.dp.toPx()
    drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
}

@Composable internal fun IconButton(
    icon: Icon, label: String, modifier: Modifier = Modifier, tint: Color = colors.ink, size: Dp = 24.dp,
    target: Dp = 48.dp, enabled: Boolean = true, chosen: Boolean? = null, seconds: String? = null, action: () -> Unit,
) {
    val shown = toned(if (enabled) tint else tint.copy(alpha = .35f))
    Box(modifier.semantics { contentDescription = label; if (chosen != null) selected = chosen }
        .press(null, enabled, action = action).size(target), contentAlignment = Alignment.Center) {
        Glyph(icon, shown, size = size, seconds = seconds)
    }
}

/** The plus that becomes a tick once the site confirms the save. */
@Composable internal fun SaveMark(saved: Boolean, label: String, tint: Color = colors.ink, on: Color = colors.accent,
    size: Dp = 24.dp, enabled: Boolean = true, action: () -> Unit) {
    val first = remember { booleanArrayOf(true) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(saved) {
        if (first[0]) first[0] = false else if (!Motion.still) { scale.snapTo(.7f); scale.animateTo(1f, Motion.pop()) }
    }
    IconButton(if (saved) Icon.Check else Icon.Plus, label,
        Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        if (saved) on else tint, size, enabled = enabled, chosen = saved, action = action)
}

/** Large title of a root tab, with its own tools at the right. */
@Composable internal fun RootHeader(title: String, tools: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().hairline(colors.hairline).heightIn(min = 56.dp).padding(start = Gutter, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Title(title, Modifier.weight(1f).padding(vertical = 8.dp))
        tools()
    }
}

/** Header of a page opened from another one. Editors pass [cross] and put Save in [tools]. */
@Composable internal fun PageHeader(
    title: String, back: () -> Unit, subtitle: String = "", cross: Boolean = false, line: Boolean = true,
    tools: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().then(if (line) Modifier.hairline(colors.hairline) else Modifier)
        .heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(if (cross) Icon.Close else Icon.Back, if (cross) "Close" else "Back", action = back)
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp, bottom = 6.dp)) {
            if (title.isNotEmpty()) Text(title, Modifier.semantics { heading() },
                TextStyle(colors.ink, 17.sp, FontWeight.Bold, lineHeight = 22.sp), maxLines = 2)
            if (subtitle.isNotEmpty()) Text(subtitle, style = small(), maxLines = 1)
        }
        tools()
    }
}

/** A header whose title appears once the large one has scrolled away. Only the header follows the scroll. */
@Composable internal fun ScrollHeader(scroll: LazyListState, title: String, back: () -> Unit, always: Boolean = false, cross: Boolean = false,
    tools: @Composable RowScope.() -> Unit = {}) {
    val passed by remember(scroll) { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }
    PageHeader(if (passed || always) title else "", back, cross = cross, line = passed || always, tools = tools)
}

internal enum class Look { Primary, Outline, Danger, Quiet }

@Composable internal fun Button(
    label: String, modifier: Modifier = Modifier, look: Look = Look.Primary, icon: Icon? = null,
    enabled: Boolean = true, busy: Boolean = false, height: Dp = 48.dp, action: () -> Unit,
) {
    val ink = when (look) { Look.Primary -> colors.onAccent; Look.Danger -> colors.red; else -> colors.accent }
    val shape = colors.shape
    Row(modifier.press(null, enabled && !busy, action = action).heightIn(min = height)
        .graphicsLayer { alpha = if (enabled) 1f else .45f }
        .then(if (look == Look.Primary) Modifier.background(colors.accent, shape) else Modifier)
        .then(if (look == Look.Outline || look == Look.Danger) Modifier.border(1.dp, ink.copy(alpha = .6f), shape) else Modifier)
        .padding(horizontal = if (icon == null) 18.dp else 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, ink, size = 20.dp)
        AnimatedContent(if (busy) "One moment" else label, transitionSpec = { Motion.swap() }, label = "button") {
            Text(it, style = TextStyle(ink, 15.sp, FontWeight.Bold, textAlign = TextAlign.Center))
        }
    }
}

/** The tools of a page on the left and its play button on the right. Large text puts them on two lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun Tools(modifier: Modifier = Modifier, tools: @Composable RowScope.() -> Unit, play: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth().padding(end = Gutter, bottom = 8.dp), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, content = tools)
        play()
    }
}

/** The square play button of a collection. The player's own is [size] 72. */
@Composable internal fun PlayButton(playing: Boolean, label: String, size: Dp = 56.dp, fill: Color = colors.accent,
    ink: Color = colors.onAccent, waiting: Boolean = false, action: () -> Unit) {
    Box(Modifier.semantics { contentDescription = if (waiting) "Stop loading" else label }.press(null, action = action).size(size)
        .background(fill, colors.shape), contentAlignment = Alignment.Center) {
        AnimatedContent(if (waiting) Icon.Close else if (playing) Icon.Pause else Icon.Play,
            transitionSpec = { Motion.swap() }, label = "play") { Glyph(it, ink, size = size * .46f) }
    }
}

@Composable internal fun Chip(label: String, chosen: Boolean, modifier: Modifier = Modifier, icon: Icon? = null,
    trailing: Icon? = null, action: () -> Unit) {
    val fill by animateColorAsState(if (chosen) colors.accent else colors.bar, Motion.state(), label = "chip")
    val ink by animateColorAsState(if (chosen) colors.onAccent else colors.ink, Motion.state(), label = "chip")
    val edge by animateColorAsState(if (chosen) colors.accent else colors.line, Motion.state(), label = "chip")
    Box(modifier.semantics { selected = chosen }.press(null, action = action).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 36.dp).background(fill, colors.shape).border(1.dp, edge, colors.shape)
            .padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (icon != null) Glyph(icon, ink, size = 18.dp)
            Text(label, style = TextStyle(ink, 14.sp, if (chosen) FontWeight.Bold else FontWeight.Medium), maxLines = 1)
            if (trailing != null) Glyph(trailing, ink, size = 16.dp)
        }
    }
}

/** One row of filters. The chosen chip scrolls into view, so a restored filter is never off screen. */
@Composable internal fun Choices(options: List<String>, choice: String, inset: Dp = 0.dp, select: (String) -> Unit) {
    val at = rememberLazyListState()
    val chosen = options.indexOf(choice)
    LaunchedEffect(chosen) {
        if (chosen >= 0 && at.layoutInfo.visibleItemsInfo.none { it.index == chosen }) at.reach(chosen)
    }
    LazyRow(state = at, contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options, key = { it }) { label -> Chip(label, label == choice) { select(label) } }
    }
}

/** Underlined tabs inside a page. The line glides to the chosen one. */
@Composable internal fun Tabs(options: List<String>, choice: String, night: Boolean = false, select: (String) -> Unit) {
    val at = rememberScrollState()
    val spots = remember { mutableStateMapOf<String, Pair<Int, Int>>() }
    val accent = if (night) Night.accent else colors.accent
    val line = if (night) Night.line else colors.hairline
    val spot = spots[choice]
    val left = animateFloatAsState((spot?.first ?: 0).toFloat(), Motion.move(), label = "tab")
    val wide = animateFloatAsState((spot?.second ?: 0).toFloat(), Motion.move(), label = "tab")
    LaunchedEffect(spot) { if (spot != null) at.reach((spot.first - 48).coerceAtLeast(0)) }
    Row(Modifier.fillMaxWidth().hairline(line).horizontalScroll(at).drawBehind {
        if (wide.value > 0) drawRect(accent, Offset(left.value, size.height - 2.dp.toPx()), Size(wide.value, 2.dp.toPx()))
    }.padding(horizontal = 6.dp)) {
        for (label in options) {
            val chosen = label == choice
            val ink by animateColorAsState(if (chosen) accent else if (night) Night.muted else colors.muted,
                Motion.state(), label = "tab")
            Box(Modifier.onPlaced { spots[label] = it.positionInParent().x.toInt() to it.size.width }
                .semantics { selected = chosen }.press(null, role = Role.Tab, action = { select(label) })
                .heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(label, style = TextStyle(ink, 15.sp, if (chosen) FontWeight.Bold else FontWeight.Medium), maxLines = 1)
            }
        }
    }
}

@Composable internal fun SectionTitle(title: String, modifier: Modifier = Modifier, action: String = "See all", open: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = Gutter, end = 6.dp, top = 18.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Title(title, Modifier.weight(1f).padding(vertical = 6.dp), 18)
        if (open != null) Box(Modifier.semantics { contentDescription = "$action, $title" }.press(null, action = open)
            .heightIn(min = 44.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(action, style = small(colors.accent, FontWeight.Bold))
        }
    }
}

/** Three moving bars over the cover of what is playing. */
@Composable internal fun Playing(moving: Boolean, tint: Color = Color.White, size: Dp = 20.dp) {
    // Out of sight it holds still, since each step of it would ask for a new frame.
    val still = reducedMotion() || !moving || LocalMorph.current?.on?.invoke() == false
    val phase = if (still) null else rememberInfiniteTransition(label = "playing")
        .animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "playing")
    Canvas(Modifier.size(size)) {
        val wide = this.size.width / 5
        for (i in 0..2) {
            val tall = this.size.height * (if (phase == null) listOf(.5f, .85f, .65f)[i]
                else .55f + .35f * kotlin.math.sin(phase.value + i * 2.1f))
            drawRect(tint, Offset(wide * i * 2, this.size.height - tall), Size(wide, tall))
        }
    }
}

/** Every song, album, artist, show and person in a list. One that is not [enabled] looks faint but still says why. */
@Composable internal fun MediaRow(
    title: String, note: String, modifier: Modifier = Modifier, art: String? = "", round: Boolean = false,
    cover: Dp = 50.dp, number: String? = null, explicit: Boolean = false, current: Boolean = false,
    playing: Boolean = false, enabled: Boolean = true, line: Boolean = false, saved: Boolean = false,
    progress: Float? = null, travel: Modifier = Modifier, lead: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null, menu: (() -> Unit)? = null, open: (() -> Unit)?,
) {
    val fill = toned(if (current) colors.tile else colors.tile.copy(alpha = 0f))
    val touch = if (open == null) Modifier else Modifier.press("Open", sink = false, long = menu, action = open)
    Row(modifier.fillMaxWidth().background(fill).then(if (line) Modifier.hairline(colors.hairline) else Modifier).then(touch)
        .heightIn(min = 60.dp).padding(start = Gutter, end = if (menu != null || trailing != null) 4.dp else Gutter),
        verticalAlignment = Alignment.CenterVertically) {
        if (number != null) Box(Modifier.widthIn(min = 28.dp).padding(end = 10.dp)) {
            if (current) Playing(playing, colors.accent, 16.dp) else Text(number, style = mono())
        }
        if (lead != null) lead() else if (art != null) Box(Modifier.padding(vertical = if (line) 11.dp else 5.dp), contentAlignment = Alignment.Center) {
            Cover(art, cover, travel, title, round)
            if (current && number == null) Box(Modifier.size(cover).clip(colors.shape).background(Color(0x99231a1d)),
                contentAlignment = Alignment.Center) { Playing(playing) }
        }
        Column(Modifier.weight(1f).padding(start = if (art != null || lead != null) 12.dp else 0.dp, top = 8.dp, bottom = 8.dp)
            .graphicsLayer { alpha = if (enabled) 1f else .5f }) {
            Text(title, style = body(if (current) colors.accent else colors.ink,
                if (current) FontWeight.Bold else FontWeight.Medium), maxLines = 2)
            if (note.isNotEmpty() || explicit || saved) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (saved) Glyph(Icon.Check, colors.accent, size = 16.dp, description = "Saved")
                if (explicit) Explicit()
                Text(note, Modifier.weight(1f, false), small(), maxLines = 2)
            }
            if (progress != null) ProgressLine(progress, Modifier.padding(top = 6.dp))
        }
        trailing?.invoke(this)
        if (menu != null) IconButton(Icon.More, "More for $title", tint = colors.muted, action = menu)
    }
}

@Composable internal fun Explicit() = Box(Modifier.semantics(true) { contentDescription = "Explicit" }
    .background(colors.fog, colors.shape).padding(horizontal = 4.dp)) {
    Text("E", style = TextStyle(colors.muted, 10.sp, FontWeight.Bold, lineHeight = 14.sp))
}

@Composable internal fun ProgressLine(amount: Float, modifier: Modifier = Modifier, fill: Color = colors.accent, back: Color = colors.fog) {
    val shown = animateFloatAsState(amount.coerceIn(0f, 1f), Motion.move(), label = "progress")
    Canvas(modifier.fillMaxWidth().height(3.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(amount.coerceIn(0f, 1f), 0f..1f)
    }) { drawRect(back); drawRect(fill, size = Size(size.width * shown.value, size.height)) }
}

/** A line of a menu, a sheet or Settings. */
@Composable internal fun MenuRow(
    title: String, modifier: Modifier = Modifier, icon: Icon? = null, note: String = "", value: String = "",
    danger: Boolean = false, enabled: Boolean = true, line: Boolean = true, chevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null, action: (() -> Unit)? = null,
) {
    val ink = if (danger) colors.red else colors.ink
    val large = LocalDensity.current.fontScale > 1.4f // Beside the title, a value would leave no room for either.
    Row(modifier.fillMaxWidth().then(if (line) Modifier.hairline(colors.hairline) else Modifier)
        .then(if (action == null) Modifier else Modifier.press(null, enabled, sink = false, action = action))
        .graphicsLayer { alpha = if (enabled) 1f else .5f }
        .heightIn(min = 52.dp).padding(horizontal = Gutter, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, if (danger) colors.red else colors.accent)
        Column(Modifier.weight(1f)) {
            Text(title, style = body(ink, FontWeight.Medium))
            if (note.isNotEmpty()) Text(note, style = small())
            if (large && value.isNotEmpty()) Text(value, style = small())
        }
        if (!large && value.isNotEmpty()) Text(value, Modifier.widthIn(max = 150.dp), small().copy(textAlign = TextAlign.End), maxLines = 2)
        trailing?.invoke()
        if (chevron) Glyph(Icon.Forward, colors.muted, size = 20.dp)
    }
}

@Composable internal fun SwitchRow(title: String, on: Boolean, note: String = "", icon: Icon? = null, change: (Boolean) -> Unit) {
    MenuRow(title, Modifier.semantics(true) { toggleableState = ToggleableState(on); role = Role.Switch },
        icon, note, trailing = { Switch(on) }) { change(!on) }
}

@Composable private fun Switch(on: Boolean) {
    val at = animateFloatAsState(if (on) 1f else 0f, Motion.move(), label = "switch")
    val fill by animateColorAsState(if (on) colors.accent else colors.fog, Motion.state(), label = "switch")
    val knob = if (on) colors.onAccent else colors.muted
    Canvas(Modifier.size(46.dp, 26.dp).background(fill, colors.shape)) {
        val side = 18.dp.toPx(); val gap = 4.dp.toPx()
        drawRoundRect(knob, Offset(gap + (size.width - side - gap * 2) * at.value, gap), Size(side, side), CornerRadius(2.dp.toPx()))
    }
}

@Composable internal fun RadioRow(title: String, chosen: Boolean, note: String = "", select: () -> Unit) =
    MenuRow(title, Modifier.semantics(true) { selected = chosen; role = Role.RadioButton }, note = note,
        trailing = { Radio(chosen) }, action = select)

@Composable internal fun Radio(chosen: Boolean) {
    val at = animateFloatAsState(if (chosen) 1f else 0f, Motion.move(), label = "radio")
    val on = colors.accent; val off = colors.muted; val centre = colors.onAccent
    Canvas(Modifier.size(22.dp)) {
        drawCircle(off, 10.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        drawCircle(on, 11.dp.toPx() * at.value); drawCircle(centre, 4.dp.toPx() * at.value)
    }
}

@Composable internal fun CheckMark(chosen: Boolean) {
    val fill by animateColorAsState(if (chosen) colors.accent else Color.Transparent, Motion.state(), label = "check")
    Box(Modifier.size(22.dp).background(fill, colors.shape).border(1.5.dp, if (chosen) colors.accent else colors.muted, colors.shape),
        contentAlignment = Alignment.Center) { if (chosen) Glyph(Icon.Check, colors.onAccent, size = 18.dp) }
}

@Composable internal fun Field(
    value: String, hint: String, modifier: Modifier = Modifier, icon: Icon? = Icon.Search,
    /** Takes the keyboard as soon as it can be typed in, then calls [settled]. */
    auto: Boolean = false, settled: () -> Unit = {},
    limit: Int = 100, keyboard: ImeAction = ImeAction.Search, submit: () -> Unit = {}, focused: (Boolean) -> Unit = {},
    /** Takes the field away while the account isn't proven. What was typed stays with the caller, out of the keyboard's reach. */
    covered: Boolean = false,
    /** Draws only its picture for now, so a screen can show itself before it builds this. */
    later: Boolean = false,
    update: (String) -> Unit,
) {
    if (covered) {
        // The field goes, and the cursor and the keyboard with it. An opening that is still to come goes too.
        if (auto) SideEffect(settled)
        return Closed(hint, modifier, icon)
    }
    if (later && !auto && value.isEmpty()) return Closed(hint, modifier, icon)
    var active by remember { mutableStateOf(false) }
    var met by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    // The wish is given up before the request, which then still runs to its end. Another opening starts anew.
    var busy by remember { mutableStateOf(false) }
    var opening by remember { mutableIntStateOf(0) }
    if (auto || busy) key(opening) { Summon(focus, { active }, { met }, settled) { busy = it; if (!it) opening++ } }
    else SideEffect { met = false }
    val hands = LocalHands.current
    if (active) DisposableEffect(hands) { hands.typing(true); onDispose { hands.typing(false) } }
    val edge by animateColorAsState(if (active) colors.accent else colors.line, Motion.state(), label = "field")
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp).background(colors.bar, colors.shape).border(1.dp, edge, colors.shape)
        .padding(start = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, colors.muted, size = 20.dp)
        BasicTextField(value, { update(it.take(limit)) }, Modifier.weight(1f)
            .focusRequester(focus)
            .onFocusChanged { active = it.isFocused; if ((auto || busy) && active) met = true; focused(it.isFocused) }
            .semantics { contentDescription = hint }.padding(vertical = 12.dp),
            singleLine = true, textStyle = body(), cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = keyboard), keyboardActions = KeyboardActions { submit() },
            decorationBox = { field -> Box {
                if (value.isEmpty()) Text(hint, style = body(colors.muted), maxLines = 1); field()
            } })
        if (value.isNotEmpty()) IconButton(Icon.Close, "Clear", tint = colors.muted, size = 20.dp, target = 44.dp) { update("") }
        else Spacer(Modifier.width(4.dp))
    }
}

/** Stands in for a field while the account isn't proven, and for the first frame of a screen. It takes no cursor, holds no text and offers nothing to press. */
@Composable private fun Closed(hint: String, modifier: Modifier, icon: Icon?) =
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp).background(colors.bar, colors.shape).border(1.dp, colors.line, colors.shape)
        .clearAndSetSemantics { contentDescription = hint; disabled() }
        .padding(start = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, colors.muted, size = 20.dp)
        Text(hint, Modifier.padding(vertical = 12.dp), body(colors.muted), maxLines = 1)
    }

/**
 * Puts the cursor in a field and opens the keyboard, for the choice that led here. A field that is still arriving
 * loses a request without a word, so this waits until it is in front and drawn there. Then it asks a single time, and
 * gives up the wish first with [settled], so nothing can ask again. If that goes wrong, a tap on the field does it.
 * Anything that comes between ends it for good: another layer, screen or window, or a person who was in the field.
 */
@Composable private fun Summon(focus: FocusRequester, active: () -> Boolean, met: () -> Boolean, settled: () -> Unit, busy: (Boolean) -> Unit) {
    val front by rememberUpdatedState(LocalFront.current)
    val chosen by rememberUpdatedState(LocalChosen.current)
    val spent by rememberUpdatedState(settled)
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    val wish = remember { object { var open = true; fun spend() { if (open) { open = false; spent() } } } }
    fun ready() = front() && window.isWindowFocused
    DisposableEffect(Unit) { onDispose { wish.spend() } }
    LaunchedEffect(Unit) {
        busy(true)
        try {
            withTimeoutOrNull(ARRIVAL) { snapshotFlow { ready() }.first { it || !chosen() } }
            val asking = launch {
                // The layer that comes to the front accepts the cursor only once it is drawn as the one in front.
                repeat(2) { withFrameNanos { } }
                if (!ready() || met()) return@launch
                wish.spend()
                focus.requestFocus()
                withFrameNanos { }
                if (active() && ready()) keyboard?.show()
            }
            val watch = launch { snapshotFlow { ready() }.first { !it }; asking.cancel() }
            asking.join()
            watch.cancel()
        } finally {
            wish.spend()
            busy(false)
        }
    }
}

/** The longest a field may take to come to the front before it has to be tapped, in milliseconds. */
private const val ARRIVAL = 1500L

@Composable internal fun FilterField(value: String, hint: String, update: (String) -> Unit) = Field(value, hint, update = update)

/** News about the whole page: offline, signed out, private session, a changed site. */
@Composable internal fun Banner(text: String?, icon: Icon = Icon.Info, action: String = "", act: () -> Unit = {}) {
    val shown = remember { mutableStateOf(text) }
    if (text != null) shown.value = text
    AnimatedVisibility(text != null, enter = expandVertically(Motion.move()) + fadeIn(Motion.state()),
        exit = shrinkVertically(Motion.move()) + fadeOut(Motion.state())) {
        Row(Modifier.fillMaxWidth().background(colors.tile).hairline(colors.hairline).heightIn(min = 48.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = Gutter, end = 6.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(icon, colors.red, size = 20.dp)
            Text(shown.value.orEmpty(), Modifier.weight(1f).padding(vertical = 10.dp), small(colors.ink))
            if (action.isNotEmpty()) Link(action, Modifier.padding(horizontal = 10.dp), act)
        }
    }
}

/** Nothing here, or nothing yet. [art] picks one of the drawn motifs by name, or none when empty. */
@Composable internal fun Empty(
    title: String, note: String, modifier: Modifier = Modifier, art: String = "focus", action: String = "",
    second: String = "", other: () -> Unit = {}, act: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp), Arrangement.Center) {
        if (art.isNotEmpty()) Box(Modifier.padding(bottom = 22.dp).size(120.dp).clip(colors.shape)) { CategoryArt(art, 0, Modifier.matchParentSize()) }
        Title(title)
        Note(note, Modifier.padding(top = 8.dp))
        if (action.isNotEmpty()) Button(action, Modifier.padding(top = 20.dp), action = act)
        if (second.isNotEmpty()) Button(second, Modifier.padding(top = 6.dp), Look.Quiet, action = other)
    }
}

@Composable internal fun Bone(modifier: Modifier, round: Boolean = false) =
    Box(modifier.background(colors.fog, if (round) CircleShape else colors.shape))

/** Loading shapes that match the rows they become. */
@Composable internal fun RowBones(count: Int = 8, cover: Dp = 50.dp, tall: Boolean = false) = Column(Modifier.fillMaxWidth().shimmer()
    .semantics(true) { contentDescription = "Loading" }) {
    repeat(count) { i ->
        Row((if (tall) Modifier.fillMaxWidth().hairline(colors.hairline) else Modifier).padding(horizontal = Gutter, vertical = if (tall) 11.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Bone(Modifier.size(cover))
            Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(8.dp)) {
                Bone(Modifier.fillMaxWidth(if (i % 3 == 0) .7f else .55f).height(13.dp))
                Bone(Modifier.fillMaxWidth(if (i % 2 == 0) .35f else .45f).height(11.dp))
            }
        }
    }
}

/** Holds the place of a row of filters and the order control under it. */
@Composable internal fun ToolBones() = Column(Modifier.fillMaxWidth().shimmer().padding(horizontal = Gutter).clearAndSetSemantics { }) {
    Row(Modifier.height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for (width in listOf(78, 84, 72)) Bone(Modifier.size(width.dp, 34.dp))
    }
    Box(Modifier.height(48.dp), Alignment.CenterStart) { Bone(Modifier.size(150.dp, 34.dp)) }
}

@Composable internal fun ShelfBones() = Column(Modifier.fillMaxWidth().shimmer().padding(horizontal = Gutter)
    .semantics(true) { contentDescription = "Loading" }) {
    repeat(3) {
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            Bone(Modifier.weight(1f).height(56.dp)); Bone(Modifier.weight(1f).height(56.dp))
        }
    }
    repeat(2) {
        Bone(Modifier.padding(top = 26.dp, bottom = 12.dp).size(150.dp, 16.dp))
        Row(Modifier.horizontalScroll(rememberScrollState(), false), Arrangement.spacedBy(12.dp)) {
            repeat(3) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Bone(Modifier.size(144.dp)); Bone(Modifier.size(110.dp, 12.dp)); Bone(Modifier.size(70.dp, 10.dp))
            } }
        }
    }
}

@Composable internal fun PageBones() = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.shimmer().padding(Gutter), Arrangement.spacedBy(14.dp)) {
        Bone(Modifier.size(144.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Bone(Modifier.size(60.dp, 10.dp)); Bone(Modifier.fillMaxWidth(.8f).height(20.dp)); Bone(Modifier.size(100.dp, 12.dp))
        }
    }
    RowBones(6)
}
