package applet

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

private data class Entry(
    val title: String, val kind: String, val path: String, val section: String, val source: String,
    val art: String, val creator: String, val duration: String, val date: String,
    val explicit: Boolean, val unavailable: Boolean, val venue: String, val time: String,
    val activity: String, val heading: String, val profile: String, val owned: Boolean, val current: Boolean,
    val creatorLink: String, val albumLink: String, val album: String, val queueGroup: String,
    val byline: String, val cover: String, val details: String,
    val chapter: Boolean, val progress: String,
) {
    val progressGroup = when {
        !chapter || progress.isBlank() -> ""
        progress == "Completed" -> "Completed"
        progress == "0%" -> "0%"
        progress == "100%" -> "100%"
        else -> "In progress"
    }
    val subtitle = listOf(if (chapter) "Chapter" else queueGroup, progress, if (explicit) "Explicit" else "",
        if (chapter) "" else creator.ifBlank { kind.replaceFirstChar { it.uppercase() } },
        album, duration, date, time, venue, if (current) "Now playing" else "", if (unavailable) "Unavailable" else "").filter { it.isNotBlank() }.joinToString(" · ")
}

internal val collectionPath = Regex("/(?:(?:album|artist|track|episode|show|playlist|concert|folder|author|chapter)/[a-zA-Z0-9]{22}|user/(?![.]{1,2}(?:/|$))[a-zA-Z0-9_.-]{1,128}(?:/following|/followers)?|collection/(?:tracks|episodes)|genre/[a-zA-Z0-9_-]{1,80})")

internal data class ReadingRow(
    val title: String, val byline: String, val art: String, val heading: String,
)

@Composable private fun ReadingList(rows: List<ReadingRow>, offline: Boolean, back: () -> Unit) {
    var term by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Title(rows.firstOrNull()?.heading?.ifBlank { "Your Library" } ?: "Your Library", size = 18)
        Note(if (offline) "Offline · Read only" else "Saved for this session · Read only")
        Note("Only loaded items and covers in memory are available. No audio is saved.")
        if (!offline) Link("Back to live list", back)
        if (rows.isNotEmpty()) FilterField(term, "Search this list") { term = it }
        LazyColumn(Modifier.weight(1f)) {
            if (rows.isEmpty()) item { Note("Reconnect to load your list.") }
            items(rows.filter { it.title.contains(term.trim(), true) || it.byline.contains(term.trim(), true) }) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(row.art, 48.dp, cachedOnly = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.title, style = TextStyle(colors.ink, 15.sp, FontWeight.Bold))
                        Note(row.byline)
                    }
                }
            }
        }
    }
}

internal class CollectionFilters {
    var owner: String? = null
    var term by mutableStateOf("")
    var place by mutableStateOf("")
    var date by mutableStateOf("All dates")
    var category by mutableStateOf("All")
    var order by mutableStateOf("Site order")
    var layout by mutableStateOf("List")
    var reading by mutableStateOf(emptyList<ReadingRow>())
    var pins by mutableStateOf(emptySet<String>())
    var scroll = LazyListState()
    var homeScroll = LazyListState()
    var homeCategory by mutableStateOf("All")
    var shelf by mutableStateOf<String?>(null)

    fun bind(next: String?) {
        if (owner == next) return
        term = ""
        place = ""
        date = "All dates"
        category = "All"
        order = "Site order"
        layout = "List"
        reading = emptyList()
        pins = emptySet()
        scroll = LazyListState()
        homeScroll = LazyListState()
        homeCategory = "All"
        shelf = null
        owner = next
    }
}

@Composable internal fun ConfirmVisit(title: String, note: String, dismiss: () -> Unit, proceed: String = "Continue in Spotify", open: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(colors.bar, colors.shape).verticalScroll(rememberScrollState())
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Title(title)
            Note(note)
            Link(proceed) { dismiss(); open() }
            Link("Cancel", dismiss)
        }
    }
}

@Composable private fun EntryCard(entry: Entry, compact: Boolean, grid: Boolean, pinned: Boolean, choose: () -> Unit) {
    val label = if (pinned) "Pinned · " + entry.title else entry.title
    val target = Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onClick = choose,
        onLongClickLabel = "Item options", onLongClick = choose).heightIn(min = 48.dp).padding(vertical = 6.dp)
    @Composable fun Caption() {
        Text(label, style = TextStyle(colors.ink, 15.sp, FontWeight.Bold), maxLines = 2)
        Note(entry.subtitle)
    }
    if (grid) Column(target, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) { Cover(entry.art, maxWidth) }
        Caption()
    } else Row(target, verticalAlignment = Alignment.CenterVertically) {
        if (!compact) {
            Cover(entry.art, 52.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) { Caption() }
        Text("•••", Modifier.padding(8.dp), TextStyle(colors.muted, 13.sp))
    }
}

@Composable private fun Shelves(entries: List<Entry>, filters: CollectionFilters, choose: (Entry) -> Unit, search: () -> Unit) {
    val category = filters.homeCategory
    val scroll = filters.homeScroll
    val rows = remember(entries, category) {
        entries.filter {
            val book = it.kind == "author" || it.section.contains("book", true)
            when (category) {
                "Music" -> it.kind in listOf("track", "album", "artist", "playlist") && !book
                "Podcasts" -> it.kind in listOf("show", "episode") && !book
                "Audiobooks" -> book
                else -> true
            }
        }
    }
    Choices(listOf("All", "Music", "Podcasts", "Audiobooks"), category) {
        filters.homeCategory = it
        scroll.requestScrollToItem(0)
        filters.shelf = null
    }
    val sections = remember(rows) { rows.groupBy { it.section } }
    val expanded = sections[filters.shelf]
    val activity = LocalContext.current as? ComponentActivity
    if (expanded != null && activity != null) DisposableEffect(activity, filters) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { filters.shelf = null }
        }
        activity.onBackPressedDispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
    val position = if (expanded == null) scroll else remember(filters.shelf) { LazyListState() }
    if (rows.isEmpty()) Link("Search Spotify", search)
    LazyColumn(Modifier.fillMaxSize(), state = position, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (expanded != null) {
            item { Link("Back to shelves") { filters.shelf = null } }
            items(expanded) { entry -> EntryCard(entry, false, false, false) { choose(entry) } }
        } else {
            val quick = rows.filter { it.section.equals("Quick access", true) || it.section == "Home" }.take(6)
            items(quick.chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (entry in pair) Row(Modifier.weight(1f).background(colors.tile, colors.shape)
                        .clickable(role = Role.Button) { choose(entry) }, verticalAlignment = Alignment.CenterVertically) {
                        Cover(entry.art, 54.dp)
                        Text(entry.title, Modifier.padding(8.dp), TextStyle(colors.ink, 14.sp, FontWeight.Bold), maxLines = 2)
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            for ((name, group) in sections) {
                val cards = group.filterNot { it in quick }
                if (cards.isEmpty()) continue
                item("section-" + name) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Title(name, Modifier.weight(1f), 18)
                        Link("See all") { filters.shelf = name }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(cards) { entry ->
                            Box(Modifier.width(142.dp)) { EntryCard(entry, false, true, false) { choose(entry) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Setup(
    session: Session, verified: Boolean, library: Boolean, expired: Boolean,
    close: () -> Unit, refresh: () -> Unit, visit: (PlayerPage?) -> Unit,
) {
    var player by remember { mutableStateOf("Checking local playback…") }
    var decision by remember(verified) { mutableStateOf("") }
    LaunchedEffect(session) {
        val playing = try { withTimeoutOrNull(3500) { session.localPlayerReady() } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        player = if (playing == true) "Local playback detected."
            else "Local playback hasn’t been confirmed. Check the player and output device in Spotify."
    }
    if (decision.isNotEmpty()) {
        val logout = decision == "Sign out"
        ConfirmVisit(decision, if (logout) "Select Log out in Spotify’s profile menu to finish. This can stop playback and hide your library on this profile."
            else "Opening your library in Spotify can interrupt playback. Return here to see loaded items.",
            { decision = "" }) {
            close()
            visit(if (logout) null else PlayerPage.Destination("/collection"))
        }
        return
    }
    Dialog(onDismissRequest = close) {
        Column(Modifier.background(colors.bar, colors.shape).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Title("Spotify setup")
            Title("Account", size = 18)
            Note(when {
                verified -> "Spotify account verified for this profile."
                expired -> "Your session expired. Sign in again to reconnect."
                else -> "Account not verified. You can keep browsing as a guest."
            })
            if (verified) Link("Sign out") { decision = "Sign out" }
            else Link(if (expired) "Reconnect" else "Sign in or check account") { close(); visit(null) }
            Title("Your Library", size = 18)
            Note(when {
                !verified -> "Sign in to see saved items."
                library -> "Spotify has loaded library items."
                else -> "Open Your Library in Spotify, then return to the Library tab."
            })
            if (verified && !library) Link("Open Your Library") { decision = "Your Library" }
            Title("Player", size = 18)
            Note(player)
            Note("If asked, you can decline the protected media identifier and keep browsing.")
            Link("Check player") { close(); visit(null) }
            Link("Refresh account and list") { close(); refresh() }
            Link("Done", close)
        }
    }
}

@Composable internal fun CollectionScreen(
    session: Session, filters: CollectionFilters, home: Boolean, search: () -> Unit, explore: (String) -> Unit,
    detail: (String, String) -> Unit, open: (PlayerPage?) -> Unit, actions: (String) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var entries by remember(attempt) { mutableStateOf(emptyList<Entry>()) }
    var status by remember(attempt) { mutableStateOf(if (home) "Search Spotify while Home loads." else "Checking your account…") }
    var expired by remember(attempt) { mutableStateOf(false) }
    var setup by remember(attempt) { mutableStateOf(false) }
    var selected by remember(attempt) { mutableStateOf<Entry?>(null) }
    var verified by remember(attempt) { mutableStateOf<String?>(null) }
    var undo by remember(attempt) { mutableStateOf<Set<String>?>(null) }
    var disconnected by remember(attempt) { mutableStateOf(false) }
    var preview by remember(attempt) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(session, attempt) {
        val work = coroutineContext.job
        var epoch: String? = null
        fun clear() {
            filters.bind(null)
            expired = false
            disconnected = false
            preview = false
            entries = emptyList()
            selected = null
            verified = null
            undo = null
            status = if (home) "Browse by topic or search without signing in."
                else "No verified account link. Sign in or open your library in Spotify."
        }
        try {
            session.onSignal { event ->
                if (event is SessionSignal.Account && event.context == "main") {
                    if (verified != null && (!event.verified || (epoch != null && epoch != event.epoch))) {
                        clear()
                        attempt++
                        work.cancel()
                    } else epoch = event.epoch
                }
            }.use {
                val owner = withTimeoutOrNull(5000) { session.accountScope("main") }
                ensureActive()
                filters.bind(owner)
                if (owner == null && !home) clear()
                verified = owner
                val feedName = if (owner == null) "guestHome" else "collection"
                val query = Query("main", feedName, mapOf("feedKey" to "current"),
                    if (owner == null) "memory" else "account", emptyList(), if (owner == null) "memory" else "private")
                if (home || owner != null) status = if (home) "Browse by topic or search while Spotify loads." else "Loading your library…"
                val deadline = launch {
                    delay(8000)
                    status = if (home) "Use search or open Spotify Home for more recommendations."
                        else "Open a collection in Spotify and return to see the items loaded there."
                }
                session.observeObjects(query, Bounds(0, 100)).use { feed ->
                    feed.states.collect { state ->
                        if (state is FeedState.Closed || state is FeedState.Failed) {
                            deadline.cancel()
                            clear()
                            status = "Spotify stopped updating this page. Check your connection and try again."
                        } else if (state is FeedState.Rows && !state.cached && verified == owner) {
                            val top = state.items.firstOrNull()?.value
                            disconnected = owner != null && top?.optBoolean("offline") == true
                            if (disconnected) {
                                selected = null
                                entries = emptyList()
                                val rows = state.items.mapNotNull { item ->
                                    val row = item.value
                                    if (!row.optBoolean("offline") || row.optString("title").isBlank()) null
                                    else ReadingRow(row.getString("title"), row.optString("artist").ifBlank { row.optString("kind") },
                                        row.optString("art"), row.optString("heading"))
                                }
                                if (!home && filters.reading.isEmpty() && rows.isNotEmpty()) filters.reading = rows
                                return@collect
                            }
                            val landing = top?.optString("landing").orEmpty()
                            expired = owner == null && landing == "expired"
                            if (owner == null && !home) {
                                deadline.cancel()
                                status = if (expired) "Your session expired. Reconnect to see your library."
                                    else "Sign in or open your profile menu in Spotify to verify your account."
                                return@collect
                            }
                            if (home && owner == null && landing.isNotBlank()) {
                                deadline.cancel()
                                status = when (landing) {
                                    "expired" -> "Your session expired. Reconnect to see your library and personal mixes."
                                    "cookies" -> "Spotify has cookie choices waiting. Open Spotify to review them."
                                    "offer" -> "Spotify is showing an offer. You can close it there or search here."
                                    "guest" -> "Explore as a guest. Sign in for your library and personal mixes."
                                    else -> "Browse by topic or search without signing in."
                                }
                            }
                            val next = state.items.mapNotNull { item ->
                                val row = item.value
                                val path = row.optString("destination")
                                val source = row.optString("source")
                                val kind = path.removePrefix("/").substringBefore("/")
                                if (!collectionPath.matches(path) || kind != row.optString("kind") || home != (source == "home" || source == "activity")) null
                                else Entry(row.getString("title"), kind, path, row.optString("section"), source,
                                    row.optString("art"), row.optString("artist"), row.optString("duration"),
                                    row.optString("date"), row.optBoolean("explicit"), row.optBoolean("unavailable"),
                                    row.optString("venue"), row.optString("time"), row.optString("activity"),
                                    row.optString("heading"), row.optString("profile"), row.optBoolean("owned"),
                                    row.optBoolean("current"), row.optString("creatorLink"), row.optString("albumLink"), row.optString("album"),
                                    row.optString("queueGroup"), row.optString("byline"), row.optString("cover"), row.optString("details"),
                                    row.optBoolean("chapter"), row.optString("progress"))
                            }
                            ensureActive()
                            entries = next
                            selected = selected?.takeIf { it in next }
                        } else {
                            entries = emptyList()
                            selected = null
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { clear() }
    }
    if (!home && verified != null && (disconnected || preview)) {
        ReadingList(filters.reading, disconnected) { preview = false }
        return
    }
    selected?.let { target ->
        Dialog(onDismissRequest = { selected = null }) {
            Column(Modifier.background(colors.bar, colors.shape).verticalScroll(rememberScrollState()).padding(20.dp)) {
                Title(target.title)
                Note(target.subtitle)
                Note(if (target.kind == "concert") {
                    if (target.venue.isBlank() || target.time.isBlank()) "Check time and venue on Spotify before continuing to a ticket seller. Back returns to the event."
                    else "Spotify lists ticket sellers. Check the seller before leaving Spotify. Back returns to the event."
                } else if (target.chapter) "Check chapter access and resume position in Spotify. Opening a chapter can interrupt playback."
                else if (target.unavailable) "Spotify marked this unavailable. Check the release or account restrictions."
                else "Opening in Spotify can stop playback. Use its menu for save, queue, radio and playlist options when available.")
                fun resolve(showDetail: Boolean, path: String = target.path) {
                    val expected = verified
                    selected = null
                    scope.launch {
                        val actual = if (expected == null) null else try { session.accountScope("main") }
                            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                        ensureActive()
                        if (actual != expected || verified != expected || target !in entries) {
                            attempt++
                        } else if (showDetail) detail(target.path, target.title)
                        else open(PlayerPage.Entry(path))
                    }
                }
                when (target.kind) {
                    "album" -> Link("Browse tracks") { resolve(true) }
                    "artist" -> Link("Browse releases") { resolve(true) }
                    "show" -> Link(if (target.section.contains("book", true)) "Browse chapters" else "Browse episodes or chapters") { resolve(true) }
                    "author" -> Link("Browse audiobooks") { resolve(true) }
                    "episode" -> if (!target.chapter) Link("Episode details") { resolve(true) }
                }
                if (target.unavailable && !target.chapter) Link("Find another release") {
                    selected = null
                    explore(target.title.take(90))
                }
                if (collectionPath.matches(target.creatorLink)) Link("Open artist in Spotify") { resolve(false, target.creatorLink) }
                if (collectionPath.matches(target.albumLink)) Link("Open album in Spotify") { resolve(false, target.albumLink) }
                if (target.kind == "folder") Note("Open the folder, then return to Library for its playlists and subfolders. Use Spotify’s menu to move or rename it.")
                if (target.kind == "user" && target.creator == "Collaborator") Note("Check this person’s role in Page actions. Use Spotify's playlist menu for invitations.")
                if (target.kind == "track") Note("For credits, radio or adding to a playlist, open the track menu in Spotify.")
                if (target.kind == "playlist") Note(if (target.owned)
                    "Open Edit details in Spotify, then return to Page actions to change a verified name. Use Spotify for artwork, invitations or moving the playlist."
                    else "Open this playlist for save, copy, radio and report options.")
                if (verified != null && target.kind != "concert" && !target.chapter) Link("Manage on this page") { selected = null; actions(target.path) }
                Link(if (target.kind == "concert") "Event and tickets in Spotify" else "Open in Spotify") { resolve(false) }
                ShareLink(target.kind, target.path.substringAfterLast("/"), target.title)
                if (!home && verified != null && target.queueGroup.isBlank()) {
                    val pinned = target.path in filters.pins
                    Link(if (pinned) "Unpin here" else "Pin for this session") {
                        undo = filters.pins
                        filters.pins = if (pinned) filters.pins - target.path else filters.pins + target.path
                        selected = null
                        filters.scroll.requestScrollToItem(0)
                    }
                }
                Link("Cancel") { selected = null }
            }
        }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        val first = entries.firstOrNull()
        val profile = first?.profile?.takeIf { verified != null && collectionPath.matches(it) }
        var profilePrompt by remember(profile) { mutableStateOf(false) }
        if (profile != null && profilePrompt) ConfirmVisit("Your profile",
            "Opening your profile can stop playback. Select Following or Followers in Spotify, then return to Home to browse the loaded list.",
            { profilePrompt = false }) {
            scope.launch {
                val expected = verified ?: return@launch
                val current = try { session.accountScope("main") }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                ensureActive()
                if (current == expected && verified == expected && entries.firstOrNull()?.profile == profile)
                    open(PlayerPage.Entry(profile))
                else attempt++
            }
        }
        if (setup) Setup(session, verified != null, entries.any { it.source == "library" }, expired,
            { setup = false }, { attempt++ }, open)
        if (first != null) Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (home && profile != null) Link("Profile and following") { profilePrompt = true }
            Link("Spotify setup") { setup = true }
        }
        if (!home && verified != null) Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (entries.any { it.queueGroup.isBlank() && it.kind != "user" }) Link("Keep list for this session") {
                filters.reading = entries.filter { it.queueGroup.isBlank() && it.kind != "user" }.map {
                    ReadingRow(it.title, it.subtitle, it.art, it.heading)
                }
                preview = true
            }
            if (filters.reading.isNotEmpty()) {
                Link("Read saved list") { preview = true }
                Link("Forget list") { filters.reading = emptyList() }
            }
        }
        if (first == null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (home) {
                    Row(Modifier.fillMaxWidth().background(colors.tile, colors.shape)
                        .clickable(role = Role.Button, onClick = search).heightIn(min = 52.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph("Search", colors.ink)
                        Spacer(Modifier.width(12.dp))
                        Text("Search songs, artists and podcasts", style = TextStyle(colors.ink, 16.sp))
                    }
                    Title("Explore", Modifier.padding(vertical = 12.dp), 18)
                    val topics = listOf("Music", "Podcasts", "Audiobooks", "New releases", "Focus", "Workout")
                    for ((index, pair) in topics.chunked(2).withIndex()) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEachIndexed { column, topic ->
                                Row(Modifier.weight(1f).background(colors.tile, colors.shape)
                                    .border(1.dp, colors.line, colors.shape).clickable(role = Role.Button, onClickLabel = "Search Spotify") {
                                        explore(topic)
                                    }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TopicArt(index * 2 + column)
                                    Text(topic, Modifier.padding(8.dp), TextStyle(colors.ink, 14.sp, FontWeight.Bold))
                                }
                            }
                        }
                    }
                    Title("On Spotify", Modifier.padding(top = 18.dp), 18)
                }
                Note(status, Modifier.padding(vertical = 12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Link(if (expired) "Reconnect" else "Open Spotify") { open(null) }
                    Link("Spotify setup") { setup = true }
                    Link("Refresh") { attempt++ }
                    if (!home) Link("Search", search)
                }
                if (home) Note("Protected playback is optional for browsing. If Spotify asks for a media identifier, you can decline and keep searching.")
                if (!home) Note("Liked Songs and Your Episodes appear after you save items on Spotify.")
            }
        } else if (home && first.source == "home") Shelves(entries, filters, { selected = it }, search)
        else {
            val concerts = first.kind == "concert"
            val heading = first.activity.ifBlank { first.heading.ifBlank { if (first.source == "page") "On this page" else "" } }
            if (heading.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                if (first.cover.isNotEmpty()) { Cover(first.cover, 52.dp); Spacer(Modifier.width(10.dp)) }
                Column(Modifier.weight(1f)) {
                    Title(heading, size = 18)
                    if (first.byline.isNotBlank()) Note(first.byline)
                    if (first.details.isNotBlank()) Note(first.details)
                }
            }
            val position = if (home) filters.homeScroll else filters.scroll
            Note(when {
                first.chapter -> "Loaded chapters · Progress appears only when Spotify shows it."
                home -> "Loaded items only"
                else -> "Loaded items only · Pins last for this session"
            })
            FilterField(filters.term, if (concerts) "Find an artist" else "Find by name, album or creator") { filters.term = it }
            val kinds = remember(entries) {
                if (first.chapter) entries.map { it.progressGroup }.filter { it.isNotBlank() }.distinct()
                else entries.map { it.kind }.distinct() + listOfNotNull("Mine".takeIf { entries.any { it.owned } },
                    "Collaborators".takeIf { entries.any { it.kind == "user" && it.creator == "Collaborator" } })
            }
            val active = filters.category.takeIf { it in kinds } ?: "All"
            if (kinds.size > 1 || (first.chapter && kinds.isNotEmpty())) Choices(listOf("All") + kinds, active) { filters.category = if (active == it) "All" else it }
            val dates = remember(entries) { entries.map { it.date }.filter { it.isNotBlank() }.distinct().sorted() }
            val day = filters.date.takeIf { concerts && it in dates } ?: "All dates"
            if (concerts) {
                FilterField(filters.place, "City or venue") { filters.place = it }
                Choices(listOf("All dates") + dates, day) { filters.date = it }
                if (filters.place.isNotEmpty() || filters.term.isNotEmpty() || day != "All dates") Link("Clear filters") {
                    filters.place = ""
                    filters.term = ""
                    filters.date = "All dates"
                }
            }
            var options by remember { mutableStateOf(false) }
            if (first.queueGroup.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Link(filters.order + " · " + filters.layout) { options = !options }
                undo?.let { old -> Link("Undo") { filters.pins = old; undo = null } }
            }
            if (options && first.queueGroup.isBlank()) {
                val orders = listOf("Site order", "Name", "Creator") +
                    listOfNotNull("Album".takeIf { entries.any { it.album.isNotBlank() } }) +
                    listOfNotNull("Date added".takeIf { entries.any { it.date.isNotBlank() } },
                        "Duration".takeIf { entries.any { it.duration.isNotBlank() } })
                Choices(orders, filters.order) { filters.order = it }
                Choices(listOf("List", "Compact", "Grid", "Small grid"), filters.layout) { filters.layout = it }
            }
            val matches = remember(entries, filters.term, active, filters.order, filters.pins, day, filters.place) {
                val term = filters.term.trim()
                val rows = entries.filter { (active == "All" || it.kind == active || it.progressGroup == active || (active == "Mine" && it.owned) || (active == "Collaborators" && it.kind == "user" && it.creator == "Collaborator")) &&
                    (!concerts || (it.venue.contains(filters.place.trim(), true) && (day == "All dates" || it.date == day))) &&
                    (it.title.contains(term, true) || it.creator.contains(term, true) || it.album.contains(term, true)) }
                if (first.queueGroup.isNotBlank()) return@remember rows
                when (filters.order) {
                    "Name" -> rows.sortedBy { it.title.lowercase() }
                    "Album" -> rows.sortedBy { it.album.lowercase() }
                    "Creator" -> rows.sortedBy { it.creator.lowercase() }
                    "Date added" -> rows.sortedByDescending { it.date }
                    "Duration" -> rows.sortedBy { it.duration.split(":").fold(0) { sum, x -> sum * 60 + (x.toIntOrNull() ?: 0) } }
                    else -> rows
                }.sortedByDescending { it.path in filters.pins }
            }
            val columns = if (first.queueGroup.isNotBlank()) 1 else when (filters.layout) { "Grid" -> 2; "Small grid" -> 3; else -> 1 }
            val groups = remember(matches, columns) { matches.chunked(columns) }
            val playing = matches.indexOfFirst { it.current }
            if (playing >= 0) Link("Show current item") { position.requestScrollToItem(playing / columns) }
            LazyColumn(Modifier.weight(1f), state = position) {
                if (matches.isEmpty()) item { Note("No matches in the loaded items") }
                items(groups) { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        group.forEach { entry ->
                            Box(Modifier.weight(1f)) {
                                EntryCard(entry, filters.layout == "Compact", columns > 1, entry.path in filters.pins) { selected = entry }
                            }
                        }
                        repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                item { Link("See more in Spotify") { open(null) } }
            }
        }
    }
}
