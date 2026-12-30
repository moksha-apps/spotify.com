package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val topics = listOf("Music", "Podcasts", "Audiobooks", "New releases", "Pop", "Hip-Hop", "Rock", "Indie",
    "Jazz", "Classical", "Focus", "Chill", "Sleep", "Workout")
private val topicPairs = topics.chunked(2)

@Composable internal fun SearchScreen(app: App) {
    val search = app.search
    val keys = LocalFocusManager.current
    val open = search.focused || search.query.isNotEmpty()
    fun leave() { keys.clearFocus(true); search.focused = false; search.eager = false; search.clear() }
    // With keys alone the system puts focus straight back in the field, so an empty one must not hold on to Back.
    val keyed = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    BackHandler(if (keyed) search.query.isNotEmpty() else open) { leave() }
    // The field is there from the first frame, so the first tap reaches it. The topics further down follow later.
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (step < 2) { withFrameNanos { }; step++ } }
    Column(Modifier.fillMaxSize()) {
        if (!open) RootHeader("Search") { AccountButton(app) }
        Row(Modifier.fillMaxWidth().padding(start = if (open) 4.dp else Gutter, end = Gutter, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (open) IconButton(Icon.Back, "Leave search", action = ::leave)
            Field(search.query, search.kind.hint, Modifier.weight(1f), auto = search.eager, settled = { search.eager = false }, limit = 90,
                submit = { keys.clearFocus(true); search.submit() }, focused = { if (it) search.focused = true }, covered = app.covered, update = search::type)
        }
        when {
            // What was found says as much as what was looked for. Both come back with the proof.
            search.asked.isNotEmpty() && app.covered -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Waiting(app, "/search") { PersonBones() } }
            search.asked.isNotEmpty() -> Results(app)
            open -> Typing(app) { keys.clearFocus(true) }
            else -> {
              val at = rememberLazyListState()
              val built by paced(at, step > 1, 2)
              LazyColumn(Modifier.weight(1f), at, contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = 24.dp)) {
                item { Title("Browse all", Modifier.padding(top = 10.dp, bottom = 2.dp), 18) }
                itemsIndexed(topicPairs.take(built - 1), contentType = { _, _ -> "pair" }) { line, pair ->
                    Box(Modifier.padding(top = 10.dp)) { CategoryPair(line, pair) { search.submit(it, if (it == "Podcasts") SearchKind.Shows else SearchKind.All) } }
                }
                if (built > topicPairs.size) item {
                    Column(Modifier.padding(top = 20.dp)) {
                        MenuRow("Concerts near you", icon = Icon.Calendar, chevron = true) { app.open("/concerts", "Concerts") }
                    }
                }
              }
            }
        }
    }
}

@Composable private fun ColumnScope.Typing(app: App, done: () -> Unit) {
    val search = app.search
    // What was looked for says something about the person, so it waits for the proof like their lists.
    val hidden = app.covered
    val recent = if (hidden) emptyList() else search.recent
    val opened = if (hidden) emptyList() else search.opened
    LazyColumn(Modifier.weight(1f)) {
        if (recent.isNotEmpty() || opened.isNotEmpty()) item("title") { SectionTitle("Recent searches", action = "Clear") { app.forgetSearches() } }
        items(opened, key = { "opened:" + it.path }, contentType = { "opened" }) { item ->
            ItemRow(app, item, null, glide(), note = listOf(named(if (item.book) "book" else item.kind), item.creator).filter { it.isNotBlank() }.distinct().joinToString(" · ")) {
                IconButton(Icon.Close, "Remove ${item.title}", tint = colors.muted, size = 18.dp) { search.drop(item) }
            }
        }
        // Anything can be searched for, also a word that names another row.
        items(recent, key = { "recent:$it" }, contentType = { "recent" }) { term ->
            MenuRow(term, glide(), Icon.Clock, trailing = {
                IconButton(Icon.Close, "Remove $term", tint = colors.muted, size = 18.dp) { search.forget(term) }
            }) { done(); search.submit(term) }
        }
        if (search.query.isNotEmpty()) { if (app.site.anonymous) item("suggest") {
            SwitchRow("Suggest while I type", search.suggest, "Sends each pause in your typing to Spotify.") { on ->
                if (!on) search.suggest = false
                else app.over.ask("Suggest while you type?", "Spotify receives what you’ve typed each time you pause, before you press Search.", "Turn on") { if (app.site.anonymous) search.suggest = true }
            }
        } } else if (recent.isEmpty() && opened.isEmpty()) item("none") {
            Empty("Find what you love", "Search for songs, artists, podcasts, books and people. What you look for stays here until the applet closes.", Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState()), "podcast")
        }
    }
}

internal fun App.forgetSearches(done: () -> Unit = {}) = over.ask("Clear recent searches?", "This can’t be undone.", "Clear") {
    search.forget()
    done()
    over.say("Recent searches cleared")
}

@Composable private fun ColumnScope.Results(app: App) {
    val search = app.search
    val kinds = SearchKind.entries
    // With nothing to narrow down there are no tabs, unless one of them is what left the page empty.
    if (search.kind != SearchKind.All || !(search.none || search.failed)) Tabs(kinds.map { it.label }, search.kind.label) { label -> search.choose(kinds.first { it.label == label }) }
    LazyColumn(Modifier.weight(1f), state = search.scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
        val hits = search.hits
        when {
            app.site.offline && hits.isEmpty() -> {
                val kept = app.site.kept.filter { it.title.contains(search.asked, true) || it.creator.contains(search.asked, true) }.distinctBy { it.path }.take(20)
                if (kept.isEmpty()) item("absent") {
                    Empty("Nothing here matches “${search.asked}”", "Only what was loaded before you went offline can be searched now.", action = "Try again") { app.site.reload() }
                } else {
                    item("kept") { SectionTitle("Loaded on this phone") }
                    items(app, kept, "List", null)
                }
            }
            search.loading && hits.isEmpty() -> item("wait") { PersonBones() }
            search.failed && (search.missed || search.checking) -> item("missed") {
                Column(Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) {
                    Empty("Search didn’t load", if (search.checking) "Reading the results you opened on Spotify…"
                        else "The applet couldn’t read the results on Spotify’s page. You can use them there.",
                        action = if (search.repeated) "" else "Search again", second = "Search on Spotify",
                        other = { app.host.website(PlayerPage.Search(search.asked, search.kind), "Search") }) { search.retry() }
                    if (search.available.isNotEmpty()) Text("Spotify shows these there: " + search.available.joinToString { it.label } + ".",
                        Modifier.padding(horizontal = 28.dp), small())
                }
            }
            search.failed -> item("failed") {
                Column(Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) {
                    if (search.halted) Empty("Search stopped", "It ended before Spotify answered. Your words are still here.", action = "Search again") { search.retry() }
                    else if (search.repeated) Empty("Search didn’t finish", "Spotify’s results couldn’t be read. You can use them on its own page.",
                        action = "Search on Spotify") { app.host.website(PlayerPage.Search(search.asked, search.kind), "Search") }
                    else Empty("Search didn’t finish", "Spotify’s results couldn’t be read.", action = "Search again", second = "Search on Spotify",
                        other = { app.host.website(PlayerPage.Search(search.asked, search.kind), "Search") }) { search.retry() }
                }
            }
            search.none -> item("none") {
                Column(Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState()), Arrangement.Center) {
                    Empty("Nothing for “${search.asked}”", "Check the spelling, or use fewer or different words.", art = "book")
                }
            }
            search.kind == SearchKind.Albums || search.kind == SearchKind.Playlists -> items(app, hits.map { it.item() }, "Grid", null)
            search.kind != SearchKind.All -> items(app, hits.map { it.item() }, "List", null)
            hits.isEmpty() -> Unit
            else -> {
                item("top") { hits.first().item().let { key(it.path) { TopResult(app, it) } } }
                for ((group, rows) in hits.drop(1).groupBy { it.group }) {
                    item("title:$group") { SectionTitle(group, action = "See all", open = kindOf(group)?.let { { search.choose(it) } }) }
                    items(rows.distinctBy { it.path }.take(5), key = { "hit:$group${it.path}" }, contentType = { "row" }) { ItemRow(app, it.item(), null) }
                }
            }
        }
    }
}

/** Three lines beside a round picture, the shape of a result that is still on its way. */
@Composable private fun PersonBones() = Column(Modifier.fillMaxWidth().shimmer().semantics(true) { contentDescription = "Searching" }) {
    repeat(6) { row ->
        Row(Modifier.fillMaxWidth().hairline(colors.hairline).padding(horizontal = Gutter, vertical = 13.dp)) {
            Bone(Modifier.size(40.dp), true)
            Column(Modifier.weight(1f).padding(start = 12.dp), Arrangement.spacedBy(9.dp)) {
                for (share in lengths[row % lengths.size]) Bone(Modifier.fillMaxWidth(share).height(11.dp))
            }
        }
    }
}

private val lengths = listOf(listOf(.5f, .88f, .62f), listOf(.37f, .77f, .68f), listOf(.59f, .92f, .38f))

private fun kindOf(group: String) = when (group) {
    "Songs" -> SearchKind.Songs; "Artists" -> SearchKind.Artists; "Albums" -> SearchKind.Albums
    "Playlists" -> SearchKind.Playlists; "Shows" -> SearchKind.Shows; "Books" -> SearchKind.Books
    "Episodes" -> SearchKind.Episodes; "Profiles" -> SearchKind.Profiles; else -> null
}

@Composable private fun TopResult(app: App, item: Item) {
    Column(Modifier.padding(horizontal = Gutter)) {
        Title("Top result", Modifier.padding(top = 14.dp, bottom = 10.dp), 18)
        Row(Modifier.fillMaxWidth().touched(app, item, "top").press("Open", sink = true, long = { app.menu(item) }) { app.open(item) }.background(colors.tile, colors.shape).padding(12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Cover(item.art, 84.dp, Modifier.morphFrom(app, item, "top"), name = item.title, round = item.person)
            Column(Modifier.weight(1f)) {
                Label(named(item.kind), color = colors.red)
                Title(item.title, Modifier.padding(top = 4.dp), 18)
                if (item.creator.isNotBlank() && item.creator != named(item.kind)) Text(item.creator, style = small(), maxLines = 1)
            }
            if (item.kind == "track") Glyph(Icon.Play, colors.accent)
        }
    }
}
