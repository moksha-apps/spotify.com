package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun LibraryScreen(app: App) {
    val path = "/collection"
    val view = app.site.view(path)
    val rows = app.site.page(path).rows
    Column(Modifier.fillMaxSize()) {
        RootHeader("Library") {
            if (app.member) {
                IconButton(Icon.Search, "Search your library", chosen = view.searching) { view.searching = !view.searching; view.term = "" }
                IconButton(Icon.Plus, "Create") { app.create() }
            }
            AccountButton(app)
        }
        if (!app.member && app.site.account != Account.Checking) {
            Empty("Your library lives in your account", "Log in to see your playlists, albums, podcasts and Liked Songs here.",
                art = "chill", action = "Log in", second = "Look around first", other = { app.choose(Tab.Search) }) { app.host.login() }
            return@Column
        }
        if (view.searching) Field(view.term, "Find in your library", Modifier.padding(horizontal = Gutter, vertical = 8.dp)) { view.term = it }
        val all = rows.orEmpty()
        // The controls keep their place while the list loads, so no row moves under a finger.
        if (rows != null) LibraryChips(all, view) else if (!app.site.page(path).stuck) ToolBones()
        if (all.isNotEmpty()) SortBar(app, all, view, layout = app.host.layout) { app.host.layout = it }
        val shown = remember(all, view.term, view.kind, view.mine, view.order) { arrange(all, view) }
        LazyColumn(Modifier.weight(1f), state = view.scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (rows != null && view.kind.isEmpty() && view.term.isEmpty()) {
                if (all.none { it.path == "/collection/tracks" }) item("liked") { Saved("Liked Songs", "Songs you liked", Icon.Heart) { app.open("/collection/tracks", "Liked Songs") } }
                if (all.none { it.path == "/collection/episodes" }) item("episodes") { Saved("Your Episodes", "Episodes you saved", Icon.Podcast) { app.open("/collection/episodes", "Your Episodes") } }
            }
            items(app, shown, app.host.layout, null)
            if (rows == null) item("wait") { Waiting(app, path) }
            else if (shown.isEmpty()) item("none") {
                val term = view.term.trim()
                fun clear() { view.term = ""; view.kind = ""; view.mine = "" }
                if (term.isEmpty()) Empty("Nothing matches", "No loaded item fits this filter.", action = "Clear filters", act = ::clear)
                else Empty("Nothing for “$term”", "It isn’t among the library items Spotify has loaded.", action = "Search Spotify",
                    second = "Clear search", other = ::clear) { app.choose(Tab.Search); app.search.submit(term, SearchKind.All) }
            } else item("foot") { ListFoot(app, path, all.size) }
        }
    }
}

@Composable private fun LibraryChips(rows: List<Item>, view: ListView) {
    val kinds = kinds(rows)
    if (kinds.isEmpty()) return
    if (view.kind.isEmpty()) return Choices(kinds, "", Gutter) { view.kind = it; view.scroll.requestScrollToItem(0) }
    LazyRow(contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Chip(view.kind, true, trailing = Icon.Close) { view.kind = ""; view.mine = "" } }
        if (view.kind == "Playlists") items(listOf("By you", "By others")) { who ->
            Chip(who, view.mine == who) { view.mine = if (view.mine == who) "" else who }
        }
    }
}

@Composable private fun Saved(title: String, note: String, icon: Icon, open: () -> Unit) = MediaRow(title, note, lead = {
    Box(Modifier.padding(vertical = 5.dp).size(50.dp).background(colors.accent, colors.shape), Alignment.Center) { Glyph(icon, colors.onAccent) }
}, open = open)
