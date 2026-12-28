package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class Message(val text: String, val action: String, val act: () -> Unit)
internal class Question(
    val title: String, val note: String, val yes: String, val no: String, val danger: Boolean, val other: () -> Unit, val act: () -> Unit,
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

    fun open(title: String = "", content: @Composable ColumnScope.() -> Unit) { sheet = Sheet(title, content) }
    fun close() { sheet = null }
    fun ask(title: String, note: String, yes: String, no: String = "Cancel", danger: Boolean = false, other: () -> Unit = {}, act: () -> Unit) {
        question = Question(title, note, yes, no, danger, other, act)
    }
    fun answer() { question = null }
    fun say(text: String, action: String = "", act: () -> Unit = {}) { message = Message(text, action, act) }
    fun hush() { message = null }
}

internal val LocalOverlay = staticCompositionLocalOf { Overlay() }

/** Draws the sheet and the question. Keep it last in the window, above the player. */
@Composable internal fun Overlays(over: Overlay) {
    SheetHost(over.sheet, over::close)
    QuestionHost(over)
}

@Composable private fun SheetHost(wanted: Overlay.Sheet?, close: () -> Unit) {
    var shown by remember { mutableStateOf(wanted) }
    val away = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var tall by remember { mutableIntStateOf(1) }
    val scroll = remember(shown) { androidx.compose.foundation.ScrollState(0) }
    LaunchedEffect(wanted) {
        if (wanted != null) {
            shown = wanted
            away.animateTo(0f, tween(Motion.SHEET_IN, easing = Motion.Settle))
        } else if (shown != null) {
            away.animateTo(1f, tween(Motion.SHEET_OUT, easing = Motion.Leave))
            shown = null
        }
    }
    val sheet = shown ?: return
    BackHandler(wanted != null, close)
    fun release(speed: Float) = scope.launch {
        if (away.value > .35f || speed > 1400f) close()
        else away.animateTo(0f, Motion.follow(), initialVelocity = speed / tall)
    }
    fun drag(by: Float) = scope.launch { away.snapTo((away.value + by / tall).coerceIn(0f, 1f)) }
    // A list inside the sheet scrolls first. Pulled past its top, the sheet follows the finger.
    val nested = remember(sheet) { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (away.value > 0f && available.y < 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (available.y > 0 && source == NestedScrollSource.UserInput) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: Velocity): Velocity =
            if (away.value > 0f) { release(available.y); available } else Velocity.Zero
    } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xff1e1419), alpha = .5f * (1f - away.value)) }
            .pointerInput(Unit) { detectTapGestures { close() } }
            .semantics { contentDescription = "Close"; role = Role.Button; onClick { close(); true } })
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 560.dp)
            .padding(top = 48.dp).statusBarsPadding().onSizeChanged { tall = it.height.coerceAtLeast(1) }
            .graphicsLayer { translationY = tall * away.value }
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(colors.bar)
            .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = sheet.title.ifEmpty { "Menu" } }
            .imePadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().draggable(rememberDraggableState { drag(it) }, Orientation.Vertical,
                onDragStopped = { release(it) }).padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.size(36.dp, 4.dp).background(colors.line, RoundedCornerShape(2.dp)))
                if (sheet.title.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).hairline(colors.hairline)
                    .heightIn(min = 48.dp).padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sheet.title, Modifier.weight(1f).semantics { heading() },
                        TextStyle(colors.ink, 17.sp, FontWeight.Bold, lineHeight = 22.sp), maxLines = 2)
                    IconButton(Icon.Close, "Close", tint = colors.muted, size = 20.dp, action = close)
                } else Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.nestedScroll(nested).verticalScroll(scroll).padding(bottom = 8.dp)) { sheet.content(this) }
        }
    }
}

@Composable private fun QuestionHost(over: Overlay) {
    var shown by remember { mutableStateOf(over.question) }
    val state = remember { MutableTransitionState(false) }
    over.question?.let { shown = it }
    state.targetState = over.question != null
    if (!state.currentState && !state.targetState) return
    val asked = shown ?: return
    BackHandler(state.targetState, over::answer)
    AnimatedVisibility(state, enter = fadeIn(Motion.state()), exit = fadeOut(tween(Motion.PRESS))) {
        Box(Modifier.fillMaxSize().background(Color(0x801e1419)).pointerInput(Unit) { detectTapGestures { over.answer() } }
            .safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.animateEnterExit(scaleIn(Motion.state(), .94f), scaleOut(tween(Motion.PRESS), .97f))
                .widthIn(max = 342.dp).fillMaxWidth().background(colors.bar, colors.shape)
                .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = asked.title }
                .verticalScroll(rememberScrollState()).padding(20.dp)) {
                Title(asked.title, size = 18)
                Text(asked.note, Modifier.padding(top = 8.dp, bottom = 18.dp), body(colors.muted))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.End), Arrangement.spacedBy(6.dp)) {
                    if (asked.no.isNotEmpty()) Button(asked.no, look = Look.Quiet, height = 44.dp) { over.answer(); asked.other() }
                    Button(asked.yes, look = if (asked.danger) Look.Danger else Look.Primary, height = 44.dp) {
                        over.answer(); asked.act()
                    }
                }
            }
        }
    }
}

/** The line above the mini player that says what happened, with one way to take it back. */
@Composable internal fun MessageHost(over: Overlay, modifier: Modifier = Modifier) {
    val now = over.message
    var shown by remember { mutableStateOf(now) }
    if (now != null) shown = now
    LaunchedEffect(now) { if (now != null) { delay(if (now.action.isEmpty()) 4_000 else 7_000); over.hush() } }
    AnimatedVisibility(now != null, modifier,
        enter = slideInVertically(tween(Motion.MESSAGE, easing = Motion.Settle)) { it / 2 } + fadeIn(tween(Motion.MESSAGE)),
        exit = fadeOut(tween(Motion.PRESS)) + slideOutVertically(tween(Motion.STATE)) { it / 3 }) {
        val said = shown ?: return@AnimatedVisibility
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 52.dp)
            .background(Color(0xff22100c), colors.shape).semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(said.text, Modifier.weight(1f).padding(vertical = 10.dp), body(Color.White))
            if (said.action.isNotEmpty()) Box(Modifier.press(null) { over.hush(); said.act() }
                .heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(said.action, style = body(Night.accent, FontWeight.Bold))
            }
        }
    }
}
