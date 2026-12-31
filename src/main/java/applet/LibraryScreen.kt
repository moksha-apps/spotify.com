package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Two lists every account has. Spotify draws no row for them until they hold something. */
private val standing = listOf(
    Item("Liked Songs", "collection", "/collection/tracks", creator = "Songs you liked"),
    Item("Your Episodes", "collection", "/collection/episodes", creator = "Episodes you saved"),
)

@Composable internal fun LibraryScreen(app: App) {
    val path = "/collection"
    val view = app.site.view(path)
    val rows = app.site.page(path).rows
    BackHandler(view.searching, view::unseek)
    Column(Modifier.fillMaxSize()) {
        if (view.searching) Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = Gutter, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icon.Back, "Leave search", action = view::unseek)
            Field(view.term, "Find in your library", Modifier.weight(1f), auto = view.eager, settled = { view.eager = false }, covered = app.covered) { view.term = it }
        } else RootHeader("Library") {
            if (app.member) {
                IconButton(Icon.Search, "Search your library", action = view::seek)
                IconButton(Icon.Plus, "Create") { app.create() }
            }
            AccountButton(app)
        }
        if (!app.member && app.site.account != Account.Checking) {
            Empty("Your library lives in your account", "Log in to see your playlists, albums, podcasts and Liked Songs here.",
                art = "chill", action = "Log in", second = "Look around first", other = { app.choose(Tab.Search) }) { app.host.login() }
            return@Column
        }
        val all = rows.orEmpty()
        val term = view.term.trim()
        val shown = remember(rows, term, view.kind, view.mine, view.order) {
            val kept = arrange(all, view)
            if (rows != null && view.kind.isEmpty() && term.isEmpty()) standing.filter { own -> all.none { it.path == own.path } } + kept else kept
        }
        // While searching, only the kinds that were found can narrow the list further.
        val offered = remember(all, term, view.searching) { if (term.isEmpty()) kinds(all) else kinds(arrange(all, ListView().also { it.term = term })) }
        // The controls keep their place while the list loads, so no row moves under a finger.
        if (rows != null) LibraryChips(offered, view) else if (!app.site.page(path).stuck && !app.site.waking) ToolBones()
        if (all.isNotEmpty() && !view.searching) SortBar(app, all, view, layout = app.host.layout) { app.host.layout = it }
        val built by paced(view.scroll, rows != null, 3, 2)
        LazyColumn(Modifier.weight(1f), state = view.scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            items(app, if (built < shown.size) shown.take(built) else shown, app.host.layout, null, note = ::describe)
            if (rows == null) item("wait") { Waiting(app, path) { RowBones(tall = true) } }
            else if (shown.isEmpty()) item("none") {
                val whole = Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState())
                if (term.isEmpty()) Empty("Nothing matches", "No loaded item fits this filter.", whole, action = "Clear filters") { view.kind = ""; view.mine = "" }
                else Empty("Not in your library", "Look for “$term” in all of Spotify instead.", whole, "book", "Search Spotify") {
                    app.choose(Tab.Search)
                    app.search.submit(term, SearchKind.All)
                }
            } else if (term.isEmpty() && built >= shown.size) item("foot") { ListFoot(app, path, all.size) }
        }
    }
}

/** A library mixes kinds, so each row names its own. */
private fun describe(item: Item): String {
    val kind = named(item.kind)
    return if (item.kind == "collection" || item.note.startsWith(kind)) item.note else "$kind · ${item.note}"
}

@Composable private fun LibraryChips(kinds: List<String>, view: ListView) {
    if (view.kind != "Playlists") {
        // A chosen filter stays in reach when the words typed since leave none of its kind.
        val names = if (view.kind.isEmpty() || view.kind in kinds) kinds else kinds + view.kind
        if (names.isNotEmpty()) Choices(names, view.kind, Gutter) {
            view.kind = if (view.kind == it) "" else it
            view.scroll.requestScrollToItem(0)
        }
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Chip(view.kind, true, trailing = Icon.Close) { view.kind = ""; view.mine = "" } }
        items(listOf("By you", "By others")) { who ->
            Chip(who, view.mine == who) { view.mine = if (view.mine == who) "" else who }
        }
    }
}
