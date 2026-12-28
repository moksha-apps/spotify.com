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
    private var detailOrigin by mutableStateOf<String?>(null)
    private fun leaveSearch() {
        val more = browse?.back() == true
        val origin = detailOrigin
        if (origin != null && browse?.inDetail != true) selectTab(origin)
        else if (!more) searching = false
    }
    private var actionTarget by mutableStateOf<String?>(null)
    private val filters = CollectionFilters()
    private val homeFilters = CollectionFilters()
    private var creating by mutableStateOf(false)
    private var albumDismissed by mutableStateOf(false)
    private var collectionOpen by mutableStateOf(false)
    private var profilesOpen by mutableStateOf(false)
    private val dismissProfiles = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                profilesOpen -> profilesOpen = false
                creating -> creating = false
                collectionOpen -> collectionOpen = false
                searching -> leaveSearch()
                else -> albumDismissed = true
            }
        }
    }
    private var resumed by mutableStateOf(false)
    private var visited by mutableStateOf(false)
    private var websiteVisible by mutableStateOf(false)
    private var ready by mutableStateOf(false)
    private var welcome by mutableStateOf(false)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val noisy = android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED)
        else registerReceiver(unplugged, noisy)
        onBackPressedDispatcher.addCallback(this, dismissProfiles)
        val pending = if (prefs.contains("welcome")) prefs.getBoolean("welcome", false) else null
        welcome = FirstVisit.pending(pending, prefs.contains("slot-0"))
        if (welcome && pending == null) prefs.edit().putBoolean("welcome", true).apply()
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
                    if (signal is SessionSignal.Account && signal.context == "main" && !signal.verified && session === client) {
                        filters.bind(null)
                        homeFilters.bind(null)
                    }
                    if (signal is SessionSignal.Website && signal.context == "browse" &&
                        signal.visible && session === client) {
                        collectionOpen = false
                        error = "Search needs attention. Open the player to check your sign-in."
                        browse?.requireSignIn()
                    }
                    if (signal is SessionSignal.Website && signal.context == "main" && session === client) {
                        if (signal.visible) browse?.forgetRecent()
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
                creating = false
                profilesOpen = false
                websiteVisible = false
                albumJob?.cancel()
                setTimer(0)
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
                                albumDismissed = false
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
                if (page is PlayerPage.Search) checkNotNull(browse).openSearch(page)
                else if (page != null) check(client.loadPath("main", page.path))
                if (!client.showWebsite("main", WebsiteSheet(if (page is PlayerPage.Search) "Search" else "Profile " + (active + 1)))) {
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

    private var timerJob: Job? = null
    private var remaining by mutableIntStateOf(0)

    private fun setTimer(minutes: Int) {
        timerJob?.cancel()
        remaining = minutes
        val client = session ?: return
        if (minutes <= 0) return
        timerJob = scope.launch {
            val end = android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
            while (session === client) {
                val left = end - android.os.SystemClock.elapsedRealtime()
                if (left <= 0) {
                    remaining = 0
                    pauseOutput()
                    return@launch
                }
                remaining = ((left + 59_999L) / 60_000L).toInt()
                delay(minOf(60_000L, left))
            }
        }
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
        browse?.forgetRecent()
        browse?.stop()
        setTimer(0)
        pauseOutput()
        super.onStop()
    }

    @Composable private fun PlayerControls(report: (String) -> Unit) {
        if (ready && resumed && (visited || needsSoundCheck) && !websiteVisible && !busy) session?.let { client ->
            if (needsSoundCheck) {
                Text(if (muted) "Browser muted · playback may continue" else "Check sound in Spotify",
                    style = TextStyle(secondary, 15.sp))
                Button("Restore browser sound") { restoreSound(client) }
            }
            Transport(client, lifecycle, needsSoundCheck, remaining, ::setTimer, report) { visit() }
        }
    }

    private fun updateBars() {
        val style = if (theme == Theme.Dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        enableEdgeToEdge(style, style)
    }

    private fun selectTab(tab: String) {
        if (detailOrigin != null) browse?.exitPublic()
        detailOrigin = null
        profilesOpen = false
        creating = tab == "Create"
        collectionOpen = tab == "Library"
        searching = tab == "Search"
        if (tab == "Home") albumDismissed = true
        if (searching) browse?.resume() else browse?.hide()
    }

    private fun enter(login: Boolean) {
        if (!welcome || !resumed || (login && (!ready || busy || session == null))) return
        welcome = false
        prefs.edit().putBoolean("welcome", false).apply()
        if (login) visit()
    }

    @Composable private fun App() {
        val step = FirstVisit.step(welcome, ready, busy)
        if (step != FirstVisit.Continue) {
            Welcome(step == FirstVisit.Choose && resumed && !busy, { enter(true) }, { enter(false) }) {
                MokshaSettings.show(this@MainActivity)
            }
            return
        }
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val current = when {
            profilesOpen -> "Profile"
            !ready -> "Spotify"
            creating -> "Create"
            collectionOpen -> "Library"
            searching -> detailOrigin ?: "Search"
            else -> "Home"
        }
        Column(Modifier.fillMaxSize().background(canvas).safeDrawingPadding()) {
            if (!keyboard) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Title(current, Modifier.weight(1f))
                if (ready && !profilesOpen) Box(Modifier.size(48.dp).semantics { contentDescription = "Profile and appearance" }
                    .clickable(role = Role.Button) { profilesOpen = true },
                    contentAlignment = Alignment.Center) { Glyph("Profile", colors.ink) }
                Box(Modifier.size(48.dp).semantics { contentDescription = "Moksha Settings" }
                    .clickable(role = Role.Button) { MokshaSettings.show(this@MainActivity) },
                    contentAlignment = Alignment.Center) { Glyph("Settings", colors.ink) }
            }
            val activeClient = session
            if (ready && activeClient != null && resumed && !websiteVisible && !busy) {
                ItemActions(activeClient, actionTarget, { actionTarget = null }, ::visit)
            } else if (actionTarget != null) SideEffect { actionTarget = null }
            val foreground = activeClient.takeIf { ready && resumed && !busy && !websiteVisible && visited }
            var playerSummary by remember(foreground) { mutableStateOf("") }
            CompositionLocalProvider(LocalPlayerSession provides foreground, LocalPlayerSummary provides playerSummary) {
                Box(Modifier.weight(1f)) { Accounts() }
            }
            if (ready && !websiteVisible && resumed) PlayerControls { playerSummary = it }
            if (ready && !keyboard) {
                Row(Modifier.fillMaxWidth().background(colors.bar)) {
                    for (tab in listOf("Home", "Search", "Library", "Create")) {
                        val activeTab = current == tab
                        val tint = if (activeTab) mint else secondary
                        Column(Modifier.weight(1f).semantics { selected = activeTab }
                            .clickable(role = Role.Tab, enabled = !busy) { selectTab(tab) },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.fillMaxWidth().height(2.dp).background(if (activeTab) tint else colors.bar))
                            Spacer(Modifier.height(6.dp))
                            Glyph(tab, tint)
                            Text(tab, Modifier.padding(vertical = 4.dp), TextStyle(tint, 13.sp,
                                if (activeTab) FontWeight.Bold else FontWeight.Medium))
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Shortcuts(links: Map<String, String>) {
        var target by remember { mutableStateOf<String?>(null) }
        target?.let { label ->
            if (label == "Queue") ConfirmVisit(label, "Open Queue in the Spotify player, then return to Library. Use Page actions for available changes.",
                { target = null }) { visit() }
            else ConfirmVisit(label, "Opening this page can stop playback. Return to " + (if (collectionOpen) "Library" else "Home") +
                " to browse loaded items. Sign in on Spotify if asked.",
                { target = null }) { val path = links.getValue(label)
                    visit(if (collectionPath.matches(path)) PlayerPage.Entry(path) else PlayerPage.Destination(path)) }
        }
        var more by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically) {
            Link(if (visited) "Player" else "Sign in on Spotify") { visit() }
            Link(if (more) "Fewer" else "More") { more = !more }
            if (more) {
                Link("Page actions") { actionTarget = "" }
                if (collectionOpen) Link("Queue") { target = "Queue" }
                for (label in links.keys) Link(label) { target = label }
            }
        }
    }

    @Composable private fun Create() {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Note("Sign in to Spotify, then choose Create in Your Library. Spotify asks for details and handles invitations.")
            val choices = listOf(
                "Playlist" to "Collect songs and episodes. Choosing Playlist on Spotify can create the list immediately.",
                "Blend" to "Mix your tastes with a friend. Review the invitation on Spotify before sending it.",
                "Folder" to "Group playlists. Look for Create folder or Move to folder in Spotify’s menu."
            )
            var choice by remember { mutableStateOf<Pair<String, String>?>(null) }
            for (item in choices) Column(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                choice = item
            }.padding(vertical = 16.dp)) {
                Title(item.first, size = 18)
                Note(item.second)
            }
            choice?.let { item ->
                ConfirmVisit(item.first, "Opening Your Library can stop playback. Choose Create, then " + item.first +
                    " if Spotify offers it. Nothing is created by opening the library.", { choice = null }) {
                    visit(PlayerPage.Destination("/collection"))
                }
            }
            Link("Explore without signing in") { selectTab("Search") }
        }
    }

    @Composable private fun Preferences() {
        val store = LocalArtwork.current
        var query by remember { mutableStateOf("") }
        var clear by remember { mutableStateOf(false) }
        var freed by remember { mutableStateOf<Int?>(null) }
        Title("Settings", Modifier.padding(top = 20.dp, bottom = 8.dp))
        FilterField(query, "Find a setting") { query = it }
        val term = query.trim()
        val topics = linkedMapOf(
            "Profile and account" to "Name, photo, playlists, followers, plan, password and sign out",
            "Privacy" to "Private session, listening activity, recent artists, hidden artists and blocked people",
            "Playback" to "Autoplay, explicit content, crossfade, podcast speed and moving covers",
            "Audio" to "Streaming quality, volume, normalization and equalizer",
            "Notifications" to "New music, episodes, playlists and concerts",
            "Language and display" to "Language, compact library, motion and play counts"
        )
        val matches = topics.filter { (name, details) -> (name + " " + details).contains(term, true) }
        val storage = "Storage covers cache".contains(term, true)
        val browser = "Browser debug GeckoView WebView Moksha Settings".contains(term, true)
        val appearance = "Appearance text size theme".contains(term, true)
        if (browser) Link("Moksha Settings") { MokshaSettings.show(this@MainActivity) }
        if (appearance) Note("Change appearance and text size above.")
        if (storage) {
            Title("Device storage", Modifier.padding(top = 14.dp), 18)
            Note("Cover cache · " + android.text.format.Formatter.formatFileSize(this@MainActivity, store.bytes.toLong()))
            if (store.bytes > 0) Link("Clear covers") { clear = true }
            freed?.let { Note("Cleared " + android.text.format.Formatter.formatFileSize(this@MainActivity, it.toLong()) + " of artwork from memory.") }
            if (clear) androidx.compose.ui.window.Dialog(onDismissRequest = { clear = false }) {
                Column(Modifier.background(colors.bar, colors.shape).padding(20.dp)) {
                    Title("Clear cached artwork?")
                    Note("Covers will load again when you browse. Your Spotify library and sign-in stay intact.")
                    Link("Clear covers") { freed = store.clear(); clear = false }
                    Link("Cancel") { clear = false }
                }
            }
        }
        if (matches.isEmpty() && !storage && !browser && !appearance) Note("No matching settings")
        if (ready && matches.isNotEmpty()) {
            Title("In Spotify", Modifier.padding(top = 16.dp), 18)
            Note("Available options depend on your account and browser. Use Spotify’s profile menu to manage your account.")
            if ("Privacy" in matches) Link("Private session") { actionTarget = "/settings" }
            var selected by remember { mutableStateOf<String?>(null) }
            for ((name, description) in matches) Column(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                selected = name
            }.padding(vertical = 12.dp)) {
                Text(name, style = TextStyle(colors.accent, 16.sp, FontWeight.Bold))
                Note(description)
            }
            selected?.let { name ->
                val profile = name == "Profile and account"
                ConfirmVisit(name, if (profile) "For a display name, open Edit profile in Spotify and return with the form open. Check Page actions for a verified editor. Review other account changes in Spotify."
                    else "Opening Spotify Settings can stop playback. Check the available controls there.",
                    { selected = null }) { visit(if (profile) null else PlayerPage.Destination("/settings")) }
            }
        }
        @Suppress("DEPRECATION")
        val version = remember { packageManager.getPackageInfo(packageName, 0).versionName }
        Note("Spotify applet · " + (version ?: "Development build"))
    }

    @Composable private fun Accounts() {
        val current = album.takeUnless { albumDismissed }
        SideEffect { dismissProfiles.isEnabled = collectionOpen || searching || profilesOpen || creating || current != null }
        val client = session
        if (!profilesOpen && ready && client != null && (collectionOpen || (!creating && !searching && current == null))) {
            val home = !collectionOpen
            key(home) {
                Column(Modifier.fillMaxSize()) {
                    Shortcuts(if (home) linkedMapOf("Spotify Home" to "/", "What’s new" to "/content-feed", "Recents" to "/recently-played",
                        "Browse" to "/search", "Concerts" to "/concerts")
                        else linkedMapOf("Your Library" to "/collection", "Liked Songs" to "/collection/tracks", "Your Episodes" to "/collection/episodes"))
                    error?.let { Note(it, Modifier.padding(horizontal = 16.dp)) }
                    if (home && album != null) Link("Return to album") { albumDismissed = false }
                    if (home && albumFailed) Link("Retry album details") { watchAlbum(client) }
                    if (resumed && !websiteVisible && !busy) {
                        CollectionScreen(client, if (home) homeFilters else filters, home, { selectTab("Search") }, { topic ->
                            selectTab("Search")
                            browse?.explore(topic)
                        }, { path, title ->
                            detailOrigin = if (home) "Home" else "Library"
                            collectionOpen = false
                            searching = true
                            browse?.openPublic(path, title)
                        }, ::visit) { actionTarget = it }
                    } else Note("Opening Spotify…", Modifier.padding(16.dp))
                }
            }
            return
        }
        if (!profilesOpen && creating && ready) {
            Column { error?.let { Note(it) }; Create() }
            return
        }
        if (!profilesOpen && searching && ready) {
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
                error?.let { Text(it, style = TextStyle(secondary, 15.sp)) }
                if (!typing) Button("Return to player", true) {
                    focus.clearFocus(force = true)
                    visit()
                }
            }
            return
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp)) {
            if (!ready) {
                Title("Spotify", size = 32)
                if (busy) {
                    Note("Opening profile " + (active + 1) + "…", Modifier.padding(vertical = 16.dp))
                    Note("Browse without signing in. Spotify will ask separately before protected playback.")
                    return@Column
                }
                error?.let { Note(it, Modifier.padding(vertical = 16.dp)) }
                Button("Reconnect", true) { recreate() }
                Link("Moksha Settings") { MokshaSettings.show(this@MainActivity) }
            }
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
            if (engine == BrowserEngine.GECKO) Note("GeckoView supports browsing. For protected playback and browser mute, choose Android System WebView and sign in separately.")
            else Note("Spotify may ask to use protected media when you play. You can decline and keep browsing.")
            Spacer(Modifier.height(12.dp))
            Text("Sign in on Spotify. Each profile keeps its own browser and sign-in.",
                style = TextStyle(secondary, 16.sp, lineHeight = 23.sp))
            Spacer(Modifier.height(32.dp))
            Text("Profile ${active + 1}", style = TextStyle(mint, 18.sp, FontWeight.Bold))
            Spacer(Modifier.height(14.dp))
            if (ready) Button("Open Spotify player", true) { visit() }

            if (ready) error?.let { Text(it, Modifier.padding(vertical = 16.dp), TextStyle(colors.accent, 16.sp)) }
            Spacer(Modifier.height(32.dp))
            Text("Switching profiles closes the current player.", style = TextStyle(secondary, 14.sp))
            repeat(count) { index ->
                if (index != active) Button("Switch to profile ${index + 1}") { switchTo(index) }
            }
            Button("Add profile") { switchTo(count) }
            if (ready && albumFailed) {
                Button("Retry album details") { session?.let(::watchAlbum) }
            }
            Preferences()
            if (ready) Button("Back") { profilesOpen = false }
        }
    }

    @Composable private fun Button(title: String, primary: Boolean = false, action: () -> Unit) {
        Box(Modifier.fillMaxWidth().padding(top = 10.dp)
            .background(if (primary) mint else colors.tile, colors.shape)
            .clickable(enabled = !busy, role = Role.Button, onClick = action)
            .heightIn(min = 54.dp).padding(14.dp), contentAlignment = Alignment.Center) {
            Text(title, style = TextStyle(if (primary) colors.onAccent else colors.ink, 16.sp, FontWeight.Bold))
        }
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
