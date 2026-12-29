package applet

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.Density
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.*
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private const val NOBODY = -1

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
    private var busy by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    /** The page was closed because its sound could not be turned off. */
    private var loud = false
    private var welcome by mutableStateOf(false)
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
        val root = FrameLayout(this)
        setContentView(root)
        // The first read of a settings file waits for the disk.
        scope.launch {
            withContext(Dispatchers.IO) { prefs.all; webView }
            begin(root, savedInstanceState)
        }
    }

    private suspend fun begin(root: FrameLayout, saved: Bundle?) {
        profiles = Profiles.read(prefs.all)
        val pending = if (prefs.contains("welcome")) prefs.getBoolean("welcome", false) else null
        welcome = FirstVisit.pending(pending, !profiles.fresh)
        if (welcome && pending == null) prefs.edit().putBoolean("welcome", true).apply()
        theme = Theme.entries.firstOrNull { it.name == prefs.getString("appearance", null) } ?: Theme.Moksha
        scale = prefs.getFloat("textScale", 1f)
        shape = prefs.getString("layout", null)?.takeIf { it in layouts } ?: "List"
        Motion.calm = prefs.getBoolean("still", false)
        counted = prefs.getBoolean("plays", true)
        updateBars()
        val surface = foreground()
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
        try {
            open(root, surface, saved?.getBundle("place")?.takeIf { it.getInt("profile") == active })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (!isDestroyed) giveUp(root, surface)
        }
    }

    private suspend fun open(root: FrameLayout, surface: ComposeView, place: Bundle? = null) {
        val profile = withContext(Dispatchers.IO) { handleOf(active) }
        val receipts = withContext(Dispatchers.IO) { getSharedPreferences("item-receipts", MODE_PRIVATE).also { it.all } }
        val client = Session.open(this, Bindings.CONFIG, Bindings.MODULE, profile = profile)
        session = client
        root.removeAllViews()
        val catalogHost = FrameLayout(this).also(root::addView)
        val playerHost = FrameLayout(this).also(root::addView)
        client.mount("main", playerHost, surface, theme.page.toArgb(),
            SiteOptions(protectedMedia = webView)) { }
        val own = active
        val sound = Sound(client, scope, webView, prefs.getBoolean("mute-$own", false)) { prefs.edit().putBoolean("mute-$own", it).apply() }
        // Nothing is shown before the page is known to be silent.
        if (!sound.begin()) { loud = true; error("The page could not be silenced") }
        sound.withdraw = { soundDialog?.dismiss(); soundDialog = null }
        sound.lost = {
            if (session === client && closing?.isActive != true) closing = scope.launch {
                if (websiteVisible) {
                    // The person may be answering a question there, so the page stays and the phone goes quiet.
                    cut()
                    snapshotFlow { websiteVisible }.first { !it }
                }
                if (session === client && !sound.silent) { loud = true; giveUp(root, surface) } else uncut()
            }
        }
        window.setBackgroundDrawable(null)
        val over = Overlay()
        val player = Player(client, sound)
        val catalog = Catalog(client, catalogHost, scope)
        catalog.loose = { if (session === client) { loud = true; giveUp(root, surface) } }
        val stage = Stage(client, scope, player, sound, webView)
        val site = Site(client, scope, catalog, stage)
        stage.site = site
        // Opening the full player also moves the page, which would lose a question still to come.
        player.unseen = { step -> stage.spare { if (stage.settled && !stage.visible) step() } }
        player.ours = { site.agreed }
        player.proven = { site.agreed && client.accountScope("main").let { it != null && it == site.owner } }
        val actions = Actions(client, receipts, site, over, scope)
        app = App(host, site, stage, catalog, Search(client, catalog, scope), actions, over, player, sound, scope).apply {
            place?.let(::restore)
            // Left while it was still opening. Coming back lifts this.
            if (!resumed) leave()
        }
        busy = false
        client.onSignal { signal -> if (session === client) heard(client, signal) }.use {
            client.failure.collect { if (it != null && session === client) error("Session closed") }
        }
    }

    private fun heard(client: Session, signal: SessionSignal) {
        val app = app ?: return
        if (signal !is SessionSignal.Website) return
        if (signal.context == "browse") {
            if (!signal.visible) return
            app.search.requireSignIn()
            app.catalog.requireSignIn()
            app.over.say("Spotify needs you to check something first", "Open") { visit() }
            return
        }
        if (signal.context != "main") return
        websiteVisible = signal.visible
        app.stage.visible = signal.visible
        if (signal.visible) app.strayed()
        seen = true
        if (signal.visible) {
            app.search.siteOpened()
            offerSound(client, app)
            return
        }
        // What played there was heard on the person's word for that page alone.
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
        visit(null, "Log in")
        signing = true
    }

    /** Waits for the check that follows this visit. What was known before it says nothing about it. */
    private suspend fun checkLogin(client: Session, app: App) {
        val was = before
        val done = withTimeoutOrNull(45_000) {
            snapshotFlow { websiteVisible || (!app.site.checking && app.site.account != Account.Checking) }.first { it }
        }
        if (session !== client || websiteVisible) return
        when {
            done == null -> app.over.say("Spotify hasn’t said who’s logged in", "Open Spotify") { visit() }
            app.member && was != null && app.site.holder == was -> app.over.say("You’re still logged in to the same account")
            app.member -> Unit
            else -> app.over.say(if (was == null) "You’re not logged in yet" else "Nobody is logged in now", "Log in") { logIn() }
        }
    }

    /** The session is gone. A fresh view explains it, since the old one belonged to the browser. */
    private fun giveUp(root: FrameLayout, surface: ComposeView) {
        window.setBackgroundDrawable(ColorDrawable(theme.page.toArgb()))
        surface.disposeComposition()
        websiteVisible = false
        setTimer(0)
        app?.sound?.close()
        app = null
        session?.close()
        uncut()
        session = null
        busy = false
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
                CompositionLocalProvider(LocalArtwork provides remember { Artwork() }, LocalTheme provides theme,
                    LocalDensity provides Density(density.density, density.fontScale * scale)) { WatchMotion(); Root() }
            }
        }
    }

    @Composable private fun Root() {
        val ready = app
        val step = FirstVisit.step(welcome, ready != null, busy)
        when {
            step != FirstVisit.Continue && !choosing -> Welcome(step == FirstVisit.Choose && resumed && !busy, { enter(true) }, { enter(false) }) {
                MokshaSettings.show(this)
            }
            ready != null -> Shell(ready)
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

    private fun enter(login: Boolean) {
        if (!welcome || !resumed || (login && (app == null || busy))) return
        welcome = false
        prefs.edit().putBoolean("welcome", false).apply()
        if (login) logIn()
    }

    /** Only the very first profile is made here. A missing or unreadable one is never replaced. */
    private fun handleOf(index: Int): String {
        val key = Profiles.key(index)
        val notes = prefs.all
        notes[key]?.let { check(Profiles.valid(it)); return it as String }
        check(index == 0 && Profiles.read(notes).fresh)
        val handle = Profiles.create()
        if (!prefs.edit().putString(key, handle).commit()) {
            // commit updates the in-memory map even when the disk write fails.
            prefs.edit().remove(key).commit()
            error("Profile storage unavailable")
        }
        return handle
    }

    /** Opens another profile, or a new one when [index] is null. */
    private fun switchTo(index: Int?) {
        if (busy || index == active || (index != null && index !in profiles.ready)) return
        busy = true
        unsaved = false
        scope.launch {
            val previous = session
            if (previous != null && webView) {
                try { withTimeoutOrNull(2_000) { previous.flushProfile() } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* A disconnected profile must not prevent switching to a different one. */ }
            }
            val target = index ?: profiles.next
            val saved = withContext(Dispatchers.IO) {
                val before = prefs.all
                // The new sign-in and the choice of it are noted together, so neither exists without the other.
                val edit = prefs.edit().putInt("active", target).putInt("count", maxOf(profiles.next, target + 1))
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

    /** Another site, opened by the person. It never takes the place of Spotify's page, which stays where it is. */
    private fun leave(link: Outside) {
        val client = session ?: return
        val app = app ?: return
        if (busy || websiteVisible) return
        if (!webView) return app.over.ask("This browser can’t open other sites here", "Copy the address to open ${link.host} in your own browser, or choose Android System WebView in Moksha Settings.",
            "Copy address", "Close") { app.copy(link.url, "Address copied") }
        busy = true
        scope.launch {
            val open = try { client.openLink("main", link.url, WebsiteSheet(link.host)) }
                catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
                finally { busy = false }
            if (!open && session === client) app.over.say("${link.host} didn’t open", "Copy address") { app.copy(link.url, "Address copied") }
        }
    }

    /** Shows Spotify's own page, at [page] when one is named. [detail] says there what to look at. */
    private fun visit(page: PlayerPage? = null, title: String = "Spotify", detail: String = "") {
        val client = session ?: return
        val app = app ?: return
        if (busy) return
        busy = true
        signing = false
        val owner = app.site.holder
        scope.launch {
            try {
                if (!app.sound.quiet()) return@launch app.over.say("The sound isn’t off yet, so Spotify stayed closed. Try again.")
                if (page is PlayerPage.Search && app.stage.settled) check(app.search.open(page, app.stage))
                else if (page != null) app.stage.alone {
                    // A new document asks Android again, once the person has it in front.
                    if (!app.stage.settled) return@alone check(app.stage.load(page.path))
                    // An open full player would cover the page being asked for.
                    try { withTimeoutOrNull(1000) { client.control("main", "playback", JSONObject().put("action", "Close"), ControlJson, ControlJson) } }
                    catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
                    check(app.stage.slide(page.path) || app.stage.load(page.path))
                } else app.stage.alone { }
                if (session !== client) return@launch
                // Moving the page takes a while, and the account can end meanwhile.
                if (page != null && app.site.holder != owner) return@launch app.over.say("The account changed, so Spotify stayed closed")
                // The page itself says where it stands and whose it is. When it can't, nothing here names an item.
                val known = page == null || title == "Spotify" && detail.isEmpty() || app.stage.confirms(page.path, owner)
                val heading = if (known) title else "Spotify"
                val note = if (known) detail else if (owner == null) "" else "Check your account and the page first"
                // The page can move again while this waits its turn, so both are looked at right before it shows.
                val seat = app.stage.seat
                var moved = false
                val same = { (page == null || app.site.holder == owner && app.stage.seat == seat).also { moved = !it } }
                if (!front(client, app, heading, note, same)) app.over.say(if (moved) "Something changed, so Spotify stayed closed. Try again." else "Spotify didn’t open. Try again.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                app.over.say("Spotify isn’t ready yet. Try again.")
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
    private suspend fun front(client: Session, app: App, title: String, detail: String = "", same: () -> Boolean = { true }): Boolean {
        if (websiteVisible) return true
        if (!webView) return same() && client.showWebsite("main", WebsiteSheet(title, detail))
        val shown = CompletableDeferred<Boolean>()
        scope.launch {
            try {
                app.catalog.rest {
                    val open = same() && client.showWebsite("main", WebsiteSheet(title, detail))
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
                if (!app.sound.quiet()) return@launch app.over.say("The sound isn’t off yet, so Spotify stayed closed. Try again.")
                if (!front(client, app, "Allow protected audio", "Answer Android here, then close this page")) return@launch app.over.say("Spotify didn’t open. Try again.")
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

    private var soundDialog: AlertDialog? = null

    /** Closes the page whose sound could not be turned off. */
    private var closing: Job? = null
    /** The phone's own media sound was turned off here, and is turned on again once the page is gone. */
    private var hushed = false

    private fun cut() {
        val audio = getSystemService(AudioManager::class.java)
        if (hushed || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return
        try { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0); hushed = true }
        catch (_: SecurityException) { /* Do Not Disturb can keep the volume as it is. */ }
    }

    private fun uncut() {
        if (!hushed) return
        hushed = false
        try { getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
        catch (_: SecurityException) { }
    }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) app?.sound?.stop()
        }
    }

    /**
     * Spotify's own page is silent as well. When something plays there, the person says whether to hear it.
     * The offer and the answer are for that one document, account and song, and go when any of them does.
     */
    private fun offerSound(client: Session, app: App) {
        val sound = app.sound
        if (!sound.able) return
        scope.launch {
            var offered: Stamp? = null
            var kept: Stamp? = null
            while (websiteVisible && session === client) {
                delay(1500)
                if (!resumed) continue
                val now = client.stamp()
                if (sound.allowed) {
                    // The person hears this page as this account. Another one needs their word again.
                    if (now == null || now.page != offered?.page || now.who != offered.who) sound.stop()
                    continue
                }
                if (soundDialog != null) {
                    if (now != offered) { soundDialog?.dismiss(); soundDialog = null }
                    continue
                }
                if (now == null || !now.sounding || now == kept || sound.pending || sound.stopping || sound.unsettled || !resumed || !websiteVisible) continue
                offered = now
                val turn = sound.turn
                soundDialog = AlertDialog.Builder(this@MainActivity)
                    .setTitle("Turn the sound on?")
                    .setMessage("Spotify is playing without sound.")
                    .setOnCancelListener { kept = now; soundDialog = null }
                    .setNegativeButton("Keep off") { _, _ -> kept = now; soundDialog = null }
                    .setPositiveButton("Turn on") { _, _ ->
                        soundDialog = null
                        if (sound.turn == turn) sound.allow({ websiteVisible && resumed && session === client }) { client.stamp() == now }
                    }.show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        app?.run {
            returned()
            if (player.interrupted && !sound.allowed && !sound.stopping && !websiteVisible) over.say("Paused when you left")
            player.interrupted = false
        }
        app?.search?.resume()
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
        uncut()
        super.onDestroy()
    }
}
