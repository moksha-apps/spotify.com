package applet

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal class Message(val text: String, val action: String, val act: () -> Unit)
internal class Question(
    val title: String, val note: String, val yes: String, val no: String, val danger: Boolean, val other: () -> Unit, val act: (String) -> Unit,
    /** Asks for a name as well, starting from this one. */
    val was: String? = null,
    /** Names nothing of the account's, and stays when what does has to go. */
    val lasting: Boolean = false,
)

/**
 * What lies over the pages: one sheet, one question and one message at a time. They live in the
 * activity's own window, so its screenshot protection covers them too.
 */
internal class Overlay {
    internal class Sheet(val title: String, val content: @Composable ColumnScope.() -> Unit)

    var sheet by mutableStateOf<Sheet?>(null); private set
    var question by mutableStateOf<Question?>(null); private set
    var message by mutableStateOf<Message?>(null); private set
    /** The layers that are on screen, those on their way out included. */
    val up = mutableStateMapOf<Layer, Boolean>()

    fun open(title: String = "", content: @Composable ColumnScope.() -> Unit) { sheet = Sheet(title, content) }
    fun close() { sheet = null }
    /** Closes [one] and nothing that has taken its place. */
    fun close(one: Sheet) { if (sheet === one) sheet = null }

    /** Counts the times something had to vanish without fading, sheets apart from the rest. */
    var sheets by mutableIntStateOf(0); private set
    var drops by mutableIntStateOf(0); private set

    /** Takes everything away at once, because it can name what belongs to an account that is no longer proven. */
    fun drop(sheet: Boolean = true, all: Boolean = true) {
        if (sheet) { this.sheet = null; sheets++ }
        if (all || question?.lasting != true) question = null
        message = null
        drops++
    }
    fun ask(title: String, note: String, yes: String, no: String = "Cancel", danger: Boolean = false, lasting: Boolean = false, other: () -> Unit = {}, act: () -> Unit) {
        question = Question(title, note, yes, no, danger, other, { act() }, lasting = lasting)
    }
    /** Asks for one name and passes it on without the spaces around it. */
    fun fill(title: String, was: String, note: String, yes: String, act: (String) -> Unit) { question = Question(title, note, yes, "Cancel", false, {}, act, was) }
    fun answer() { question = null }
    fun say(text: String, action: String = "", act: () -> Unit = {}) { message = Message(text, action, act) }
    fun hush() { message = null }
}

internal val LocalOverlay = staticCompositionLocalOf { Overlay() }

/** Draws the sheet and the question. Keep it last in the window, above the player. */
@Composable internal fun Overlays(over: Overlay, top: () -> Layer) {
    InLayer(Layer.Sheet, top) { SheetHost(over) }
    InLayer(Layer.Question, top) { key(over.drops) { QuestionHost(over) } }
}

/** What can lie over the pages, lowest first. */
internal enum class Layer { Pages, Player, Cover, Protected, Sheet, Question }

/** Lets [content] answer Back and take the keyboard only while [layer] is the [top] one. */
@Composable internal fun InLayer(layer: Layer, top: () -> Layer, content: @Composable () -> Unit) {
    val asked by rememberUpdatedState(top)
    CompositionLocalProvider(LocalFront provides remember(layer) { { asked() == layer } }, content = content)
}

/** Counts [layer] as up until the last of it has left the screen, so what lies under it can't be reached before that. */
@Composable internal fun Up(over: Overlay, layer: Layer) = DisposableEffect(layer) {
    over.up[layer] = true
    onDispose { over.up.remove(layer) }
}

/**
 * Takes no touch, key, focus or spoken action once [gone] is true, even from a finger that is already down.
 * What it is put on stops touches from reaching anything beneath, so never put it on a host that is there while empty.
 */
internal fun Modifier.inert(gone: () -> Boolean) = composed {
    val focus = LocalFocusManager.current
    val gone by rememberUpdatedState(gone)
    val inside = remember { booleanArrayOf(false) }
    val out = gone()
    LaunchedEffect(out) { if (out && inside[0]) focus.clearFocus(true) }
    val block = onFocusChanged { inside[0] = it.hasFocus }.focusProperties { onEnter = { if (gone()) cancelFocusChange() } }.focusGroup().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).let { event -> if (gone()) event.changes.forEach { it.consume() } }
        }
    }.onPreviewKeyEvent { gone() }
    if (out) block.clearAndSetSemantics { } else block
}

/** Tells when the system takes a touch away, which looks like a finger that stopped and let go. */
internal fun Modifier.taken(tell: (Boolean) -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach {
            if (it.changedToDownIgnoreConsumed()) tell(false) else if (it.changedToUpIgnoreConsumed() && it.isConsumed) tell(true)
        }
    }
}

@Composable private fun SheetHost(over: Overlay) {
    val wanted = over.sheet
    var shown by remember(over.sheets) { mutableStateOf<Overlay.Sheet?>(null) }
    val scope = rememberCoroutineScope()
    // 0 is open and 1 is out of sight.
    val away = remember { Slide(1f, scope) }
    val still = reducedMotion()
    var tall by remember { mutableIntStateOf(1) }
    val scroll = remember(shown) { androidx.compose.foundation.ScrollState(0) }
    LaunchedEffect(wanted, over.sheets) {
        if (wanted != null) {
            if (shown == null) away.set(1f)
            shown = wanted
            away.to(0f, tween(if (still) Motion.PRESS else Motion.SHEET_IN, easing = Motion.Settle))
        } else if (shown != null) away.to(1f, tween(if (still) Motion.PRESS else Motion.SHEET_OUT, easing = Motion.Leave)) { shown = null }
    }
    val sheet = shown ?: return
    val close = { over.close(sheet) }
    // A press or drag that began on this sheet never reaches the one that took its place.
    val live = { over.sheet === sheet }
    Up(over, Layer.Sheet)
    // While it slides away it still answers Back, so one press never also moves the page under it.
    BackHandler { close() }
    var taken by remember(sheet) { mutableStateOf(false) }
    fun release(speed: Float) {
        if (!live()) return
        if (!taken && (away.value > .35f || speed > 1400f)) close() else away.to(0f, speed = if (taken) 0f else speed / tall)
    }
    fun drag(by: Float) { if (live()) away.set(away.value + by / tall) }
    // A list inside the sheet scrolls first. Pulled past its top, the sheet follows the finger.
    val nested = remember(sheet) { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (away.value > 0f && available.y < 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (available.y > 0 && source == NestedScrollSource.UserInput) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: Velocity): Velocity =
            if (away.value > 0f) { release(available.y); available } else Velocity.Zero
    } }
    // Something can also be asked over it, and then it only shows.
    val front by rememberUpdatedState(LocalFront.current)
    key(sheet) { Box(Modifier.fillMaxSize().inert { !live() || !front() }) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xff1e1419), alpha = .5f * (1f - away.value)) }
            .pointerInput(Unit) { detectTapGestures { close() } }
            .semantics { contentDescription = "Close"; role = Role.Button; onClick { close(); true } })
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 560.dp)
            .padding(top = 48.dp).statusBarsPadding().onSizeChanged { tall = it.height.coerceAtLeast(1) }
            .taken { taken = it; if (it && live() && away.value > 0f) away.to(0f) }
            .graphicsLayer { if (still) alpha = 1f - away.value else translationY = tall * away.value }
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(colors.bar)
            .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = sheet.title.ifEmpty { "Menu" } }
            .imePadding().navigationBarsPadding()) {
            SheetBody(sheet, scroll, nested, Modifier.draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { release(it) }), close)
        }
    } }
}

/** The sheet's bar, which stays with its Close button, and below it what scrolls. */
@Composable internal fun ColumnScope.SheetBody(sheet: Overlay.Sheet, scroll: androidx.compose.foundation.ScrollState,
    nested: NestedScrollConnection, drag: Modifier, close: () -> Unit) {
    var cut by remember(sheet) { mutableStateOf(false) }
    val big = LocalDensity.current.fontScale > 1.4f
    Box(Modifier.fillMaxWidth().then(drag).padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.size(36.dp, 4.dp).background(colors.line, RoundedCornerShape(2.dp)))
        if (sheet.title.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).hairline(colors.hairline)
            .heightIn(min = 48.dp).padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sheet.title, Modifier.weight(1f).semantics { heading() },
                TextStyle(colors.ink, 17.sp, FontWeight.Bold, lineHeight = 22.sp), maxLines = if (big) 1 else 2, onLayout = { cut = it.hasVisualOverflow })
            IconButton(Icon.Close, "Close", tint = colors.muted, size = 20.dp, action = close)
        } else if (big) Row(Modifier.fillMaxWidth().padding(end = 4.dp), Arrangement.End) {
            IconButton(Icon.Close, "Close", tint = colors.muted, size = 20.dp, action = close)
        } else Spacer(Modifier.height(16.dp))
    }
    Column(Modifier.weight(1f, fill = false).nestedScroll(nested).verticalScroll(scroll).padding(bottom = 8.dp)) {
        // A name too long for the bar is told in full where it can scroll.
        if (cut) Title(sheet.title, Modifier.padding(start = Gutter, end = Gutter, top = 14.dp), 18)
        sheet.content(this)
    }
}

@Composable private fun QuestionHost(over: Overlay) {
    var shown by remember { mutableStateOf(over.question) }
    val state = remember { MutableTransitionState(false) }
    over.question?.let { shown = it }
    state.targetState = over.question != null
    if (!state.currentState && !state.targetState) return
    val asked = shown ?: return
    Up(over, Layer.Question)
    BackHandler(back = over::answer)
    val still = reducedMotion()
    // Only the question still being asked can be answered, and only once.
    fun answer(then: () -> Unit = {}) { if (over.question === asked) { over.answer(); then() } }
    AnimatedVisibility(state, enter = fadeIn(Motion.state()), exit = fadeOut(tween(Motion.PRESS))) {
        Box(Modifier.fillMaxSize().inert { over.question == null }.background(Color(0x801e1419)).pointerInput(Unit) { detectTapGestures { over.answer() } }
            .safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.animateEnterExit(if (still) EnterTransition.None else scaleIn(Motion.state(), .94f),
                    if (still) ExitTransition.None else scaleOut(tween(Motion.PRESS), .97f))
                .widthIn(max = 342.dp).fillMaxWidth().background(colors.bar, colors.shape)
                .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = asked.title }
                .verticalScroll(rememberScrollState()).padding(20.dp)) {
                QuestionBody(asked) { yes, name -> answer { if (yes) asked.act(name) else asked.other() } }
            }
        }
    }
}

/** What is asked, the name to give when it asks for one, and the two answers. */
@Composable internal fun QuestionBody(asked: Question, answer: (yes: Boolean, name: String) -> Unit) {
    var draft by remember(asked) { mutableStateOf(asked.was.orEmpty()) }
    val clean = draft.trim()
    val ready = asked.was == null || clean.isNotEmpty() && clean != asked.was
    fun agree() { if (ready) answer(true, clean) }
    Title(asked.title, size = 18)
    if (asked.was != null) {
        var eager by remember(asked) { mutableStateOf(true) }
        Label("Name", Modifier.padding(top = 12.dp, bottom = 6.dp), colors.muted)
        Field(draft, "Name", icon = null, auto = eager, settled = { eager = false }, keyboard = ImeAction.Done, submit = ::agree) { draft = it }
    }
    Text(asked.note, Modifier.padding(top = 8.dp, bottom = 18.dp), body(colors.muted))
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Arrangement.spacedBy(6.dp)) {
        if (asked.no.isNotEmpty()) Button(asked.no, look = Look.Quiet, height = 44.dp) { answer(false, "") }
        Button(asked.yes, look = if (asked.danger) Look.Danger else Look.Primary, enabled = ready, height = 44.dp, action = ::agree)
    }
}

/** The line above the mini player that says what happened, with one way to take it back. */
@Composable internal fun MessageHost(over: Overlay, modifier: Modifier = Modifier) {
    val now = over.message
    var shown by remember { mutableStateOf(now) }
    if (now != null) shown = now
    LaunchedEffect(now) { if (now != null) { delay(if (now.action.isEmpty()) 4_000 else 7_000); over.hush() } }
    val still = reducedMotion()
    AnimatedVisibility(now != null, modifier,
        enter = fadeIn(tween(Motion.MESSAGE)) + if (still) EnterTransition.None else slideInVertically(tween(Motion.MESSAGE, easing = Motion.Settle)) { it / 2 },
        exit = fadeOut(tween(Motion.PRESS)) + if (still) ExitTransition.None else slideOutVertically(tween(Motion.STATE)) { it / 3 }) {
        val said = shown ?: return@AnimatedVisibility
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 52.dp)
            .background(Color(0xff22100c), colors.shape).semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(said.text, Modifier.weight(1f).padding(vertical = 10.dp), body(Color.White))
            if (said.action.isNotEmpty()) Box(Modifier.press(null) { if (over.message === said) { over.hush(); said.act() } }
                .heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(said.action, style = body(Night.accent, FontWeight.Bold))
            }
        }
    }
}
