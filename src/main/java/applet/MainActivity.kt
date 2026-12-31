package applet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.Density
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.*
import computer.nirvana.moksha.sdk.Session
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private const val NOBODY = -1
/** How long the person rests before the player's page opens for a guest, whose public rows come from it. */
private const val SOON = 700L

/** Owns the browser session, its sound and the profile it belongs to. Screens reach it as [Host]. */
class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("profiles", MODE_PRIVATE) }
    private val webView by lazy { MokshaSettings.engine(this) == BrowserEngine.WEBVIEW }
    private var theme by mutableStateOf(Theme.Moksha)
    private var scale by mutableFloatStateOf(1f)
    private var shape by mutableStateOf("List")
    private var counted by mutableStateOf(true)

    private var session: Session? = null
    private var app by mutableStateOf<App?>(null)
    private var active by mutableIntStateOf(0)
    private var profiles by mutableStateOf(Profiles(emptyList(), 0, 1, false))
    /** Which sign-in to open is not known, so the person says. Nothing opens until then. */
    private var choosing by mutableStateOf(false)
    private var unsaved by mutableStateOf(false)
    /** An older copy of the notes is there and couldn't be kept yet. Nothing opens until the person tries again and it is. */
    private var uncopied by mutableIntStateOf(0)
    private var again = CompletableDeferred<Unit>()
    private var busy by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    /** The page was closed because its sound could not be turned off. */
    private var loud = false
    /** The first choice is still to be made: log in or look around. Spotify opens only after it. */
    private var welcome by mutableStateOf(false)
    /** Logging in from the welcome screen is under way. */
    private var joining by mutableStateOf(false)
    private var arriving: Job? = null
    /** What the welcome screen says about the last try. */
    private var told by mutableStateOf("")
    private lateinit var root: FrameLayout
    private lateinit var surface: ComposeView
    private var resumed by mutableStateOf(false)
    private var seen by mutableStateOf(false)
    private var websiteVisible by mutableStateOf(false)

    private val host = object : Host {
        override val activity get() = this@MainActivity
        override val visited get() = seen
        override val stops get() = when (minutesLeft) {
            0 -> ""
            END -> if (app?.player?.now?.episode == true) "after this episode" else "after this song"
            else -> "in $minutesLeft min"
        }
        override val profiles get() = this@MainActivity.profiles.ready
        override val profile get() = active
        override var appearance: Theme
            get() = theme
            set(value) { theme = value; prefs.edit().putString("appearance", value.name).apply(); updateBars() }
        override var textScale: Float
            get() = scale
            set(value) { scale = value; prefs.edit().putFloat("textScale", value).apply() }
        override var layout: String
            get() = shape
            set(value) { shape = value; prefs.edit().putString("layout", value).apply() }
        override var still: Boolean
            get() = Motion.calm
            set(value) { Motion.calm = value; prefs.edit().putBoolean("still", value).apply() }
        override var plays: Boolean
            get() = counted
            set(value) { counted = value; prefs.edit().putBoolean("plays", value).apply() }
        override fun website(page: PlayerPage?, title: String, detail: String) = visit(page, title, detail)
        override fun outside(link: Outside) = leave(link)
        override fun login() = logIn()
        override val sleep get() = if (minutesLeft == 0) 0 else chosenMinutes
        override fun timer(minutes: Int) = setTimer(minutes)
        override fun permit(done: () -> Unit) = askProtected(done)
        override fun restart() = startOver()
        override fun switchTo(profile: Int) = this@MainActivity.switchTo(profile)
        override fun addProfile() = this@MainActivity.switchTo(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val noisy = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, noisy)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        root = FrameLayout(this)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val shown = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (shown != keyboard) { keyboard = shown; hands.touch() }
            ViewCompat.onApplyWindowInsets(view, insets)
        }
        // The first read of a settings file waits for the disk.
        scope.launch {
            val traces = withContext(Dispatchers.IO) { webView; traces() }
            // Reading the notes is what changes the files, so nothing reads them before the copy is there.
            while (!withContext(Dispatchers.IO) { keepEarly() }) {
                if (root.childCount == 0) root.addView(foreground())
                uncopied++
                again = CompletableDeferred()
                again.await()
            }
            uncopied = 0
            root.removeAllViews()
            begin(savedInstanceState, traces)
        }
    }

    /** Android reads a damaged file as an empty one, so the file itself says whether there was anything before. */
    private fun traces(): Boolean {
        val folder = File(applicationInfo.dataDir, "shared_prefs")
        return notebooks.any { File(folder, it).exists() } || kept.exists()
    }

    private val notebooks = listOf("profiles.xml", "profiles.xml.bak", "item-receipts.xml", "item-receipts.xml.bak")
    /** Where notes that couldn't be read are copied before a new profile takes their place. */
    private val kept by lazy { File(noBackupFilesDir, "unread-profiles") }

    /** Nothing is written here. A note of the wrong kind counts as missing. */
    private suspend fun begin(saved: Bundle?, traces: Boolean) {
        val notes = try { withContext(Dispatchers.IO) { prefs.all } } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
        profiles = Profiles.read(notes.orEmpty(), traces || notes == null)
        welcome = FirstVisit.pending(notes?.get("welcome") as? Boolean, !profiles.fresh)
        theme = Theme.entries.firstOrNull { it.name == notes?.get("appearance") } ?: Theme.Moksha
        scale = notes?.get("textScale") as? Float ?: 1f
        shape = (notes?.get("layout") as? String)?.takeIf { it in layouts } ?: "List"
        Motion.calm = notes?.get("still") as? Boolean ?: false
        counted = notes?.get("plays") as? Boolean ?: true
        updateBars()
        surface = foreground()
        surface.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        root.addView(surface)
        val chosen = profiles.open
        if (chosen == null) {
            active = NOBODY
            choosing = true
            busy = false
            return
        }
        active = chosen
        if (welcome) return run { busy = false }
        start(saved?.getBundle("place")?.takeIf { it.getInt("profile") == active })
    }

    private suspend fun start(place: Bundle? = null) {
        busy = true
        try {
            open(root, surface, place)
        } catch (_: Exception) {
            // Something inside can be cancelled by itself. Then Spotify didn't open, though nobody ended this.
            currentCoroutineContext().ensureActive()
            if (!isDestroyed) giveUp(root, surface)
        }
    }

    private suspend fun open(root: FrameLayout, surface: ComposeView, place: Bundle? = null) {
        val noted = scope.async(Dispatchers.IO) { getSharedPreferences("item-receipts", MODE_PRIVATE).also { it.all } }
        val profile = withContext(Dispatchers.IO) { handleOf(active) }
        // The choice can be made while the sign-in is still being noted.
        if (!welcome && prefs.all["welcome"] == true) prefs.edit().putBoolean("welcome", false).apply()
        val client = Session.open(this, Bindings.CONFIG, Bindings.MODULE, profile = profile)
        session = client
        val receipts = noted.await()
        // Both pages of Spotify go under what is already drawn.
        // The one with the lists is only ever read. Nobody can see it, so it takes no touch and is not read aloud.
        val catalogHost = object : FrameLayout(this) {
            override fun dispatchTouchEvent(event: MotionEvent) = false
        }
        catalogHost.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        root.addView(catalogHost, 0)
        val playerHost = FrameLayout(this).also { root.addView(it, 1) }
        val own = active
        val muted = prefs.all["mute-$own"].let { it != null && it != false }
        val sound = Sound(client, scope, webView, muted) { prefs.edit().putBoolean("mute-$own", it).apply() }
        sound.bring = { session === client && player(client, root, playerHost, surface, sound).await() }
        sound.lost = { late ->
            // Closing the page ends its sound whatever else it still answers. It gets one more second to go
            // quiet by itself. In front it is never closed, and there nothing was heard to begin with.
            // When that has taken too long already, it doesn't wait for another try that may hang as well.
            if (session === client && (late || closing?.isActive != true)) {
                closing?.cancel()
                closing = scope.launch {
                    snapshotFlow { websiteVisible }.first { !it }
                    if (!(if (late) sound.silent else sound.cut()) && session === client) { loud = true; giveUp(root, surface) }
                }
            }
        }
        window.setBackgroundDrawable(null)
        val over = Overlay()
        val player = Player(client, sound)
        val catalog = Catalog(client, catalogHost, scope)
        catalog.loose = { if (session === client) { loud = true; giveUp(root, surface) } }
        val stage = Stage(client, scope, sound, webView, Attempts { getSharedPreferences("start", MODE_PRIVATE) })
        val site = Site(client, scope, catalog, stage)
        stage.site = site
        val watch = unreached(catalogHost, site)
        root.viewTreeObserver.addOnGlobalLayoutListener(watch)
        player.ours = { site.agreed }
        player.proven = { site.agreed && client.accountScope("main").let { it != null && it == site.owner } }
        val actions = Actions(client, receipts, site, over, scope)
        site.absent = { prepare(client, sound, SOON) }
        site.present = { if (session === client && patience == SOON && waiting?.isActive == true) { waiting?.cancel(); later(client, site, sound) } }
        app = App(host, site, stage, catalog, Search(client, catalog, scope), actions, over, player, sound, scope).apply {
            place?.let(::restore)
            // Left while it was still opening. Coming back lifts this.
            if (!resumed) leave()
        }
        // The page with the lists starts to load before the screens are built.
        scope.launch { try { catalog.mount(drawn = false) } catch (stop: CancellationException) { throw stop } catch (_: Exception) { } }
        later(client, site, sound)
        busy = false
        // Nobody waits for this, so it comes well after everything else has opened. It ends with this session.
        val tidy = if (profiles.fresh || profiles.unread) null else scope.launch(Dispatchers.IO) { delay(30_000); dropEarly { isActive && session === client } }
        try {
            client.onSignal { signal -> if (session === client) heard(client, signal) }.use {
                client.failure.collect { if (it != null && session === client) error("Session closed") }
            }
        } finally { tidy?.cancel(); root.viewTreeObserver.removeOnGlobalLayoutListener(watch) }
    }

    /**
     * The SDK says that a page didn't load only in a notice above that page, and this page lies under the screens.
     * So its notice is looked for after each layout, and the screens say it in a row of their own.
     */
    private fun unreached(host: FrameLayout, site: Site): ViewTreeObserver.OnGlobalLayoutListener {
        val id = resources.getIdentifier("moksha_offline", "string", packageName)
        val words = if (id == 0) null else getString(id)
        val found = ArrayList<View>()
        return ViewTreeObserver.OnGlobalLayoutListener {
            found.clear()
            // Only views that are showing are found.
            if (words != null) host.findViewsWithText(found, words, View.FIND_VIEWS_WITH_TEXT)
            site.unreached = found.isNotEmpty()
        }
    }

    private var playing: Deferred<Boolean>? = null

    /**
     * Opens Spotify's page that plays, once, for everyone who asks. The screens move into its layer, and it is
     * silenced in the same step. One that doesn't open or can't be silenced closes everything, and the person
     * reads which of the two it was. An opening that is cancelled while the applet goes on has failed as well.
     *
     * The move can't be avoided. The SDK takes only a view without a parent, slides that same view down to show
     * the website, and gives focus to its own layer when a page opens. A stand-in would leave the screens lying
     * over the website, and the field would lose the cursor all the same. So this waits for a moment of rest.
     */
    private fun player(client: Session, root: FrameLayout, host: FrameLayout, surface: ComposeView, sound: Sound) = playing ?: scope.async {
        var there = false
        val quiet = try {
            root.removeView(surface)
            client.mount("main", host, surface, theme.page.toArgb(), SiteOptions(protectedMedia = webView)) { }
            there = true
            sound.begin()
        } catch (_: Exception) { currentCoroutineContext().ensureActive(); false }
        if (!quiet && session === client) { loud = there; giveUp(root, surface) }
        quiet && session === client
    }.also { playing = it }

    /** Waits until Home has its rows, or won't get any soon. */
    private suspend fun settled(site: Site) =
        snapshotFlow { site.account == Account.Member && site.page("/").let { it.rows != null || it.stuck } || site.broken || site.unsure || site.shut }.first { it }

    /** Somebody signed in reads their lists first, so the player's page waits for those and for a longer rest. */
    private fun later(client: Session, site: Site, sound: Sound) = scope.launch { settled(site); prepare(client, sound, 3_000) }

    private var waiting: Job? = null
    private var patience = 0L

    /**
     * Opens the player's page before anyone asks for it, once the person has done nothing for [quiet] milliseconds.
     * Opening takes the thread that draws, and it takes the cursor from a field. The screens are moved in the same
     * step as the last look at what the person is doing, so nothing can come in between.
     */
    private fun prepare(client: Session, sound: Sound, quiet: Long) {
        if (session !== client || playing != null || waiting?.isActive == true && patience <= quiet) return
        waiting?.cancel()
        patience = quiet
        waiting = scope.launch {
            hands.idle(quiet) { resumed && focused && !keyboard }
            if (session === client) sound.bring()
        }
    }

    /** Whether this window has the focus. A dialog or the notification shade takes it. */
    private var focused by mutableStateOf(false)
    private var keyboard by mutableStateOf(false)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        // The shade or a call is in front of Stop then, so nothing goes on behind it.
        if (!hasFocus) app?.sound?.run { if (pending || allowed) stop() }
        hands.touch()
    }

    private val hands = Hands()

    override fun onUserInteraction() {
        super.onUserInteraction()
        hands.touch()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> hands.down = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { hands.down = false; hands.touch() }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun heard(client: Session, signal: SessionSignal) {
        val app = app ?: return
        if (signal !is SessionSignal.Website) return
        if (signal.context == "browse") {
            if (!signal.visible) return
            app.search.requireSignIn()
            app.catalog.requireSignIn()
            tell(app, "Spotify needs you to check something first", "Open") { visit() }
            return
        }
        if (signal.context != "main") return
        websiteVisible = signal.visible
        app.stage.visible = signal.visible
        if (signal.visible) app.strayed()
        seen = true
        if (signal.visible) {
            app.search.siteOpened()
            return
        }
        app.sound.stop()
        app.search.siteClosed()
        app.stage.returned(signing)
        app.site.moved()
        // Only the person closes the page, so whatever Android asked there is dealt with.
        if (signing) { signing = false; scope.launch { checkLogin(client, app) } } else app.stage.settle()
        if (webView) scope.launch {
            val saved = try { client.flushProfile() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
            if (!saved && session === client) app.over.say("Spotify may ask you to log in again after a restart")
        }
    }

    private var signing = false
    /** Who was logged in when the login page opened. */
    private var before: String? = null

    private fun logIn() {
        if (busy) return
        before = app?.site?.holder
        visit(null, "Log in", login = true)
    }

    /** Waits for the check that follows this visit. What was known before it says nothing about it. */
    private suspend fun checkLogin(client: Session, app: App) {
        val was = before
        val done = withTimeoutOrNull(45_000) {
            snapshotFlow { websiteVisible || (!app.site.checking && app.site.account != Account.Checking) }.first { it }
        }
        if (session !== client || websiteVisible) return
        when {
            done == null -> tell(app, "Spotify hasn’t said who’s logged in", "Open Spotify") { visit() }
            app.member && was != null && app.site.holder == was -> app.over.say("You’re still logged in to the same account")
            app.member -> Unit
            else -> tell(app, if (was == null) "You’re not logged in yet" else "Nobody is logged in now", "Log in") { logIn() }
        }
    }

    /** The session is gone. A fresh view explains it, since the old one belonged to the browser. */
    private fun giveUp(root: FrameLayout, surface: ComposeView) {
        window.setBackgroundDrawable(ColorDrawable(theme.page.toArgb()))
        surface.disposeComposition()
        waiting?.cancel()
        websiteVisible = false
        setTimer(0)
        app?.sound?.close()
        app = null
        session?.close()
        session = null
        busy = false
        arriving?.cancel()
        joining = false
        failed = true
        root.removeAllViews()
        root.addView(foreground())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun foreground() = ComposeView(this).apply {
        Motion.read(contentResolver)
        setBackgroundColor(theme.page.toArgb())
        setContent {
            val page = theme.page.toArgb()
            SideEffect { setBackgroundColor(page) }
            // Searches and names stay out of the keyboard's learning.
            InterceptPlatformTextInput(interceptor = { request, next ->
                next.startInputMethod { editor ->
                    val connection = request.createInputConnection(editor)
                    editor.imeOptions = editor.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    connection
                }
            }) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalArtwork provides remember { Artwork() }, LocalTheme provides theme, LocalHands provides hands,
                    LocalDensity provides Density(density.density, density.fontScale * scale)) {
                    WatchMotion()
                    Box(Modifier.nestedScroll(hands), propagateMinConstraints = true) { Root() }
                }
            }
        }
    }

    @Composable private fun Root() {
        val ready = app
        // It stays in one place while the welcome screen gives way to the others, so the account is asked only once.
        if (ready != null) Work(ready)
        val step = FirstVisit.step(welcome && !choosing, !failed && !joining, joining)
        when {
            uncopied > 0 -> NotesUncopied(uncopied > 1) { again.complete(Unit) }
            step != FirstVisit.Continue -> Welcome(step == FirstVisit.Choose && resumed, { enter(true) }, { enter(false) }, told) {
                MokshaSettings.show(this)
            }
            ready != null -> Shell(ready)
            choosing && profiles.lost -> ProfilesLost(profiles.next != null, busy, unsaved, retry = ::startOver, renew = ::renew)
            choosing -> ProfileChooser(profiles, busy, unsaved, ::switchTo) { switchTo(null) }
            else -> Column(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
                RootHeader("Spotify")
                if (failed) Empty(if (loud) "Spotify was closed" else "Spotify didn’t open",
                    if (loud) "Its sound couldn’t be turned off, so its page was closed. Nothing plays now." else "Try again. If it keeps happening, choose another browser in Moksha Settings.", art = "sleep",
                    action = "Try again", second = "Moksha Settings", other = { MokshaSettings.show(this@MainActivity) }) { recreate() }
                else { ShelfBones(); ShelfBones() }
            }
        }
    }

    /** Looking around ends the first visit at once. Logging in ends it only when Spotify names the account. */
    private fun enter(login: Boolean) {
        if (!welcome || !resumed || failed || login && joining) return
        arriving?.cancel()
        told = ""
        if (!login) {
            signing = false
            joining = false
            arrive()
            if (app == null && !busy) scope.launch { start() }
            return
        }
        joining = true
        arriving = scope.launch {
            val known = prefs.contains(Profiles.key(active))
            if (app == null && !busy) scope.launch { start() }
            snapshotFlow { app != null && !busy }.first { it }
            val app = app ?: return@launch
            // A sign-in that was kept may need no login at all.
            if (known) withTimeoutOrNull(8_000) { snapshotFlow { app.site.account != Account.Checking && !app.site.checking }.first { it } }
            snapshotFlow { busy }.first { !it }
            if (!app.member) logIn()
            snapshotFlow { app.member && !app.site.checking }.first { it }
            joining = false
            arrive()
        }
    }

    private fun arrive() {
        welcome = false
        told = ""
        // Before there is a sign-in the choice is noted together with it.
        if (prefs.contains(Profiles.key(active))) prefs.edit().putBoolean("welcome", false).apply()
    }

    /** Says something where the person can see it. The welcome screen has its own line and its own Log in. */
    private fun tell(app: App, text: String, action: String = "", act: () -> Unit = {}) {
        if (!welcome) return app.over.say(text, action, act)
        joining = false
        told = if (text.endsWith(".")) text else "$text."
    }

    /** Only the very first profile is made here. A missing or unreadable one is never replaced. */
    private fun handleOf(index: Int): String {
        val key = Profiles.key(index)
        val notes = prefs.all
        notes[key]?.let { check(Profiles.valid(it)); return it as String }
        check(index == 0 && Profiles.read(notes).fresh)
        val handle = Profiles.create()
        // The sign-in and the choice of it are noted together, so a later launch never has to guess.
        if (!prefs.edit().putString(key, handle).putInt("active", index).putInt("count", 1).putBoolean("welcome", welcome).commit()) {
            // commit updates the in-memory map even when the disk write fails.
            prefs.edit().remove(key).remove("active").remove("count").remove("welcome").commit()
            error("Profile storage unavailable")
        }
        return handle
    }

    /** Opens another profile, or a new one when [index] is null. */
    private fun switchTo(index: Int?) {
        if (busy || index == active || (index != null && index !in profiles.ready)) return
        val target = index ?: profiles.next ?: return app?.over?.say("This phone has no room for another profile") ?: Unit
        busy = true
        unsaved = false
        scope.launch {
            val previous = session
            if (previous != null && webView) {
                try { withTimeoutOrNull(2_000) { previous.flushProfile() } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* A disconnected profile must not prevent switching to a different one. */ }
            }
            val saved = withContext(Dispatchers.IO) {
                val before = prefs.all
                // The new sign-in and the choice of it are noted together, so neither exists without the other.
                val edit = prefs.edit().putInt("active", target).putInt("count", Profiles.count(target, profiles.next))
                if (index == null) edit.putString(Profiles.key(target), Profiles.create())
                val ok = edit.commit()
                if (!ok) {
                    // commit updates the in-memory map even when the disk write fails.
                    val undo = prefs.edit()
                    for (key in listOf("active", "count")) when (val old = before[key]) {
                        is Int -> undo.putInt(key, old)
                        is String -> undo.putString(key, old)
                        else -> undo.remove(key)
                    }
                    if (index == null) undo.remove(Profiles.key(target))
                    undo.commit()
                }
                ok
            }
            if (!saved) {
                unsaved = true
                app?.over?.say("Couldn’t save the profile choice")
                busy = false
                return@launch
            }
            session = null
            previous?.close()
            recreate()
        }
    }

    /**
     * Starts a new profile after nothing stored here could be read. The old notes are copied as they are before
     * anything is written, and without that copy nothing is.
     */
    private fun renew() {
        val target = profiles.next ?: return
        if (busy || !profiles.lost) return
        busy = true
        unsaved = false
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    keepNotes()
                    val notes = try { prefs.all; prefs } catch (_: Throwable) {
                        // Android won't write to a file it can't open, so the copy is all that is left of it.
                        check(deleteSharedPreferences("profiles"))
                        getSharedPreferences("profiles", MODE_PRIVATE)
                    }
                    notes.edit().putString(Profiles.key(target), Profiles.create()).putInt("active", target)
                        .putInt("count", Profiles.count(target, target + 1)).putBoolean("welcome", true).commit()
                } catch (_: Exception) { false }
            }
            if (saved) return@launch recreate()
            unsaved = true
            busy = false
        }
    }

    private fun keepNotes() {
        val folder = File(kept, System.currentTimeMillis().toString())
        copyNotes(folder, notebooks)
        check(notebooks.all { same(File(folder, it), stored(it)) })
        check(pairs.keys.flatMap(::earlies).all { it.renameTo(File(folder, it.name)) })
    }

    /** Notes as they were before Android first read them. Each start that found others than these has its own copy. */
    private fun earlies(mark: String) = kept.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(mark) }
    /** Each file of notes with its older copy, by the name their copies get. */
    private val pairs = mapOf("before-reading" to notebooks.take(2), "before-receipts" to notebooks.drop(2))
    private fun stored(name: String) = File(File(applicationInfo.dataDir, "shared_prefs"), name)

    /**
     * When a write was cut short, Android puts the older copy in place of the newer file as it reads them. Both are
     * copied first, beside any copies that are still there. False when that isn't certain, and then nothing may
     * read them. Copies that differ from each other stay for good, since the newer file may name a profile, or a
     * change that was never confirmed, that the older doesn't. Without an older copy, reading changes nothing.
     * A second look follows at once, for a file that was just being written.
     */
    private fun keepEarly() = pairs.all { (mark, names) -> keepEarly(mark, names) || keepEarly(mark, names) }

    private fun keepEarly(mark: String, paired: List<String>): Boolean {
        val part = File(kept, "part")
        return try {
            val folder = stored(paired[0]).parentFile!!
            val names = folder.list()
            if (names == null) return !folder.exists()
            if (paired[1] !in names) return true
            val before = earlies(mark)
            if (before.any { old -> paired.all { same(File(old, it), stored(it)) } }) return true
            // Only a whole copy gets the name that counts.
            part.deleteRecursively()
            copyNotes(part, paired)
            check(paired.all { same(File(part, it), stored(it)) })
            val number = before.maxOfOrNull { it.name.substringAfterLast('-').toIntOrNull() ?: 0 } ?: 0
            check(part.renameTo(File(kept, "$mark-${number + 1}")))
            true
        } catch (_: Exception) {
            try { part.deleteRecursively(); kept.delete() } catch (_: Exception) { }
            false
        }
    }

    /** Files that can't be read count as different. */
    private fun same(one: File, other: File): Boolean = try {
        if (!one.exists() || !other.exists()) one.exists() == other.exists()
        else one.length() == other.length() && one.inputStream().use { left -> DataInputStream(other.inputStream()).use { right -> same(left, right) } }
    } catch (_: Exception) { false }

    private fun same(left: InputStream, right: DataInputStream): Boolean {
        val one = ByteArray(8192)
        val other = ByteArray(8192)
        while (true) {
            val size = left.read(one)
            if (size < 0) return right.read() < 0
            right.readFully(other, 0, size)
            for (at in 0 until size) if (one[at] != other[at]) return false
        }
    }

    /**
     * Drops only copies that hold nothing the notes could have lost: no newer file, or one like the older.
     * What can't be read or removed stays, and so do large ones. It looks at a few each time and stops after a
     * second or once nothing is [wanted] any more.
     */
    private fun dropEarly(wanted: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 1_000
        try {
            for ((old, paired) in pairs.flatMap { (mark, names) -> earlies(mark).map { it to names } }.shuffled().take(8)) {
                if (!wanted() || SystemClock.elapsedRealtime() > end) return
                val names = old.list() ?: continue
                if (names.sumOf { File(old, it).length() } > 1_000_000) continue
                if (paired[1] in names && (paired[0] !in names || same(File(old, paired[0]), File(old, paired[1])))) old.deleteRecursively()
            }
            // Goes only when nothing else was kept.
            kept.delete()
        } catch (_: Exception) { }
    }

    private fun copyNotes(folder: File, names: List<String>) {
        check(folder.mkdirs())
        for (name in names) {
            val file = stored(name)
            if (!file.exists()) continue
            FileOutputStream(File(folder, name)).use { copy -> file.inputStream().use { it.copyTo(copy) }; copy.fd.sync() }
        }
    }

    /** Another site, opened by the person. It never takes the place of Spotify's page, which stays where it is. */
    private fun leave(link: Outside) {
        val client = session ?: return
        val app = app ?: return
        if (busy || websiteVisible) return
        if (!webView) return app.over.ask("This browser can’t open other sites here", "Copy the address to open ${link.host} in your own browser, or choose Android System WebView in Moksha Settings.",
            "Copy address", "Close") { app.copy(link.url, "Address copied") }
        busy = true
        scope.launch {
            val open = try { app.sound.bring() && client.openLink("main", link.url, WebsiteSheet(link.host)) }
                catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
                finally { busy = false }
            if (!open && session === client) app.over.say("${link.host} didn’t open", "Copy address") { app.copy(link.url, "Address copied") }
        }
    }

    /** Shows Spotify's own page, at [page] when one is named. [detail] says there what to look at. */
    private fun visit(page: PlayerPage? = null, title: String = "Spotify", detail: String = "", login: Boolean = false) {
        val client = session ?: return
        val app = app ?: return
        if (busy) return
        busy = true
        signing = login
        val owner = app.site.holder
        // Pressed for a search, this lasts as long as that search does.
        val search = (page as? PlayerPage.Search)?.let { app.search.Visit(it) }
        scope.launch {
            try {
                if (!app.sound.bring()) return@launch
                if (!app.sound.quiet()) return@launch tell(app, "The sound isn’t off yet, so Spotify stayed closed. Try again.")
                var goal = page?.path
                if (app.sound.sealed) app.stage.alone { check(app.stage.unseal(page?.path ?: "/")) }
                if (search != null) {
                    goal = app.search.open(search, app.stage)
                    if (!search.live) return@launch tell(app, "The search changed, so Spotify stayed closed")
                    checkNotNull(goal)
                } else if (page != null) app.stage.alone {
                    // A new document asks Android again, once the person has it in front.
                    if (!app.stage.settled) return@alone check(app.stage.load(page.path) || app.stage.replaced)
                    // An open full player would cover the page being asked for.
                    try { withTimeoutOrNull(1000) { client.control("main", "playback", JSONObject().put("action", "Close"), ControlJson, ControlJson) } }
                    catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
                    check(app.stage.slide(page.path) || app.stage.load(page.path) || app.stage.replaced)
                } else app.stage.alone { }
                if (session !== client || login && !signing) return@launch
                // Moving the page takes a while, and the account can end meanwhile.
                if (page != null && app.site.holder != owner) return@launch tell(app, "The account changed, so Spotify stayed closed")
                // The page itself says where it stands and whose it is. When it can't, nothing here names an item.
                // It is asked right before it shows, because Spotify can move it while the page beside it closes.
                val sheet: suspend () -> WebsiteSheet = {
                    val known = goal == null || title == "Spotify" && detail.isEmpty() || app.stage.confirms(goal, owner)
                    // The page is silent wherever Spotify put it, and only the right place gets its own name.
                    WebsiteSheet(if (known) title else "Spotify", if (known) detail.ifEmpty { if (search != null && goal == BLANK) "Type your search here" else if (app.sound.able) "What plays on this page is silent" else "" }
                        else if (owner == null) "" else "Check your account and the page first")
                }
                // The page can move again while this waits its turn, so both are looked at right before it shows.
                val seat = app.stage.seat
                var moved = false
                val same = { (!login || signing) && search?.live != false && (page == null || app.site.holder == owner && app.stage.seat == seat).also { moved = !it } }
                if (!front(client, app, sheet, same) && (!login || signing)) tell(app, if (moved) "Something changed, so Spotify stayed closed. Try again." else "Spotify didn’t open. Try again.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tell(app, "Spotify isn’t ready yet. Try again.")
            } finally {
                busy = false
            }
        }
    }

    /**
     * Brings Spotify's page to the front. Android can ask about protected audio whenever that page loads
     * something, so the page beside it stays closed until the person is back, and the answer counts for
     * the player alone. Only the person closes the page.
     */
    private suspend fun front(client: Session, app: App, sheet: suspend () -> WebsiteSheet, same: () -> Boolean = { true }): Boolean {
        if (websiteVisible) return true
        if (!webView) return sheet().let { same() && client.showWebsite("main", it) }
        val shown = CompletableDeferred<Boolean>()
        scope.launch {
            try {
                app.catalog.rest {
                    val open = sheet().let { same() && client.showWebsite("main", it) }
                    shown.complete(open)
                    if (open) awayFrom()
                }
            } catch (stop: CancellationException) { throw stop } catch (_: Exception) { } finally { shown.complete(false) }
        }
        return shown.await()
    }

    private suspend fun awayFrom() {
        if (withTimeoutOrNull(3000) { snapshotFlow { websiteVisible }.first { it } } != null) snapshotFlow { websiteVisible }.first { !it }
    }

    /** Spotify's page stays until the person closes it. Nothing here guesses what they answered. */
    private fun askProtected(done: () -> Unit) {
        val client = session ?: return
        val app = app ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (!app.sound.bring()) return@launch
                if (!app.sound.quiet()) return@launch app.over.say("The sound isn’t off yet, so Spotify stayed closed. Try again.")
                if (app.sound.sealed) app.stage.alone { check(app.stage.unseal("/")) }
                if (!front(client, app, { WebsiteSheet("Allow protected audio", "Answer Android here, then close this page") })) return@launch app.over.say("Spotify didn’t open. Try again.")
                awayFrom()
                if (session === client) done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                app.over.say("Spotify isn’t ready yet. Try again.")
            } finally {
                busy = false
            }
        }
    }

    /** The browser forgets a lost question only when the whole process ends. */
    private fun startOver() {
        if (busy) return
        busy = true
        scope.launch {
            try { withTimeoutOrNull(2_000) { session?.flushProfile() } }
            catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
            startActivity(Intent.makeRestartActivityTask(componentName))
            Runtime.getRuntime().exit(0)
        }
    }

    private var timerJob: Job? = null
    private var minutesLeft by mutableIntStateOf(0)
    private var chosenMinutes by mutableIntStateOf(0)

    private fun setTimer(minutes: Int) {
        timerJob?.cancel()
        minutesLeft = minutes
        chosenMinutes = minutes
        val client = session ?: return
        if (minutes == END) { timerJob = scope.launch { untilEnd(client); minutesLeft = 0; app?.sound?.stop() }; return }
        if (minutes <= 0) return
        timerJob = scope.launch {
            val end = SystemClock.elapsedRealtime() + minutes * 60_000L
            while (session === client) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    minutesLeft = 0
                    app?.sound?.stop()
                    return@launch
                }
                minutesLeft = ((left + 59_999L) / 60_000L).toInt()
                delay(minOf(60_000L, left))
            }
        }
    }

    /** Returns as the current song or episode ends. Skipping to another one waits for that one instead. */
    private suspend fun untilEnd(client: Session) {
        var last: TransportState? = null
        while (session === client) {
            val now = app?.player?.now
            if (now != null) {
                val before = last
                if (before != null && before.generation != now.generation && before.length - before.at <= 4) return
                if (now.playing && now.length - now.at <= 1) return
                last = now
            }
            delay(250)
        }
        awaitCancellation()
    }

    /** Closes the page whose sound could not be turned off. */
    private var closing: Job? = null
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) app?.sound?.stop()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        hands.touch()
        app?.run {
            returned()
            if (player.interrupted && !sound.allowed && !sound.stopping && !websiteVisible)
                over.say(if (sound.unresolved) "Muted when you left. Spotify still shows it playing." else "Paused when you left")
            player.interrupted = false
        }
    }

    override fun onPause() {
        resumed = false
        app?.leave()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        app?.keep()?.let { it.putInt("profile", active); outState.putBundle("place", it) }
    }

    override fun onStop() {
        app?.search?.stop()
        setTimer(0)
        super.onStop()
    }

    private fun updateBars() {
        val style = if (theme == Theme.Dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(style, style)
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
