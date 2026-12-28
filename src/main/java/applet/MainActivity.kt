package applet

import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.runtime.BrowserEngine
import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import computer.nirvana.moksha.runtime.SiteOptions
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import java.security.SecureRandom

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("profiles", MODE_PRIVATE) }
    private var theme by mutableStateOf(Theme.Moksha)
    private var textScale by mutableFloatStateOf(1f)
    private val engine by lazy { MokshaSettings.engine(this) }
    private val canvas get() = theme.page
    private val mint get() = theme.accent
    private val secondary get() = theme.muted
    private var session: Session? = null
    private var active by mutableIntStateOf(0)
    private var count by mutableIntStateOf(1)
    private var busy by mutableStateOf(true)
    private var error by mutableStateOf<String?>(null)
    private var albumFailed by mutableStateOf(false)
    private var albumJob: Job? = null
    private var album by mutableStateOf<Album?>(null)
    private var albumKey: String? = null
    private var albumView = AlbumViewState()
    private var browse: Browse? = null
    private var searching by mutableStateOf(false)
    private fun leaveSearch() {
        if (browse?.back() != true) searching = false
    }
    private val filters = CollectionFilters()
    private var collectionOpen by mutableStateOf(false)
    private var profilesOpen by mutableStateOf(false)
    private val dismissProfiles = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (collectionOpen) collectionOpen = false else if (searching) leaveSearch() else profilesOpen = false
        }
    }
    private var resumed by mutableStateOf(false)
    private var visited by mutableStateOf(false)
    private var websiteVisible by mutableStateOf(false)
    private var ready by mutableStateOf(false)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val noisy = android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, noisy)
        onBackPressedDispatcher.addCallback(this, dismissProfiles)
        theme = Theme.entries.firstOrNull { it.name == prefs.getString("appearance", null) } ?: Theme.Moksha
        textScale = prefs.getFloat("textScale", 1f)
        updateBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root = FrameLayout(this)
        setContentView(root)
        fun foreground() = ComposeView(this).apply {
            setBackgroundColor(canvas.toArgb())
            setContent {
                androidx.compose.ui.platform.InterceptPlatformTextInput(
                    interceptor = { request, next ->
                        next.startInputMethod { editor ->
                            val connection = request.createInputConnection(editor)
                            editor.imeOptions = editor.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                            connection
                        }
                    }
                ) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalArtwork provides remember { Artwork() }, LocalTheme provides theme,
                        LocalDensity provides Density(density.density, density.fontScale * textScale)) { App() }
                }
            }
        }
        val surface = foreground()
        surface.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        root.addView(surface)
        active = prefs.getInt("active", 0)
        count = prefs.getInt("count", 1)
        scope.launch {
            try {
                val profile = withContext(Dispatchers.IO) { profileFor(active) }
                val client = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = profile)
                session = client
                root.removeAllViews()
                val catalogueHost = FrameLayout(this@MainActivity)
                root.addView(catalogueHost)
                val playerHost = FrameLayout(this@MainActivity)
                root.addView(playerHost)
                browse = Browse(client, catalogueHost, scope)
                client.mount("main", playerHost, surface, canvas.toArgb(), SiteOptions(protectedMedia = engine == BrowserEngine.WEBVIEW)) { }
                if (engine == BrowserEngine.WEBVIEW && prefs.getBoolean("quiet-$active", false)) {
                    needsSoundCheck = true
                    muted = client.setAudioMuted("main", true)
                }
                window.setBackgroundDrawable(null)
                ready = true
                busy = false
                watchAlbum(client)
                client.onSignal { signal ->
                    if (signal is SessionSignal.Website && signal.context == "browse" &&
                        signal.visible && session === client) {
                        collectionOpen = false
                        error = "Search needs attention. Open the player to check your sign-in."
                        browse?.requireSignIn()
                    }
                    if (signal is SessionSignal.Website && signal.context == "main" && session === client) {
                        websiteVisible = signal.visible
                        if (!websiteVisible) soundDialog?.dismiss()
                        if (signal.visible && resumed && needsSoundCheck) explainMute()
                        visited = true
                    }
                    if (signal is SessionSignal.Website && signal.context == "main" && !signal.visible && session === client) {
                        if (searching) browse?.playerClosed()
                        scope.launch {
                            try {
                                if (engine == BrowserEngine.WEBVIEW && !client.flushProfile() && session === client) {
                                    error = "Spotify may need you to sign in again after restart."
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                if (session === client) error = "Couldn't save the browser session."
                            }
                        }
                    }
                }.use {
                    client.failure.collect { if (it != null && session === client) error("Session closed") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (isDestroyed) return@launch
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(canvas.toArgb()))
                surface.disposeComposition()
                searching = false
                collectionOpen = false
                profilesOpen = false
                websiteVisible = false
                albumJob?.cancel()
                browse = null
                session?.close()
                session = null
                album = null
                ready = false
                busy = false
                error = "Couldn’t open this profile. Reconnect or choose a browser in Moksha Settings and reopen the app."
                root.removeAllViews()
                root.addView(foreground())
            }
        }
    }

    private fun watchAlbum(client: Session) {
        albumJob?.cancel()
        albumFailed = false
        albumJob = scope.launch {
            try {
                client.observeAlbum { next ->
                    if (session === client) {
                        if (next != null) {
                            val key = next.id
                            if (albumKey != key) {
                                albumKey = key
                                albumView = AlbumViewState()
                            }
                        }
                        album = next
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (session === client) {
                    album = null
                    albumFailed = true
                }
            }
        }
    }

    private fun profileFor(index: Int): String {
        val key = "slot-$index"
        prefs.getString(key, null)?.let { return it }
        val handle = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        if (!prefs.edit().putString(key, handle).commit()) {
            // commit updates the in-memory map even when the disk write fails.
            prefs.edit().remove(key).commit()
            error("Profile storage unavailable")
        }
        return handle
    }

    private fun switchTo(index: Int) {
        if (busy || index == active) return
        busy = true
        scope.launch {
            val previous = session
            if (previous != null && engine == BrowserEngine.WEBVIEW) {
                try {
                    withTimeoutOrNull(2_000) { previous.flushProfile() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A disconnected profile must not prevent switching to a different one.
                }
            }
            val oldIndex = active
            val oldCount = count
            val saved = withContext(Dispatchers.IO) {
                val ok = prefs.edit().putInt("active", index)
                    .putInt("count", maxOf(oldCount, index + 1)).commit()
                if (!ok) prefs.edit().putInt("active", oldIndex).putInt("count", oldCount).commit()
                ok
            }
            if (!saved) {
                error = "Couldn't save the profile selection."
                busy = false
                return@launch
            }
            session = null
            album = null
            previous?.close()
            recreate()
        }
    }

    private fun visit(page: PlayerPage? = null) {
        val client = session ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val keepPlayer = page is PlayerPage.Search && page.keepPlayer
                if (page != null && !keepPlayer) check(client.loadPath("main", page.path))
                if (!client.showWebsite("main", WebsiteSheet("Profile " + (active + 1)))) {
                    error = "Spotify didn’t open. Try again when ready."
                    return@launch
                }
                if (searching) browse?.playerOpened(page)
                profilesOpen = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Spotify isn't ready. Try opening the player again."
            } finally {
                busy = false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (websiteVisible && needsSoundCheck) explainMute()
        if (searching) browse?.resume()
    }

    override fun onPause() {
        resumed = false
        soundDialog?.dismiss()
        soundDialog = null
        super.onPause()
    }

    private var quietJob: Job? = null
    private var needsSoundCheck by mutableStateOf(false)
    private var muted by mutableStateOf(false)
    private var soundEpoch = 0

    private var soundDialog: android.app.AlertDialog? = null

    private fun explainMute() {
        val client = session ?: return
        if (!resumed || !websiteVisible || !needsSoundCheck || soundDialog?.isShowing == true) return
        val epoch = soundEpoch
        soundDialog = android.app.AlertDialog.Builder(this)
            .setTitle(if (muted) "Spotify browser muted" else "Check browser sound")
            .setMessage("Restoring sound may make a playing item audible.")
            .setNegativeButton(if (muted) "Keep muted" else "Cancel", null)
            .setPositiveButton("Restore sound") { _, _ ->
                if (websiteVisible && epoch == soundEpoch) restoreSound(client)
            }.show()
    }

    private fun restoreSound(client: Session) {
        if (!resumed || session !== client || !needsSoundCheck) return
        quietJob?.cancel()
        val epoch = ++soundEpoch
        scope.launch {
            val restored = try { client.setAudioMuted("main", false) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            if (session !== client || epoch != soundEpoch) return@launch
            if (restored) {
                muted = false
                needsSoundCheck = false
                prefs.edit().remove("quiet-$active").apply()
            }
            if (!restored) error = "Couldn’t confirm browser sound. Check the Spotify player."
            else if (error == pauseWarning) error = null
        }
    }
    private val pauseWarning = "Couldn’t confirm local pause. Check playback in Spotify."
    private val unplugged = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            if (intent.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) pauseOutput()
        }
    }

    private fun pauseOutput() {
        val client = session ?: return
        if (!visited) return
        quietJob?.cancel()
        val epoch = ++soundEpoch
        if (engine == BrowserEngine.WEBVIEW) {
            prefs.edit().putBoolean("quiet-$active", true).apply()
            needsSoundCheck = true
        }
        quietJob = scope.launch {
            val silenced = try { engine == BrowserEngine.WEBVIEW && client.setAudioMuted("main", true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            if (session !== client || epoch != soundEpoch) return@launch
            muted = muted || silenced
            if (resumed && websiteVisible) explainMute()
            val result = withTimeoutOrNull(1800) {
                repeat(3) {
                    if (session !== client) return@withTimeoutOrNull LocalPause.Unobserved
                    try {
                        val outcome = client.pauseLocalMedia()
                        if (outcome != LocalPause.Failed) return@withTimeoutOrNull outcome
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A document may still be loading.
                    }
                    delay(180)
                }
                LocalPause.Failed
            }
            if (session === client && soundEpoch == epoch) {
                if (result != LocalPause.Paused && !muted && error == null) error = pauseWarning
                if (result == LocalPause.Paused && error == pauseWarning) error = null
            }
        }
    }

    override fun onStop() {
        browse?.stop()
        pauseOutput()
        super.onStop()
    }

    @Composable private fun PlayerControls() {
        if (ready && resumed && (visited || needsSoundCheck) && !websiteVisible && !busy) session?.let { client ->
            if (needsSoundCheck) {
                BasicText(if (muted) "Browser muted · playback may continue" else "Check sound in Spotify",
                    style = TextStyle(secondary, 15.sp))
                Button("Restore browser sound") { restoreSound(client) }
            }
            Transport(client, lifecycle, needsSoundCheck)
        }
    }

    private fun updateBars() {
        val style = if (theme == Theme.Dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(style, style)
    }

    @Composable private fun App() {
        val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 450
        Column(Modifier.fillMaxSize().background(canvas).safeDrawingPadding()) {
            if (!keyboard) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Title(if (profilesOpen) "Profile" else "Spotify", Modifier.weight(1f))
                if (ready && !profilesOpen) Box(Modifier.size(48.dp).semantics { contentDescription = "Profile and appearance" }
                    .clickable(role = Role.Button) {
                        browse?.hide()
                        searching = false
                        collectionOpen = false
                        profilesOpen = true
                    }, contentAlignment = Alignment.Center) { Glyph("Profile", colors.ink) }
                Box(Modifier.size(48.dp).semantics { contentDescription = "Moksha Settings" }
                    .clickable(role = Role.Button) { MokshaSettings.show(this@MainActivity) },
                    contentAlignment = Alignment.Center) { Glyph("Settings", colors.ink) }
            }
            Box(Modifier.weight(1f)) { Accounts() }
            if (ready && !keyboard && !compact) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { PlayerControls() }
                Row(Modifier.fillMaxWidth().background(colors.bar)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    val current = if (collectionOpen) "Library" else if (searching) "Search" else "Home"
                    for (tab in listOf("Home", "Search", "Library")) {
                        val activeTab = current == tab && !(profilesOpen && tab == "Home")
                        Box(Modifier.weight(1f).semantics { selected = activeTab }
                            .clickable(role = Role.Tab, enabled = !busy) {
                                if (!activeTab) {
                                    profilesOpen = false
                                    collectionOpen = tab == "Library"
                                    searching = tab == "Search"
                                    if (searching) browse?.resume() else browse?.hide()
                                }
                            }.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                            BasicText(tab, style = TextStyle(if (activeTab) mint else secondary, 16.sp,
                                if (activeTab) FontWeight.Bold else FontWeight.Medium))
                        }
                    }
                }
            } else if (ready && !keyboard) PlayerControls()
        }
    }

    @Composable private fun Accounts() {
        val current = album
        SideEffect { dismissProfiles.isEnabled = collectionOpen || searching || profilesOpen }
        val client = session
        if (collectionOpen && ready && client != null) {
            if (resumed && !websiteVisible && !busy) {
                CollectionScreen(client, filters, { collectionOpen = false }, ::visit)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    BasicText("Opening Spotify…", style = TextStyle(secondary, 16.sp))
                }
            }
            return
        }
        if (searching && ready) {
            browse?.Screen(::leaveSearch, error, visited, ::visit)
            return
        }
        if (current != null && !profilesOpen) {
            val focus = androidx.compose.ui.platform.LocalFocusManager.current
            val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)) {
                if (!typing) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(end = 8.dp)) {
                        Button("Search") { focus.clearFocus(force = true); searching = true; browse?.resume() }
                    }
                    Box(Modifier.weight(1f)) {
                        Button("Profile ${active + 1}") { profilesOpen = true }
                    }
                }
                if (!typing) Spacer(Modifier.height(20.dp))
                AlbumDetails(current, albumView, visited, ::visit, Modifier.weight(1f))
                error?.let { BasicText(it, style = TextStyle(secondary, 15.sp)) }
                if (!typing) Button("Return to player", true) {
                    focus.clearFocus(force = true)
                    visit()
                }
            }
            return
        }
        if (ready && !profilesOpen) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("Spotify", Modifier.weight(1f).semantics { heading() },
                        style = TextStyle(colors.ink, 32.sp, FontWeight.Bold))
                    BasicText("Profile ${active + 1}", Modifier.clickable(role = Role.Button) { profilesOpen = true }
                        .heightIn(min = 48.dp).padding(12.dp), style = TextStyle(mint, 16.sp))
                }
                Spacer(Modifier.height(22.dp))
                Column(Modifier.fillMaxWidth().background(colors.tile, RoundedCornerShape(24.dp)).padding(20.dp)) {
                    BasicText(if (visited) "Your player" else "Listen on Spotify",
                        style = TextStyle(colors.ink, 24.sp, FontWeight.Bold))
                    BasicText(if (visited) "Return to Spotify for playback, queue and device controls."
                        else "Open the player to sign in and choose music or podcasts.",
                        Modifier.padding(vertical = 10.dp), style = TextStyle(secondary, 16.sp, lineHeight = 23.sp))
                    Button("Open Spotify player", true) { visit() }
                }
                Spacer(Modifier.height(18.dp))
                Button("Search music") { searching = true; browse?.resume() }
                Button("Home & Library from this page") { collectionOpen = true }
                error?.let { BasicText(it, Modifier.padding(12.dp), TextStyle(secondary, 15.sp)) }
                if (albumFailed) Button("Retry album details") { session?.let(::watchAlbum) }
            }
            return
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp)) {
            Title("Appearance")
            Choices(Theme.entries.map { it.label }, theme.label) { selected ->
                theme = Theme.entries.first { it.label == selected }
                prefs.edit().putString("appearance", theme.name).apply()
                updateBars()
            }
            Choices(listOf("System size", "Larger", "Largest"), when (textScale) {
                1.15f -> "Larger"
                1.3f -> "Largest"
                else -> "System size"
            }) {
                textScale = when (it) { "Larger" -> 1.15f; "Largest" -> 1.3f; else -> 1f }
                prefs.edit().putFloat("textScale", textScale).apply()
            }
            Link("Moksha Settings") { MokshaSettings.show(this@MainActivity) }
            if (engine == BrowserEngine.GECKO) Note("GeckoView supports browsing. For protected playback and browser mute, choose Android System WebView and sign in separately.")
            else Note("Spotify may ask to use protected media when you play. You can decline and keep browsing.")
            Spacer(Modifier.height(12.dp))
            BasicText("Sign in on Spotify. Each profile keeps its own browser and sign-in.",
                style = TextStyle(secondary, 16.sp, lineHeight = 23.sp))
            Spacer(Modifier.height(32.dp))
            BasicText("Profile ${active + 1}", style = TextStyle(mint, 18.sp, FontWeight.Bold))
            Spacer(Modifier.height(14.dp))
            if (ready) Button("Open Spotify player", true) { visit() }
            else if (busy) BasicText("Opening profile…", style = TextStyle(secondary, 16.sp))
            else Button("Reconnect", true) { recreate() }
            error?.let { BasicText(it, Modifier.padding(vertical = 16.dp), TextStyle(colors.accent, 16.sp)) }
            Spacer(Modifier.height(32.dp))
            BasicText("Switching profiles closes the current player.", style = TextStyle(secondary, 14.sp))
            repeat(count) { index ->
                if (index != active) Button("Switch to profile ${index + 1}") { switchTo(index) }
            }
            Button("Add profile") { switchTo(count) }
            if (ready && albumFailed) {
                Button("Retry album details") { session?.let(::watchAlbum) }
            }
            if (ready) Button(if (current != null) "Back to album" else "Back to Home") { profilesOpen = false }
        }
    }

    @Composable private fun Button(title: String, primary: Boolean = false, action: () -> Unit) {
        Box(Modifier.fillMaxWidth().padding(top = 10.dp)
            .background(if (primary) mint else colors.tile, RoundedCornerShape(28.dp))
            .clickable(enabled = !busy, role = Role.Button, onClick = action)
            .heightIn(min = 54.dp).padding(14.dp), contentAlignment = Alignment.Center) {
            BasicText(title, style = TextStyle(if (primary) colors.onAccent else colors.ink, 16.sp, FontWeight.Bold))
        }
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
