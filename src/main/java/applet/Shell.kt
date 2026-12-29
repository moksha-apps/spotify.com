package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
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
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    CompositionLocalProvider(LocalApp provides app, LocalOverlay provides app.over, LocalPlayer provides app.player) {
        Work(app)
        Box(Modifier.fillMaxSize()) {
            // Under the open player this keeps its place and takes no touch, key or spoken action.
            Column(Modifier.fillMaxSize().inert { door.whole }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
                Notices(app)
                // A new account, or none, starts over. A screen that was still leaving goes with the lists it showed.
                if (app.site.checking) Asking(app, Modifier.weight(1f)) else key(app.site.tenure) { Scenes(app, Modifier.weight(1f)) }
                if (!door.full) key(app.over.drops) { MessageHost(app.over) }
                if (!typing) Covered(door.whole) { Below(app, door) }
            }
            FullPlayer(app.player, door, app.playerActions(door::raise, door::lower))
            // The player covers the usual place for messages, so it shows them itself.
            if (door.full) key(app.over.drops) { MessageHost(app.over, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 60.dp)) }
            key(app.over.drops) { CoverPage(app) }
            ProtectedPage(app)
            Overlays(app.over)
        }
    }
}

/** Leaves [content] out while something covers it, and keeps the room it had. */
@Composable private fun ColumnScope.Covered(hidden: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var tall by remember { mutableIntStateOf(0) }
    if (hidden) Spacer(Modifier.height(with(LocalDensity.current) { tall.toDp() }))
    else Column(Modifier.fillMaxWidth().onSizeChanged { tall = it.height }, content = content)
}

/** The mini player and the tabs. Settings hide both, and the queue keeps only the player. */
@Composable private fun ColumnScope.Below(app: App, door: PlayerDoor) {
    val path = app.trail.top?.path
    val player = path !in setOf(SETTINGS, STORAGE, ABOUT, EDIT, ADD) && path?.startsWith(PREFS) != true
    val tabs = player && path != "/queue"
    val size = Motion.move<IntSize>()
    AnimatedVisibility(player, enter = expandVertically(size, Alignment.Top), exit = shrinkVertically(size, Alignment.Top)) {
        MiniPlayer(app.player, door, app.host.visited, app.playerActions(door::raise, door::lower))
    }
    AnimatedVisibility(tabs, enter = expandVertically(size, Alignment.Top), exit = shrinkVertically(size, Alignment.Top)) { TabBar(app) }
    val floor by animateColorAsState(if (tabs) colors.bar else if (player) Night.page else colors.page, Motion.state(), label = "floor")
    Spacer(Modifier.fillMaxWidth().background(floor).windowInsetsBottomHeight(WindowInsets.navigationBars))
}

@Composable private fun Work(app: App) {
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

/** Stands in place of every screen after a visit to Spotify, until it says whose lists these are. */
@Composable private fun Asking(app: App, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    if (app.site.unsure) Empty("Spotify hasn’t said who’s signed in", "Your lists stay hidden until it does. Its page may be waiting for an answer from you.",
        action = "Try again", second = "Open Spotify", other = { app.host.website() }) { app.site.reload() }
    else {
        Column(Modifier.padding(horizontal = Gutter, vertical = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text("Checking who’s signed in", style = body(weight = FontWeight.Bold))
            Text("Your lists come back as soon as Spotify names your account.", Modifier.padding(top = 4.dp), small())
        }
        RowBones()
    }
}

/** At most one line, the most urgent first. Each says what is wrong and what can be done. */
@Composable private fun Notices(app: App) {
    val site = app.site
    when {
        site.offline && app.trail.tab == Tab.Search && app.trail.stack.isEmpty() && app.search.asked.isNotEmpty() ->
            Banner("You’re offline. Searching this phone only.", Icon.Offline, "Retry") { site.reload(); app.search.retry() }
        site.offline -> Banner("You’re offline. Showing what was here last.", Icon.Offline, "Retry") { site.reload() }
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable private fun Scenes(app: App, modifier: Modifier) {
    val trail = app.trail
    val now = trail.scene()
    val seek = remember { SeekableTransitionState(now) }
    val scope = rememberCoroutineScope()
    val still = reducedMotion()
    LaunchedEffect(now) { if (seek.targetState != now || seek.currentState != now) seek.animateTo(now) }
    BackGesture(trail.stack.isNotEmpty() || trail.tab != Tab.Home,
        progress = { amount -> if (!still && trail.stack.isNotEmpty()) scope.launch { seek.seekTo(amount * .5f, trail.scene(trail.stack.size - 1)) } },
        cancel = { scope.launch { seek.animateTo(trail.scene()) } }) { app.back() }
    val transition = rememberTransition(seek, label = "screens")
    SharedTransitionLayout(modifier.fillMaxWidth()) {
        transition.AnimatedContent(Modifier.fillMaxSize(), transitionSpec = {
            val from = initialState; val to = targetState
            when {
                from.tab != to.tab -> Motion.tab(to.tab.ordinal > from.tab.ordinal, still)
                to.order > from.order -> Motion.push(still)
                else -> Motion.pop(still)
            }
        }) { scene ->
            CompositionLocalProvider(LocalMorph provides Morph(this@SharedTransitionLayout, this)) {
                // The view behind is already the page's colour. A screen paints its own only while it moves over another.
                val page = colors.page
                Box(Modifier.fillMaxSize().inert { scene != trail.scene() }.drawBehind {
                    if (transition.currentState != transition.targetState || transition.isRunning) drawRect(page)
                }) { Screen(app, scene) }
            }
        }
    }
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
        place.path == SETTINGS -> SettingsScreen(app)
        place.path == STORAGE -> StorageScreen(app)
        place.path == ABOUT -> AboutScreen(app)
        place.path == EDIT -> EditScreen(app)
        place.path == ADD -> AddScreen(app)
        place.path == BLEND -> BlendScreen(app)
        place.path.startsWith(PREFS) -> PrefScreen(app, place)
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
            val tint by animateColorAsState(if (on) colors.accent else colors.muted, Motion.state(), label = "tint")
            TabCell(tab.label, tab.icon, tint, on, Modifier.weight(1f).semantics { selected = on }.press(role = Role.Tab) { app.choose(tab) })
        }
        TabCell("Create", Icon.Plus, colors.muted, false, Modifier.weight(1f).press { app.create() })
    }
}

@Composable private fun TabCell(label: String, icon: Icon, tint: Color, on: Boolean, modifier: Modifier) =
    Column(modifier.heightIn(min = 56.dp).padding(top = 8.dp, bottom = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Glyph(icon, tint, wash = on)
        // Four labels share the width. The largest text sizes give up a little only where a label would be cut.
        BasicText(label, Modifier.padding(top = 2.dp),
            TextStyle(tint, 11.sp, if (on) FontWeight.Bold else FontWeight.Medium, fontFamily = Sans, textAlign = TextAlign.Center),
            maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, 11.sp, .25.sp))
    }

/** A cover at full width on the night page. */
@Composable private fun CoverPage(app: App) {
    val wanted = app.cover
    var kept by remember { mutableStateOf(wanted) }
    if (wanted != null) kept = wanted
    val still = reducedMotion()
    AnimatedVisibility(wanted != null, enter = fadeIn(tween(Motion.STATE)) + if (still) EnterTransition.None else scaleIn(tween(Motion.PAGE_IN, easing = Motion.Settle), .92f),
        exit = fadeOut(tween(Motion.STATE)) + if (still) ExitTransition.None else scaleOut(tween(Motion.STATE), .95f)) {
        val (art, title, byline) = kept ?: return@AnimatedVisibility
        val pull = remember { mutableFloatStateOf(0f) }
        BackGesture(wanted != null, { if (!still) pull.floatValue = it }, { pull.floatValue = 0f }) { app.cover = null }
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { val s = 1f - .1f * pull.floatValue; scaleX = s; scaleY = s }
            .background(Night.page).safeDrawingPadding()) {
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
