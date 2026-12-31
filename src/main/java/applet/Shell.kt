package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.coroutineScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch

/** One screen as the shell sees it: a tab's root, or the place on top of it. */
private data class Scene(val tab: Tab, val place: Place?, val order: Int)

private fun Trail.scene(depth: Int = stack.size) = stack.getOrNull(depth - 1).let { Scene(tab, it, it?.order ?: 0) }

/** The whole signed-in applet: screens, tabs, the player and everything that opens over them. */
@Composable internal fun Shell(app: App) {
    val door = rememberPlayerDoor()
    val over = app.over
    val top by remember { derivedStateOf { when {
        over.question != null || over.up[Layer.Question] == true -> Layer.Question
        over.sheet != null || over.up[Layer.Sheet] == true -> Layer.Sheet
        app.permit != null || over.up[Layer.Protected] == true -> Layer.Protected
        app.cover != null || over.up[Layer.Cover] == true -> Layer.Cover
        !door.shut && !door.held -> Layer.Player
        else -> Layer.Pages
    } } }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    CompositionLocalProvider(LocalApp provides app, LocalOverlay provides app.over, LocalPlayer provides app.player) {
        Leaving(app)
        Box(Modifier.fillMaxSize()) {
            // Under anything else this keeps its place and takes no touch, key or spoken action.
            InLayer(Layer.Pages, { top }) { Column(Modifier.fillMaxSize().inert { top != Layer.Pages }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
                Notices(app)
                // A new account, or none, starts over. A screen that was still leaving goes with the lists it showed.
                // Settings hold nothing of the account that the cover is for, so they stay open. They stand alone then.
                if (app.site.checking || app.site.disputed) app.trail.top?.path.let {
                    if (ofSettings(it)) key(it) { Box(Modifier.weight(1f).fillMaxWidth()) { Screen(app, app.trail.scene()) } } else Asking(app, Modifier.weight(1f))
                } else key(app.site.tenure) { Scenes(app, Modifier.weight(1f)) { top == Layer.Pages && door.shut } }
                if (!door.full) key(app.over.drops) { MessageHost(app.over) }
                if (!typing) Covered(door.whole && !door.held) { Below(app, door) }
            } }
            InLayer(Layer.Player, { top }) { FullPlayer(app.player, door, app.playerActions(door::raise, door::lower)) { top > Layer.Player } }
            // The player covers the usual place for messages, so it shows them itself.
            if (door.full) key(app.over.drops) { MessageHost(app.over, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 60.dp).inert { top > Layer.Player }) }
            InLayer(Layer.Cover, { top }) { key(app.over.drops) { CoverPage(app) { top > Layer.Cover } } }
            InLayer(Layer.Protected, { top }) { ProtectedPage(app) }
            Overlays(app.over) { top }
            if (PLAYABLE) StopAbove(app.sound)
        }
    }
}

/** Lies above everything else, from the press of Play until the page is confirmed silent. Pressing it again asks again. */
@Composable private fun BoxScope.StopAbove(sound: Sound) {
    if (!sound.pending && !sound.allowed && !sound.stopping) return
    Row(Modifier.align(Alignment.TopCenter).zIndex(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        .press("Stop the sound") { sound.stop() }.heightIn(min = 48.dp).padding(vertical = 4.dp).background(Night.page, colors.shape)
        .border(1.dp, Night.line, colors.shape).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(Icon.Close, Night.text, size = 18.dp)
        Text(if (sound.stopping) "Stopping…" else "Stop", style = TextStyle(Night.text, 14.sp, FontWeight.Bold), maxLines = 1)
    }
}

/**
 * Back when no screen has its own use for it: the page before, then Home, then out. It is here from the first moment,
 * so it also answers while the account is being checked and no screen is drawn. Before Android 12 the system would
 * end the applet on the way out, and the next visit would start from nothing.
 */
@Composable private fun Leaving(app: App) {
    val activity = rememberActivity()
    val last = app.trail.stack.isEmpty() && app.trail.tab == Tab.Home
    BackHandler(!last || Build.VERSION.SDK_INT < 31 && activity?.isTaskRoot == true) { if (!app.back()) activity?.moveTaskToBack(true) }
}

/** Leaves [content] out while something covers it, and keeps the room it had. */
@Composable private fun ColumnScope.Covered(hidden: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var tall by remember { mutableIntStateOf(0) }
    if (hidden) Spacer(Modifier.height(with(LocalDensity.current) { tall.toDp() }))
    else Column(Modifier.fillMaxWidth().onSizeChanged { tall = it.height }, content = content)
}

/** The settings and everything opened from them. */
private fun ofSettings(path: String?) = path in setOf(SETTINGS, STORAGE, ABOUT) || path?.startsWith(PREFS) == true

/** The mini player and the tabs. Settings hide both, and the queue keeps only the player. On their way out they do nothing. */
@Composable private fun ColumnScope.Below(app: App, door: PlayerDoor) {
    val path = app.trail.top?.path
    val player = path !in setOf(EDIT, ADD) && !ofSettings(path)
    val tabs = player && path != "/queue"
    val size = Motion.move<IntSize>()
    AnimatedVisibility(player, enter = expandVertically(size, Alignment.Top), exit = shrinkVertically(size, Alignment.Top)) {
        Column(Modifier.fillMaxWidth().inert { !player }) { MiniPlayer(app.player, door, app.host.visited, app.playerActions(door::raise, door::lower)) }
    }
    AnimatedVisibility(tabs, enter = expandVertically(size, Alignment.Top), exit = shrinkVertically(size, Alignment.Top)) { Column(Modifier.fillMaxWidth().inert { !tabs }) { TabBar(app) } }
    val floor by animateColorAsState(if (tabs) colors.bar else if (player) Night.page else colors.page, Motion.state(), label = "floor")
    Spacer(Modifier.fillMaxWidth().background(floor).windowInsetsBottomHeight(WindowInsets.navigationBars))
}

/** Everything that keeps running for the open profile, whichever screen is in front. It draws nothing. */
@Composable internal fun Work(app: App) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(app) {
        launch {
            // Nothing keeps asking Spotify's pages while the applet is out of sight.
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try { coroutineScope { launch { app.stage.run() }; launch { app.site.run() } } } finally { app.sleep() }
            }
        }
        launch { app.actions.watch() }
        launch { app.player.run(lifecycle) }
    }
    LaunchedEffect(app.risen) { if (app.risen > 0) app.trail.tab.path?.let { app.site.view(it).scroll.reach(0) } }
    val path = app.actions.subject ?: app.trail.path
    val account = app.site.account
    // The page that lists things also loads public details. Those bring themselves.
    val details = app.actions.subject == null && app.trail.top?.public == true && account == Account.Member
    val checking = app.site.checking
    LaunchedEffect(path, account, details, checking) {
        if (!checking && !details && path != null && path.startsWith("/") && (account == Account.Member || path in setOf("/", "/search", "/concerts") || path.startsWith("/genre/")))
            app.site.want(path)
    }
    val privacy = app.actions.of(SETTINGS).firstOrNull { it.label.endsWith("private session") }?.label
    LaunchedEffect(privacy, account) {
        if (account != Account.Member) app.hidden = null
        else if (privacy != null) app.hidden = privacy.startsWith("End")
    }
    // A place opened from a bare link learns its album from Spotify's own page when that is quicker.
    val place = app.trail.top
    val album = app.site.album
    LaunchedEffect(place, album) {
        if (place != null && album != null && place.kind == "album" && album.id == place.id && place.album == null) {
            place.album = album
            if (place.title.isEmpty()) place.title = album.title
            place.failed = false
        }
    }
}

/**
 * Stands in place of every screen after a visit to Spotify, until it says whose lists these are. Settings can be
 * opened from it at any time, and asking again or opening Spotify as soon as it has taken long.
 */
@Composable private fun Asking(app: App, modifier: Modifier) = Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
    if (app.site.disputed && app.site.mute) Empty("Spotify’s pages don’t agree", "The page that plays says you’re signed out, and it can’t name your account until you open it. If Android asks something there, answer it, then close the page.",
        action = "Open Spotify", second = "Try again", other = { app.site.reload() }) { app.host.website() }
    else if (app.site.disputed && app.site.torn) Empty("Spotify’s pages don’t agree", "One of them says you’re signed out. Your lists stay hidden until that is cleared up.",
        action = "Try again", second = "Open Spotify", other = { app.host.website() }) { app.site.reload() }
    else if (app.site.disputed || app.site.unsure) Empty("Spotify hasn’t said who’s signed in", "Your lists stay hidden until it does. Its page may be waiting for an answer from you.",
        action = "Try again", second = "Open Spotify", other = { app.host.website() }) { app.site.reload() }
    else {
        Column(Modifier.padding(horizontal = Gutter, vertical = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text("Checking who’s signed in", style = body(weight = FontWeight.Bold))
            Text("Your lists come back as soon as Spotify names your account.", Modifier.padding(top = 4.dp), small())
        }
        RowBones(3)
    }
    Link("Settings", Modifier.padding(horizontal = 28.dp)) { app.open(SETTINGS, "Settings") }
}

/** At most one line, the most urgent first. Each says what is wrong and what can be done. */
@Composable private fun Notices(app: App) {
    val site = app.site
    when {
        site.offline && app.trail.tab == Tab.Search && app.trail.stack.isEmpty() && app.search.asked.isNotEmpty() ->
            Banner("You’re offline. Searching this phone only.", Icon.Offline, "Retry") { site.reload() }
        site.offline -> Banner("You’re offline. Showing what was here last.", Icon.Offline, "Retry") { site.reload() }
        site.unreached -> Banner("Couldn’t reach Spotify. Check your connection.", Icon.Offline, "Try again") { site.reload() }
        site.clash -> Banner("Spotify has two different accounts open.", Icon.Person, "Log in") { app.host.login() }
        site.account == Account.Expired -> Banner("Spotify signed you out.", Icon.Person, "Log in") { app.host.login() }
        site.shut && site.owner != null -> Banner("Your lists stopped updating.", Icon.Warning, "Restart") {
            app.over.ask("Open your lists again?", "The applet restarts, which stops the music. You stay logged in.", "Restart", "Not now") { app.host.restart() }
        }
        app.actions.unresolved -> Banner("A change may not have reached Spotify.", Icon.Warning, "Check") { app.actions.review() }
        site.broken -> Banner("This page stopped updating.", Icon.Warning, "Retry") { site.reload() }
        site.notice == "cookies" -> Banner("Spotify is asking about cookies.", Icon.Info, "Answer") { app.host.website() }
        site.notice == "offer" -> Banner("Spotify is showing an offer.", Icon.Info, "See it") { app.host.website() }
        app.hidden == true && site.owner != null -> Banner("Private session. Nobody sees what you play.", Icon.Hidden, "End") { app.privacy(false) }
        else -> Banner(null)
    }
}

/** Where this screen stands, in widths of the window, while [open] is the one in front. */
private fun Scene.aside(open: Scene) = when {
    open == this || Motion.still -> 0f
    open.tab != tab -> if (tab.ordinal > open.tab.ordinal) 1 / 14f else -1 / 14f
    order > open.order -> 1f
    else -> -.25f
}

/** Screens that Back or a tab can lead to. The same address appears once, because its list has one place to scroll to. */
private fun Trail.near(): List<Scene> {
    val under = (stack.size - 1 downTo maxOf(0, stack.size - 2)).map(::scene)
    return (listOf(scene()) + under + Tab.entries.map { Scene(it, null, 0) }).distinctBy {
        // A shelf shares Home's address and still has its own list.
        val path = it.place?.path ?: it.tab.path
        if (it.place != null && path == "/") it.place.title else path ?: it.tab
    }
}

/**
 * The screens. A few that were just open stay together out of sight, neither measured nor drawn, so going back
 * moves them in at once instead of building them while the finger or the movement waits.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalTransitionApi::class)
@Composable private fun Scenes(app: App, modifier: Modifier, front: () -> Boolean) {
    val trail = app.trail
    val now = trail.scene()
    val seek = remember { SeekableTransitionState(now) }
    val still = reducedMotion()
    // How far a finger has pulled Back, or nothing. One job follows it, so an older step never lands after a newer one.
    var pulled by remember { mutableStateOf<Float?>(null) }
    val pulling by remember { derivedStateOf { pulled != null } }
    LaunchedEffect(now, pulling) {
        if (pulling && trail.stack.isNotEmpty()) {
            val under = trail.scene(trail.stack.size - 1)
            snapshotFlow { pulled }.filterNotNull().collect { seek.seekTo(it * .5f, under) }
        } else if (seek.targetState != now || seek.currentState != now) seek.animateTo(now)
    }
    BackGesture(trail.stack.isNotEmpty() || trail.tab != Tab.Home,
        progress = { if (!still && trail.stack.isNotEmpty()) pulled = it }, cancel = { pulled = null }) { pulled = null; app.back() }
    val transition = rememberTransition(seek, label = "screens")
    val from = transition.currentState
    val to = transition.targetState
    val moving = from != to || transition.isRunning
    val alive = remember { ArrayList<Scene>() }
    val seen = remember { ArrayList<Scene>() }
    if (!moving) { seen.clear(); trail.near().let { near -> alive.retainAll { it == from || it in near } } }
    for (one in listOf(from, to)) if (one !in seen) seen += one
    for (one in listOf(from, to, now)) if (one !in alive) alive += one
    SharedTransitionLayout(modifier.fillMaxWidth()) {
        for (scene in alive.toList()) key(scene) {
            val shared = transition.createChildTransition(label = "screen") { if (it == scene) EnterExitState.Visible else EnterExitState.PostExit }
            val morph = remember(shared) { Morph(this@SharedTransitionLayout, shared) { scene == trail.scene() || scene == transition.currentState || scene == transition.targetState } }
            val aside = transition.animateFloat({ tween(length(initialState, targetState), easing = Motion.Settle) }, "place") { scene.aside(it) }
            val clear = transition.animateFloat({ tween(if (still) Motion.PRESS else if (targetState == scene) Motion.TAB else Motion.TAB / 2) }, "fade") {
                if (it != scene && (Motion.still || it.tab != scene.tab)) 0f else 1f
            }
            val shown by rememberUpdatedState(scene in seen)
            val open by rememberUpdatedState(front)
            CompositionLocalProvider(LocalMorph provides morph, LocalChosen provides remember { { scene == trail.scene() } },
                LocalFront provides remember { { open() && scene == trail.scene() } }) {
                // The view behind is already the page's colour. A screen paints its own only while it moves over another.
                val page = colors.page
                Box(Modifier.zIndex(scene.order.toFloat()).layout { content, room ->
                    if (!shown) layout(room.maxWidth, room.maxHeight) { }
                    else content.measure(room).let { layout(it.width, it.height) { it.place(0, 0) } }
                }.fillMaxSize().graphicsLayer {
                    translationX = size.width * aside.value; alpha = clear.value
                    // Each part fades by itself, so the graphics chip needs no second copy of the whole screen.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                    .inert { !open() || scene != trail.scene() }.drawBehind { if (moving) drawRect(page) }) { Screen(app, scene) }
            }
        }
    }
}

private fun length(from: Scene, to: Scene) = when {
    Motion.still -> Motion.PRESS
    from.tab != to.tab -> Motion.TAB
    to.order > from.order -> Motion.PAGE_IN
    else -> Motion.PAGE_OUT
}

@Composable private fun Screen(app: App, scene: Scene) {
    val place = scene.place
    if (place == null) when (scene.tab) {
        Tab.Home -> HomeScreen(app)
        Tab.Search -> SearchScreen(app)
        Tab.Library -> LibraryScreen(app)
    } else when {
        place.path == "/" -> ShelfScreen(app, place)
        place.path == "/queue" -> QueueScreen(app)
        place.path == SETTINGS -> SettingsScreen(app, place)
        place.path == STORAGE -> StorageScreen(app)
        place.path == ABOUT -> AboutScreen(app)
        place.path == EDIT -> EditScreen(app)
        place.path == ADD -> AddScreen(app, place)
        place.path == BLEND -> BlendScreen(app)
        place.path.startsWith(PREFS) -> PrefScreen(app, place)
        place.above != null -> ShelfPage(app, place, place.above)
        !place.public -> ListScreen(app, place)
        place.kind == "album" -> AlbumScreen(app, place)
        place.kind == "artist" -> ArtistScreen(app, place)
        place.kind == "episode" -> EpisodeScreen(app, place)
        else -> ShowScreen(app, place)
    }
}

/** The selected mark is one line that glides between the tabs. Create is no page: it opens a sheet over the one that is open. */
@Composable private fun TabBar(app: App) {
    val now = app.trail.tab
    val at = animateFloatAsState(now.ordinal.toFloat(), Motion.move(), label = "tab")
    val line = colors.line
    val mark = colors.accent
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(Modifier.fillMaxWidth().background(colors.bar).drawBehind {
        val wide = size.width / (Tab.entries.size + 1)
        drawRect(line, size = Size(size.width, 1.dp.toPx()))
        val x = wide * at.value
        drawRect(mark, Offset(if (rtl) size.width - x - wide else x, 0f), Size(wide, 2.dp.toPx()))
    }) {
        for (tab in Tab.entries) {
            val on = tab == now
            val tint = animateColorAsState(if (on) colors.accent else colors.muted, Motion.state(), label = "tint")
            TabCell(tab.label, tab.icon, { tint.value }, on, Modifier.weight(1f).semantics { selected = on }.press(role = Role.Tab) { app.choose(tab) })
        }
        colors.muted.let { muted -> TabCell("Create", Icon.Plus, { muted }, false, Modifier.weight(1f).press { app.create() }) }
    }
}

/** The colour is read only while drawing, so a change of tab never sizes the labels again. */
@Composable private fun TabCell(label: String, icon: Icon, tint: () -> Color, on: Boolean, modifier: Modifier) =
    Column(modifier.heightIn(min = 56.dp).padding(top = 8.dp, bottom = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Glyph(icon, tint, on)
        // Four labels share the width. The largest text sizes give up a little only where a label would be cut.
        BasicText(label, Modifier.padding(top = 2.dp),
            TextStyle(fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontFamily = Sans, textAlign = TextAlign.Center),
            maxLines = 1, softWrap = false, color = { tint() }, autoSize = TextAutoSize.StepBased(9.sp, 11.sp, .25.sp))
    }

/** A cover at full width on the night page. */
@Composable private fun CoverPage(app: App, covered: () -> Boolean) {
    val wanted = app.cover
    var kept by remember { mutableStateOf(wanted) }
    if (wanted != null) kept = wanted
    val still = reducedMotion()
    AnimatedVisibility(wanted != null, enter = fadeIn(tween(Motion.STATE)) + if (still) EnterTransition.None else scaleIn(tween(Motion.PAGE_IN, easing = Motion.Settle), .92f),
        exit = fadeOut(tween(Motion.STATE)) + if (still) ExitTransition.None else scaleOut(tween(Motion.STATE), .95f)) {
        val (art, title, byline) = kept ?: return@AnimatedVisibility
        val scope = rememberCoroutineScope()
        val pull = remember { Slide(0f, scope) }
        Up(app.over, Layer.Cover)
        BackGesture(true, { if (!still && app.cover != null) pull.set(it) }, { pull.to(0f) }) { app.cover = null }
        // It takes every touch itself, so none reaches the rows and Play buttons behind the picture.
        BoxWithConstraints(Modifier.fillMaxSize().inert { covered() || app.cover == null }.graphicsLayer { val s = 1f - .1f * pull.value; scaleX = s; scaleY = s }
            .background(Night.page).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "Cover" }.safeDrawingPadding()) {
            // A short window gives up some of the picture, so its name and Close keep their room.
            val side = minOf(maxWidth, maxHeight - 200.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth()) { IconButton(Icon.Close, "Close", Modifier.padding(4.dp), tint = Night.text) { app.cover = null } }
                Picture(art, Modifier.size(side), name = title, large = true)
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Gutter, vertical = 28.dp), Arrangement.Bottom, Alignment.CenterHorizontally) {
                    Text(title, style = TextStyle(Night.text, 18.sp, FontWeight.Bold, lineHeight = 24.sp, textAlign = TextAlign.Center), maxLines = 3)
                    if (byline.isNotEmpty()) Text(byline, Modifier.padding(top = 2.dp), body(Night.muted).copy(textAlign = TextAlign.Center), maxLines = 2)
                }
            }
        }
    }
}
