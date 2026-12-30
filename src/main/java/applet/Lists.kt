package applet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val SITE_ORDER = "Spotify’s order"
/** Every way to show a list, by its saved name, with what it is called and drawn as. */
internal val layouts = mapOf("Compact" to ("Compact list" to Icon.Numbers), "List" to ("List" to Icon.List),
    "Small grid" to ("Small grid" to Icon.Grid), "Grid" to ("Large grid" to Icon.LargeGrid))

internal fun orders(rows: List<Item>) = listOfNotNull(SITE_ORDER, "Alphabetical",
    "Creator".takeIf { rows.any { it.creator.isNotBlank() } },
    "Album".takeIf { rows.any { it.album.isNotBlank() } },
    LATEST.takeIf { rows.any { it.date.isNotBlank() } },
    "Length".takeIf { rows.any { it.duration.isNotBlank() } },
    NEWEST.takeIf { rows.any { it.year > 0 } })

internal const val NEWEST = "Newest first"
/** By the date in the row. Spotify's page doesn't say whether that is when it was added or when it came out. */
internal const val LATEST = "Latest date"

/** The year an artist's release came out, when Spotify names it. */
private val Item.year get() = Regex("""\b(19|20)\d\d\b""").find(release)?.value?.toInt() ?: 0

private fun Item.group() = when {
    !chapter || progress.isBlank() -> ""
    progress == "Completed" || progress == "100%" -> "Finished"
    progress == "0%" -> "Not started"
    else -> "In progress"
}

/** The filters this list can use, named as they read on a chip. */
internal const val MUSIC = "Music"
internal const val SPOKEN = "Podcasts & shows"
private val Item.spoken get() = kind == "show" || kind == "episode"

internal fun kinds(rows: List<Item>): List<String> {
    if (rows.any { it.chapter }) return rows.map { it.group() }.filter { it.isNotEmpty() }.distinct()
    val names = rows.map { plural(it.kind, it.book) }.distinct()
    return (if (names.size > 1) names else emptyList()) +
        listOfNotNull("Collaborators".takeIf { rows.any { it.kind == "user" && it.creator == "Collaborator" } })
}

internal fun plural(kind: String, book: Boolean = false) = when {
    book -> "Audiobooks"
    kind == "show" -> "Podcasts"
    kind == "track" -> "Songs"
    kind == "user" -> "Profiles"
    kind == "collection" -> "Playlists"
    else -> named(kind) + "s"
}

internal fun arrange(rows: List<Item>, view: ListView): List<Item> {
    val term = view.term.trim()
    val kept = rows.filter {
        val kind = view.kind
        (kind.isEmpty() || (kind == MUSIC && !it.spoken) || (kind == SPOKEN && it.spoken) || plural(it.kind, it.book) == kind || it.group() == kind ||
            (kind == "Collaborators" && it.kind == "user" && it.creator == "Collaborator")) &&
            (view.mine.isEmpty() || it.owned == (view.mine == "By you")) &&
            (view.place.isBlank() || it.venue.contains(view.place.trim(), true)) &&
            (view.date.isEmpty() || it.date == view.date) &&
            (term.isEmpty() || it.title.contains(term, true) || it.creator.contains(term, true) || it.album.contains(term, true))
    }
    return when (view.order) {
        "Alphabetical" -> kept.sortedBy { it.title.lowercase() }
        "Creator" -> kept.sortedBy { it.creator.lowercase() }
        "Album" -> kept.sortedBy { it.album.lowercase() }
        LATEST -> kept.sortedByDescending { it.date }
        "Length" -> kept.sortedBy { it.length }
        NEWEST -> kept.sortedByDescending { it.year }
        else -> kept
    }
}

/** A list may hold the same song twice, so each row's key also counts its copies. */
internal fun keyed(rows: List<Item>): List<Pair<String, Item>> {
    val seen = HashMap<String, Int>()
    return rows.map { item ->
        val name = item.path.ifEmpty { item.title }
        val copy = seen.merge(name, 1, Int::plus)
        "$name#$copy" to item
    }
}

/** For a shelf inside a page: its first cards are built in the pauses before it scrolls into view, not in the frame that shows it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun rail(): LazyListState = rememberLazyListState(prefetchStrategy = remember { LazyListPrefetchStrategy(4) })

/**
 * How many blocks of a page are built so far. The first frame gets [first] and each one after it [step] more, so no
 * single frame has to build the whole page. One that comes back scrolled gets everything at once and stands where it was.
 */
@Composable internal fun paced(scroll: LazyListState, any: Boolean, first: Int = 1, step: Int = 1): State<Int> {
    val built = remember { mutableIntStateOf(if (scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0) first else Int.MAX_VALUE) }
    LaunchedEffect(any) {
        if (!any || built.intValue == Int.MAX_VALUE) return@LaunchedEffect
        repeat(6) { withFrameNanos { }; built.intValue += step }
        built.intValue = Int.MAX_VALUE
    }
    return built
}

/** Rows chosen for one change. */
internal class Picked {
    var on by mutableStateOf(false)
    var paths by mutableStateOf(emptyList<String>())
    fun toggle(path: String) { paths = if (path in paths) paths - path else if (paths.size < 20) paths + path else paths }
    fun clear() { on = false; paths = emptyList() }
}

/** One loaded row, wherever it appears. A tap plays or opens it, a long press or the dots open its menu. */
@Composable internal fun ItemRow(app: App, item: Item, from: String?, modifier: Modifier = Modifier, compact: Boolean = false,
    number: String? = null, note: String = item.note, cover: Boolean = number == null, picked: Picked? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val current = app.sounding(item.path) || item.current
    val choosing = picked?.on == true
    val spot = "row" + item.section
    MediaRow(item.title, note, modifier.touched(app, item, spot), travel = Modifier.morphFrom(app, item, spot), art = if (compact || !cover) null else item.art, round = item.person,
        number = number, explicit = item.explicit, current = current, playing = app.player.sounding,
        enabled = !item.unavailable, line = compact || item.kind != "track", saved = app.actions.saved(item.path) == true,
        progress = item.heard?.takeIf { it > 0f && it < 1f },
        lead = if (choosing) ({ Box(Modifier.size(50.dp), Alignment.Center) { CheckMark(item.path in picked.paths) } })
            else if (item.kind == "folder" && !compact) ({ Box(Modifier.padding(vertical = 11.dp)) { FolderTile(50.dp) } }) else null,
        trailing = trailing ?: if (item.duration.isEmpty()) null else ({ Text(item.duration, Modifier.padding(horizontal = 4.dp), mono()) }),
        menu = if (choosing || item.path.isEmpty()) null else ({ app.menu(item, from) }),
        open = if (item.path.isEmpty()) null else ({ if (choosing) picked.toggle(item.path) else app.open(item, from) }))
}

/** Folders have no cover of their own. */
@Composable private fun FolderTile(size: Dp, square: Modifier = Modifier.size(size)) = Box(square.background(colors.tile, colors.shape), Alignment.Center) {
    Glyph(Icon.Folder, colors.accent, size = minOf(size * .44f, 48.dp))
}

/** What a card says under its name. A playlist names whoever made it. */
private val Item.credit get() = release.ifBlank { creator }.ifBlank { named(kind) }.let {
    if (kind == "playlist" && it == creator && !it.startsWith("By ")) "By $it" else it
}

/** A cover with its name under it, for shelves and grids. */
@Composable internal fun Card(app: App, item: Item, size: Dp, modifier: Modifier = Modifier, note: Boolean = true) =
    Card(app, item, Modifier.size(size), size, modifier.width(size), note)

/** The same card where a grid gives it its width. [size] is about how wide that is. */
@Composable private fun Card(app: App, item: Item, square: Modifier, size: Dp, modifier: Modifier, note: Boolean) {
    val spot = "card" + item.section
    Column(modifier.touched(app, item, spot).press("Open", sink = true, long = { app.menu(item) }) { app.open(item) },
        horizontalAlignment = if (item.person) Alignment.CenterHorizontally else Alignment.Start) {
        if (item.kind == "folder") FolderTile(size, square) else Picture(item.art, Modifier.morphFrom(app, item, spot).then(square), item.title, item.person, large = size > 160.dp, side = size)
        Text(item.title, Modifier.padding(top = 8.dp), body(weight = FontWeight.Medium), maxLines = 2)
        if (note) Text(item.credit, style = small(), maxLines = 1)
    }
}

internal fun LazyListScope.items(app: App, rows: List<Item>, layout: String, from: String?, picked: Picked? = null, dated: Boolean = false, note: (Item) -> String = Item::note) {
    if (layout == "Grid" || layout == "Small grid") {
        val columns = if (layout == "Grid") 2 else 3
        items(keyed(rows).chunked(columns), key = { it.first().first }, contentType = { "grid" }) { group ->
            val side = (with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - Gutter * 2 - 12.dp * (columns - 1)) / columns
            Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
                // A press belongs to the card it began on, and ends when another one takes that place.
                for ((name, item) in group) key(name) { Card(app, item, Modifier.fillMaxWidth().aspectRatio(1f), side, Modifier.weight(1f), columns == 2) }
                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    } else items(keyed(rows), key = { it.first }, contentType = { "row" }) { (_, item) ->
        val words = if (dated) listOf(note(item), shortDate(item.date)).filter { it.isNotBlank() }.joinToString(" · ") else note(item)
        ItemRow(app, item, from, glide(), layout == "Compact", note = words, picked = picked)
    }
}

/** Lists that are empty for a new listener. Spotify draws no row in them, so the words allow for both causes. */
private val unfilled = mapOf(
    "/collection/tracks" to Triple("No songs to show yet", "Songs you like are kept here.", "Find songs to like"),
    "/collection/episodes" to Triple("No episodes to show yet", "Episodes you save are kept here.", "Find podcasts"),
    "/recently-played" to Triple("Nothing played to show yet", "What you play turns up here.", "Find something to play"),
    "/content-feed" to Triple("Nothing new to show", "New music and episodes from people you follow turn up here.", "Find someone to follow"),
    "/queue" to Triple("Your queue looks empty", "Add songs from their menu, or start a playlist.", "Find something to play"),
)

/** Addresses where Spotify's phone layout shows only an offer for its app. */
private val upsold = setOf("/collection", "/queue", "/recently-played", "/settings")

/** What stands where a list should be: still loading, blocked by playback, or not readable. */
@Composable internal fun Waiting(app: App, path: String, whole: Modifier = Modifier, bones: @Composable () -> Unit = { RowBones() }) {
    val page = app.site.page(path)
    when {
        app.site.waking -> Unit
        app.site.offline -> if (app.site.awaited == path) Empty("Waiting for a connection", "You’re offline. This loads as soon as you’re connected again.", whole, "sleep")
            else Empty("You’re offline", "This loads when you’re connected again.", whole, "sleep", action = "Try again") { app.site.want(path, true) }
        app.site.account == Account.Checking && app.site.unsure -> Empty("Spotify hasn’t said who’s signed in", "Your lists stay hidden until it does. Its page may be waiting for an answer from you.",
            action = "Try again", second = "Open Spotify", other = { app.host.website() }) { app.site.reload() }
        app.site.shut -> Empty("Your lists are closed for now", "Spotify closed its page with your lists once Android’s audio question was answered. " +
            "What’s playing keeps going. Restarting the applet opens your lists again and stops the music.",
            action = "Restart", second = "Open Spotify", other = { if (path in upsold) app.host.website() else app.visit(path) }) { app.host.restart() }
        page.stuck && path == "/collection" -> Column {
            Empty("Start your library", "Spotify showed no rows here. Save music, follow a podcast, or make your first playlist.", art = "chill",
                action = "Make a playlist", second = "Find a podcast", other = { app.podcasts() }) { app.newPlaylist() }
            Link("Try again", Modifier.padding(horizontal = 28.dp)) { app.site.want(path, true) }
        }
        page.stuck && path in unfilled -> unfilled.getValue(path).let { (title, note, action) ->
            Empty(title, "Spotify showed no rows here. $note", art = "chill", action = action, second = "Try again", other = { app.site.want(path, true) }) { if (path == "/collection/episodes") app.podcasts() else app.choose(Tab.Search) }
        }
        page.stuck && path.startsWith("/playlist/") -> Empty("This playlist didn’t load", "It may be private or gone, or Spotify’s page may have changed. What’s playing keeps going.",
            action = "Try again", second = "See it on Spotify", other = { app.visit(path) }) { app.site.want(path, true) }
        page.stuck || app.site.broken -> Empty(if (path == "/") "Home didn’t load" else "This didn’t load", if (path == "/" && app.site.homeless) "Spotify doesn’t seem to have made your Home. Search and your library may still work." else
            "Spotify opened the page, but the applet found no list it can read. What’s playing keeps going.", whole, "peaks",
            action = "Try again", second = "See it on Spotify", other = { app.visit(path) }) { app.site.reload(); app.site.want(path, false) }
        app.catalog.resting -> Column {
            Text("Your lists open again when the first song has started.", Modifier.padding(horizontal = Gutter, vertical = 12.dp), small())
            bones()
        }
        else -> bones()
    }
}

/** The order, layout and filter controls above a list. */
@Composable internal fun SortBar(app: App, rows: List<Item>, view: ListView, grids: Boolean = true,
    layout: String = view.layout, choose: (String) -> Unit = { view.layout = it }) {
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip(view.order.ifEmpty { SITE_ORDER }, false, icon = Icon.Sort, trailing = Icon.Down) {
            app.over.pick("Sort by", orders(rows), view.order.ifEmpty { SITE_ORDER }) { view.order = it; view.scroll.requestScrollToItem(0) }
        }
        Spacer(Modifier.weight(1f))
        if (grids) layouts.getValue(layout).let { (name, icon) -> IconButton(icon, "Show as: $name", size = 22.dp) { app.over.showAs(layout, choose) } }
    }
}

internal fun Overlay.showAs(chosen: String, choose: (String) -> Unit) = open("Show as") {
    for ((value, shown) in layouts) MenuRow(shown.first, Modifier.semantics(true) { selected = value == chosen; role = Role.RadioButton }, shown.second,
        trailing = if (value == chosen) ({ Glyph(Icon.Check, colors.accent) }) else null) { choose(value); close() }
}

/** Only the rows Spotify has drawn are here. The rest of a long list is on its page. */
@Composable internal fun ListFoot(app: App, path: String, count: Int, noun: String = "loaded") {
    Column(Modifier.fillMaxWidth().padding(Gutter)) {
        Text("$count $noun", style = mono())
        Link("See the full list on Spotify") { app.visit(path) }
    }
}
