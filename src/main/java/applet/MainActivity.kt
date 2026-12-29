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
import java.util.UUID

private const val NOBODY = -1

/** Owns the browser session, its sound and the profile it belongs to. Screens reach it as [Host]. */
class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("profiles", MODE_PRIVATE) }
    private val webView by lazy { MokshaSettings.engine(this) == BrowserEngine.WEBVIEW }
    private var theme by mutableStateOf(Theme.Moksha)
    private var scale by mutableFloatStateOf(1f)
    private var shape by mutableStateOf("List")

    private var session: Session? = null
    private var app by mutableStateOf<App?>(null)
    private var active by mutableIntStateOf(0)
    private var profiles by mutableStateOf(Profiles(emptyList(), 0, 1, false))
    /** Which sign-in to open is not known, so the person says. Nothing opens until then. */
    private var choosing by mutableStateOf(false)
    private var unsaved by mutableStateOf(false)
    private var busy by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    private var welcome by mutableStateOf(false)
    private var resumed by mutableStateOf(false)
    private var seen by mutableStateOf(false)
    private var websiteVisible by mutableStateOf(false)

    private val host = object : Host {
        override val activity get() = this@MainActivity
        override val visited get() = seen
        override val quiet get() = needsSoundCheck
        override val settling get() = this@MainActivity.settling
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
        override fun website(page: PlayerPage?, title: String) = visit(page, title)
        override fun login() = logIn()
        override fun timer(minutes: Int) = setTimer(minutes)
        override fun permit(done: (Permit) -> Unit) = askProtected(done)
        override fun restart() = startOver()
        override fun mute() { prefs.edit().putBoolean("mute-$active", true).apply(); pauseOutput() }
        override fun unmute() { session?.let(::restoreSound) }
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
        if (webView && prefs.getBoolean("quiet-$active", false)) {
            needsSoundCheck = true
            muted = client.setAudioMuted("main", true)
        }
        window.setBackgroundDrawable(null)
        val over = Overlay()
        val player = Player(client)
        val catalog = Catalog(client, catalogHost, scope)
        val stage = Stage(client, scope, player, webView)
        val site = Site(client, scope, catalog, stage)
        stage.site = site
        // Opening the full player also moves the page, which would lose a question still to come.
        player.unseen = { step -> stage.spare { if (stage.settled && !stage.visible) step() } }
        player.ours = { stage.owner != null && stage.owner == site.holder }
        val actions = Actions(client, receipts, site, over, scope)
        app = App(host, site, stage, catalog, Search(client, catalog, scope), actions, over, player, scope).apply {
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
        seen = true
        if (signal.visible) {
            app.search.siteOpened()
            settleSound()
            return
        }
        soundDialog?.dismiss()
        app.search.siteClosed()
        app.stage.returned(signing)
        app.site.moved()
        if (signing) { signing = false; scope.launch { checkLogin(client, app) } }
        if (webView) scope.launch {
            val saved = try { client.flushProfile() } catch (stop: CancellationException) { throw stop } catch (_: Exception) { false }
            if (!saved && session === client) app.over.say("Spotify may ask you to log in again after a restart")
        }
    }

    private var signing = false

    private fun logIn() {
        if (busy) return
        visit(null, "Log in")
        signing = true
    }

    /** Spotify can take a moment to name the account after its page closes. */
    private suspend fun checkLogin(client: Session, app: App) {
        val member = withTimeoutOrNull(30_000) { snapshotFlow { app.member }.first { it } }
        if (member == null && session === client && !websiteVisible)
            app.over.say("You’re not logged in yet. Nothing was changed.", "Try again") { logIn() }
    }

    /** The session is gone. A fresh view explains it, since the old one belonged to the browser. */
    private fun giveUp(root: FrameLayout, surface: ComposeView) {
        window.setBackgroundDrawable(ColorDrawable(theme.page.toArgb()))
        surface.disposeComposition()
        websiteVisible = false
        setTimer(0)
        app = null
        session?.close()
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
                if (failed) Empty("Spotify didn’t open", "Try again. If it keeps happening, choose another browser in Moksha Settings.", art = "sleep",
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

    /** Shows Spotify's own page, at [page] when one is named. */
    private fun visit(page: PlayerPage? = null, title: String = "Spotify") {
        val client = session ?: return
        val app = app ?: return
        if (busy) return
        busy = true
        signing = false
        scope.launch {
            try {
                // Moving the page now would lose Android's question, so it is asked first.
                if (page != null && !app.stage.settled && app.member) {
                    if (!front(client, app, title)) return@launch app.over.say("Spotify didn’t open. Try again.")
                    val asked = questions(app.stage)
                    if (!websiteVisible && asked == 0) return@launch
                    app.stage.settle(asked)
                }
                if (page is PlayerPage.Search) app.search.open(page)
                else if (page != null) app.stage.alone {
                    // An open full player would cover the page being asked for.
                    try { withTimeoutOrNull(1000) { client.control("main", "playback", JSONObject().put("action", "Close"), ControlJson, ControlJson) } }
                    catch (stop: CancellationException) { throw stop } catch (_: Exception) { }
                    check(app.stage.slide(page.path) || app.stage.load(page.path))
                } else app.stage.alone { }
                if (!front(client, app, title)) app.over.say("Spotify didn’t open. Try again.")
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
     * Brings Spotify's page to the front. While Android can still ask about protected audio, the page
     * beside it stays closed until the person is back, so the answer counts for the player alone.
     */
    private suspend fun front(client: Session, app: App, title: String): Boolean {
        if (websiteVisible) return true
        if (app.stage.settled || !webView) return client.showWebsite("main", WebsiteSheet(title))
        val shown = CompletableDeferred<Boolean>()
        scope.launch {
            try {
                app.catalog.rest {
                    val open = client.showWebsite("main", WebsiteSheet(title))
                    shown.complete(open)
                    if (open) {
                        awayFrom()
                    }
                }
            } catch (stop: CancellationException) { throw stop } catch (_: Exception) { } finally { shown.complete(false) }
        }
        return shown.await()
    }

    private suspend fun awayFrom() {
        if (withTimeoutOrNull(3000) { snapshotFlow { websiteVisible }.first { it } } != null) snapshotFlow { websiteVisible }.first { !it }
    }

    private var focused by mutableStateOf(true)

    /** Android's question lies over the page and takes the window's focus while it waits. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        val app = app ?: return
        // The page can load anew while it is in front, and then it asks again.
        if (!hasFocus && websiteVisible && webView && !app.catalog.resting) scope.launch { app.catalog.rest { awayFrom() } }
    }

    /** Waits while Android asks about protected audio on Spotify's page, and says how often it did. */
    private suspend fun questions(stage: Stage): Int {
        var asked = 0
        withTimeoutOrNull(3000) { snapshotFlow { websiteVisible }.first { it } } ?: return 0
        while (websiteVisible) {
            val came = withTimeoutOrNull(if (asked == 0) stage.patience else 5500L) {
                snapshotFlow { (resumed && !focused) || !websiteVisible }.first { it }
            }
            if (came == null || !websiteVisible) break
            // The person has as long as they like.
            snapshotFlow { (resumed && focused) || !websiteVisible }.first { it }
            asked++
        }
        return asked
    }

    /** Spotify's page stays only until Android has asked. Closing it before that counts as no. */
    private fun askProtected(done: (Permit) -> Unit) {
        val client = session ?: return
        val app = app ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (!front(client, app, "Allow protected audio")) return@launch app.over.say("Spotify didn’t open. Try again.")
                val asked = questions(app.stage)
                val open = websiteVisible
                if (open) client.showWebsite("main", false)
                if (open || asked > 0) app.stage.settle(asked)
                done(if (asked > 0) Permit.Asked else if (open) Permit.Missing else Permit.Closed)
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

    private fun setTimer(minutes: Int) {
        timerJob?.cancel()
        minutesLeft = minutes
        val client = session ?: return
        if (minutes == END) { timerJob = scope.launch { untilEnd(client); minutesLeft = 0; pauseOutput() }; return }
        if (minutes <= 0) return
        timerJob = scope.launch {
            val end = SystemClock.elapsedRealtime() + minutes * 60_000L
            while (session === client) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    minutesLeft = 0
                    pauseOutput()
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

    private var quietJob: Job? = null
    private var needsSoundCheck by mutableStateOf(false)
    private var muted by mutableStateOf(false)
    private var soundEpoch = 0
    private var settleJob: Job? = null
    private var settling by mutableStateOf(false)
    private var soundDialog: AlertDialog? = null

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pauseOutput()
        }
    }

    /**
     * Leaving the applet turns its sound off. Coming back restores it at once when nothing was left
     * playing, and asks only when a song would start sounding. Sound the person turned off stays off.
     */
    private fun settleSound() {
        val client = session ?: return
        if (!resumed || !needsSoundCheck || prefs.getBoolean("mute-$active", false)) return
        settleJob?.cancel()
        settling = true
        settleJob = scope.launch {
            try {
                quietJob?.join()
                val idle = withTimeoutOrNull(6_000) { silent(client) } == true
                if (session !== client) return@launch
                if (!idle) return@launch explainMute()
                restoreSound(client)?.join()
                val app = app ?: return@launch
                if (app.player.interrupted && !needsSoundCheck && !websiteVisible) app.over.say("Paused when you left")
                app.player.interrupted = false
            } finally { if (settleJob === coroutineContext[Job]) settling = false }
        }
    }

    /**
     * The page wakes slowly. It gets a moment to show the pause it was given on leaving, and is
     * asked again only if it still plays while the applet covers it. Once the person is looking at Spotify's page, what plays there is up to them.
     */
    private suspend fun silent(client: Session): Boolean {
        val attempt = UUID.randomUUID().toString()
        val woke = SystemClock.elapsedRealtime()
        while (true) {
            val idle = try { withTimeoutOrNull(2_500) { client.idle() } == true }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            if (idle || !resumed || websiteVisible || session !== client) return idle
            if (SystemClock.elapsedRealtime() - woke > 1_500) try { client.pauseLocalMedia(attempt) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { }
            delay(400)
        }
    }

    private fun explainMute() {
        val client = session ?: return
        if (!resumed || !websiteVisible || !needsSoundCheck || soundDialog?.isShowing == true) return
        val epoch = soundEpoch
        soundDialog = AlertDialog.Builder(this)
            .setTitle(if (muted) "Turn the sound back on?" else "Check the sound")
            .setMessage("Spotify still seems to be playing. Its sound went off when you left.")
            .setNegativeButton(if (muted) "Keep off" else "Cancel", null)
            .setPositiveButton("Turn on") { _, _ ->
                if (websiteVisible && epoch == soundEpoch) restoreSound(client)
            }.show()
    }

    private fun restoreSound(client: Session): Job? {
        if (!resumed || session !== client || !needsSoundCheck) return null
        quietJob?.cancel()
        val epoch = ++soundEpoch
        return scope.launch {
            val restored = try { client.setAudioMuted("main", false) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            if (session !== client || epoch != soundEpoch) return@launch
            if (restored) {
                muted = false
                needsSoundCheck = false
                prefs.edit().remove("quiet-$active").remove("mute-$active").apply()
            } else app?.over?.say("Couldn’t confirm the sound. Check it on Spotify.", "Open") { visit() }
        }
    }

    /**
     * Ends whatever was asked to play, silences the page and pauses it. A press that may still reach
     * Spotify needs the page held for a while instead of paused once.
     */
    private fun pauseOutput() {
        val late = app?.halt() == true
        val client = session ?: return
        // The clock is no longer read once the applet has left the front, so it alone cannot say that nothing plays.
        if (!seen && !late && app?.player?.now == null && app?.stage?.heard != true) return
        quietJob?.cancel()
        val epoch = ++soundEpoch
        if (webView) {
            prefs.edit().putBoolean("quiet-$active", true).apply()
            needsSoundCheck = true
        }
        quietJob = scope.launch {
            val silenced = try { webView && client.setAudioMuted("main", true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            if (session !== client || epoch != soundEpoch) return@launch
            muted = muted || silenced
            if (resumed && websiteVisible) explainMute()
            var last = LocalPause.Failed
            var attempt = UUID.randomUUID().toString()
            withTimeoutOrNull(if (late) 8_000 else 3_000) {
                while (session === client) {
                    try {
                        last = client.pauseLocalMedia(attempt)
                        if (!late && last != LocalPause.Failed) return@withTimeoutOrNull
                        // Whatever plays after a confirmed pause is a new start and needs its own press.
                        if (last == LocalPause.Paused) attempt = UUID.randomUUID().toString()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A document may still be loading.
                    }
                    delay(180)
                }
            }
            if (session === client && soundEpoch == epoch && last != LocalPause.Paused && !muted)
                app?.over?.say("Couldn’t confirm the pause. Check it on Spotify.", "Open") { visit() }
            // With the applet in front nothing else brings the sound back.
            if (session === client && soundEpoch == epoch) settleSound()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        app?.returned()
        settleSound()
        app?.search?.resume()
    }

    override fun onPause() {
        resumed = false
        soundDialog?.dismiss()
        soundDialog = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        app?.keep()?.let { it.putInt("profile", active); outState.putBundle("place", it) }
    }

    override fun onStop() {
        app?.search?.stop()
        setTimer(0)
        app?.leave()
        pauseOutput()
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
