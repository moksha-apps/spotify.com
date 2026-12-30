package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Loads a place when it is shown, and again if leaving cut it short. */
@Composable internal fun Loads(app: App, place: Place) {
    LaunchedEffect(place, place.filled, place.loading) { if (!place.filled && !place.loading) app.catalog.show(place) }
}

@Composable internal fun Failed(app: App, place: Place, title: String) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.Center) {
    Empty(title, place.reason.ifEmpty { "What’s playing keeps going." }, art = "peaks",
        action = "Try again", second = "See it on Spotify", other = { app.visit(place.path) }) { app.catalog.show(place, again = true) }
    if (place.alternate) Box(Modifier.padding(horizontal = 28.dp)) {
        Link("Try Spotify’s other layout") { place.desktop = true; app.catalog.show(place, again = true) }
    }
}

@Composable internal fun SaveButton(app: App, path: String, title: String, tint: Color = colors.ink, menu: () -> Unit = {}) {
    val saved = app.actions.saved(path)
    val kept = app.actions.kept(path)
    if (saved != null) SaveMark(saved, if (kept) "$title is in your lists" else if (saved) "Remove $title from your library" else "Save $title",
        tint, colors.accent, 24.dp, true) { if (kept) menu() else app.actions.toggle(path, saved) }
}

@Composable internal fun FollowButton(app: App, path: String) {
    val following = app.actions.saved(path) ?: return
    Button(if (following) "Following" else "Follow", look = Look.Outline, height = 44.dp) { app.actions.toggle(path, following) }
}

@Composable internal fun AlbumScreen(app: App, place: Place) {
    Loads(app, place)
    val album = place.album
    val state = place.view
    val scroll = place.scroll
    var eager by remember { mutableStateOf(false) }
    fun find(on: Boolean) { state.find(on); eager = on }
    BackHandler(state.finding) { find(false) }
    Column(Modifier.fillMaxSize()) {
        ScrollHeader(scroll, place.title, { app.back() }) {
            if (album != null) IconButton(Icon.Search, "Find in this album", chosen = state.finding) { find(!state.finding) }
        }
        if (state.finding) Field(state.query, "Song or artist", Modifier.padding(horizontal = Gutter, vertical = 8.dp), auto = eager, settled = { eager = false }, covered = app.covered) { state.query = it }
        if (place.failed && album == null) return@Column Failed(app, place, "This album didn’t load")
        val ordered = remember(album?.tracks, state.order) {
            val rows = album?.tracks.orEmpty().withIndex().toList()
            when (state.order) {
                "Title" -> rows.sortedBy { it.value.name.lowercase() }
                "Artist" -> rows.sortedBy { it.value.artists.lowercase() }
                "Length" -> rows.sortedBy { row -> row.value.duration.ifEmpty { null }?.split(":")?.fold(0) { sum, x -> sum * 60 + (x.toIntOrNull() ?: 0) } ?: Int.MAX_VALUE }
                else -> rows
            }
        }
        // While the account isn't proven the songs that matched would tell what was typed.
        val query = if (app.covered) "" else state.query
        val matches = remember(ordered, query) {
            val term = query.trim()
            ordered.filter { (_, track) -> track.name.contains(term, true) || track.artists.contains(term, true) }
        }
        val selected = remember(ordered, matches, app.site.track, album?.clipped) {
            albumSelection(ordered, matches, app.site.track, album?.clipped == true) { it.id }
        }
        LazyColumn(Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Column {
                    val artist = album?.tracks?.firstOrNull()?.credits?.firstOrNull { it.name == album.artist }
                    val art = album?.art?.ifBlank { null } ?: place.art
                    CollectionHead(place.title.ifEmpty { "Album" }, album?.artist ?: place.byline,
                        album?.let { if (it.clipped) "First ${it.tracks.size} songs" else listOfNotNull(songs(it.tracks.size), it.tracks.total()).joinToString(" · ") }.orEmpty(), art, "Album", place.path,
                        cover = if (art.isEmpty()) null else ({ app.cover = Triple(art, place.title, album?.artist ?: place.byline) }),
                        open = artist?.let { { app.open("/artist/" + it.id, it.name) } })
                    Tools(Modifier.padding(start = 4.dp), {
                        SaveButton(app, place.path, place.title)
                        ShareButton("album", place.id, place.title)
                        IconButton(Icon.More, "More for ${place.title}") {
                            app.menu(Item(place.title, "album", place.path, art = art, creator = album?.artist ?: place.byline))
                        }
                    }) {
                        val playing = selected != null && app.player.sounding
                        PlayButton(playing, if (playing) "Pause" else "Play ${place.title}", waiting = app.loading(place.path)) {
                            if (playing) app.player.pause() else app.play(place.path)
                        }
                    }
                }
            }
            if (album == null) { item("wait") { RowBones(8, 0.dp) }; return@LazyColumn }
            item("tools") {
                Row(Modifier.padding(horizontal = Gutter), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val options = listOfNotNull("Track order", "Title", "Artist", "Length".takeIf { album.tracks.any { it.duration.isNotBlank() } })
                    Chip(state.order, false, icon = Icon.Sort, trailing = Icon.Down) { app.over.pick("Sort by", options, state.order) { state.order = it } }
                    if (selected != null && (selected.clearFilter || selected.position > 8)) Link("Show what’s playing") {
                        if (selected.clearFilter) state.query = ""
                        // The cover and the sort chip are the first two items.
                        scroll.requestScrollToItem(2 + selected.position)
                    }
                }
            }
            items(matches, key = { (index, track) -> "$index-${track.id}" }, contentType = { "row" }) { (index, track) ->
                val path = "/track/" + track.id
                val item = Item(track.name, "track", path, art = album.art, creator = track.artists, duration = track.duration,
                    explicit = track.explicit, unavailable = track.unavailable)
                MediaRow(track.name, track.artists, glide(), art = null, number = track.number.ifBlank { (index + 1).toString() },
                    explicit = track.explicit, current = selected?.original == index, playing = app.player.sounding,
                    enabled = !track.unavailable, saved = app.actions.saved(path) == true,
                    trailing = { if (track.duration.isNotBlank()) Text(track.duration, style = mono()) },
                    menu = { app.menu(item, place.path, track.credits) }) { app.open(item, place.path) }
            }
            item("foot") {
                if (matches.isEmpty()) Empty("Nothing matches", "No loaded song fits this search.", action = "Clear search") { state.query = "" }
                else Column {
                    if (album.clipped) ListFoot(app, place.path, album.tracks.size, "songs loaded")
                    val names = album.artist.split(", ")
                    // The whole name first, since a band's own name can hold a comma.
                    val credits = album.tracks.flatMap { it.credits }.distinctBy { it.id }
                    for (by in credits.filter { it.name == album.artist }.ifEmpty { credits.filter { it.name in names } })
                        MenuRow("More by ${by.name}", Modifier.padding(top = 12.dp), Icon.Disc, chevron = true, line = false) { app.open("/artist/" + by.id, by.name) }
                }
            }
        }
    }
}

/** How long the whole list plays, or nothing when the length of any song is missing. */
private fun List<Track>.total(): String? {
    if (isEmpty() || any { !it.duration.matches(Regex("""\d+(:\d\d){1,2}""")) }) return null
    val minutes = (sumOf { seconds(it.duration) } + 30) / 60
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "${minutes.coerceAtLeast(1)} min"
}

internal fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"

@Composable internal fun ArtistScreen(app: App, place: Place) {
    Loads(app, place)
    val artist = place.artist
    val scroll = place.scroll
    val path = place.path
    // A picture appears only once Spotify's own page has shown one for this person.
    val art = place.art.ifBlank { app.site.page(path).rows?.firstOrNull()?.cover.orEmpty() }
    val listeners = artist?.listeners.orEmpty().let { if (it.isEmpty()) "" else "$it monthly listeners" }
    Column(Modifier.fillMaxSize()) {
        ScrollHeader(scroll, place.title, { app.back() }, always = art.isEmpty())
        if (place.failed && artist == null) return@Column Failed(app, place, "This artist didn’t load")
        LazyColumn(Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Column {
                    if (art.isNotEmpty()) Box(Modifier.fillMaxWidth().height(300.dp)) {
                        Picture(art, Modifier.fillMaxSize().drawWithCache {
                            val top = size.height * .45f
                            val shade = Brush.verticalGradient(listOf(Color(0x00231a1d), Color(0xe6231a1d)), top, size.height)
                            onDrawWithContent { drawContent(); drawRect(shade, Offset(0f, top)) }
                        }, name = place.title, large = true, shape = RectangleShape)
                        Column(Modifier.align(Alignment.BottomStart).padding(Gutter)) {
                            Text(place.title, style = TextStyle(Color.White, 34.sp, FontWeight.Bold, lineHeight = 40.sp), maxLines = 3)
                            if (listeners.isNotEmpty()) Text(listeners, Modifier.padding(top = 4.dp), small(Color(0xe6ffffff)))
                        }
                    } else Column(Modifier.padding(horizontal = Gutter, vertical = 12.dp)) {
                        Label("Artist", color = colors.red)
                        Text(place.title, Modifier.padding(top = 4.dp), TextStyle(colors.ink, 34.sp, FontWeight.Bold, lineHeight = 40.sp))
                        if (listeners.isNotEmpty()) Text(listeners, Modifier.padding(top = 4.dp), small())
                    }
                    Tools(Modifier.padding(start = Gutter, top = 12.dp), {
                        FollowButton(app, path)
                        ShareButton("artist", place.id, place.title)
                        IconButton(Icon.More, "More for ${place.title}") { app.menu(Item(place.title, "artist", path, art = art)) }
                    }) {
                        PlayButton(false, "Play ${place.title}", waiting = app.loading(path)) { app.play(path) }
                    }
                }
            }
            if (artist == null) { item("wait") { RowBones(6) }; return@LazyColumn }
            if (artist.popular.isNotEmpty()) {
                item("popular") { SectionTitle("Popular") }
                itemsIndexed(if (place.songs) artist.popular else artist.popular.take(5), key = { _, track -> "p-" + track.id }, contentType = { _, _ -> "row" }) { index, track ->
                    val item = Item(track.title, "track", "/track/" + track.id, art = track.art, creator = place.title, explicit = track.explicit)
                    ItemRow(app, item, null, number = (index + 1).toString(), cover = track.art.isNotEmpty(),
                        note = if (track.plays.isEmpty() || !app.host.plays) item.note else track.plays + " plays")
                }
                if (artist.popular.size > 5) item("songs") {
                    Link(if (place.songs) "See fewer" else "See more", Modifier.padding(horizontal = Gutter)) { place.songs = !place.songs }
                }
            }
            if (artist.albums.isNotEmpty()) item("albums") {
                Column {
                    SectionTitle(RELEASES) { app.shelf(RELEASES, place) }
                    LazyRow(state = rail(), contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(artist.albums, key = { it.id }) { hit -> Card(app, hit.item(), 144.dp, note = hit.note.isNotEmpty()) }
                    }
                }
            }
            if (artist.bio.isNotBlank()) item("bio") {
                Column(Modifier.padding(horizontal = Gutter)) {
                    Title("About", Modifier.padding(top = 26.dp, bottom = 8.dp), 18)
                    More(artist.bio)
                }
            }
            if (artist.links.isNotEmpty()) item("links") { Column(Modifier.padding(top = 12.dp)) { OutsideRows(app, artist.links) } }
            shelf(app, APPEARS, artist.appearances) { app.shelf(APPEARS, place) }
            shelf(app, RELATED, artist.related) { app.shelf(RELATED, place) }
            if (artist.popular.isEmpty() && artist.albums.isEmpty()) item("none") {
                Empty("Nothing listed here", "Spotify’s page for this artist showed no songs or releases.", action = "See it on Spotify") { app.visit(path) }
            }
        }
    }
}

/** Links the page has to other sites, each with the address it goes to. */
@Composable internal fun OutsideRows(app: App, links: List<Outside>) {
    for (link in links) MenuRow(link.title.takeUnless { "://" in it } ?: link.host, icon = Icon.Globe, note = if ("://" in link.title) "" else link.host, trailing = { Glyph(Icon.Out, colors.muted, size = 16.dp) }) { app.host.outside(link) }
}

/** Where a shelf of an artist's page stands: the artist, then the name of the shelf. */
internal const val SHELF = "shelf/"
private const val APPEARS = "Appears on"
private const val RELATED = "Fans also like"
private const val RELEASES = "Discography"

/** One shelf of an artist's page as a page of its own. Back returns to the artist, where they were. */
@Composable internal fun ShelfPage(app: App, place: Place, above: Place) {
    val artist = above.artist ?: return
    val name = place.id
    if (name == RELEASES) return Releases(app, above, artist.albums)
    val items = remember(artist, name) { (if (name == RELATED) artist.related else artist.appearances).map { it.item() } }
    Column(Modifier.fillMaxSize()) {
        PageHeader(name, { app.back() }, above.title)
        LazyColumn(Modifier.weight(1f), state = place.scroll, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            items(app, items, if (name == RELATED) "Small grid" else "Grid", null)
        }
    }
}

/** Every loaded release. The order, layout and kind stay with the artist's page, so they are the same next time. */
@Composable private fun Releases(app: App, place: Place, albums: List<Hit>) {
    val look = place.look
    val sorts = remember(albums) { releases(albums) }
    val sort = place.release.takeIf { it in sorts }
    val rows = remember(albums) { albums.map { it.item() } }
    val shown = remember(albums, sort, look.order) { arrange(rows.filterIndexed { at, _ -> sort == null || releaseSort(albums[at]) == sort }, look) }
    Column(Modifier.fillMaxSize()) {
        PageHeader(place.title, { app.back() })
        if (sorts.size > 1) Tabs(listOf("All") + sorts, sort ?: "All") { place.release = if (it == "All") "" else it; look.scroll.requestScrollToItem(0) }
        SortBar(app, rows, look)
        LazyColumn(Modifier.weight(1f), state = look.scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(app, shown, look.layout, null) { it.release.ifBlank { it.note } }
            item("more") { Link("Full discography on Spotify", Modifier.padding(horizontal = Gutter)) { app.visit(place.path) } }
        }
    }
}

private fun LazyListScope.shelf(app: App, title: String, rows: List<Hit>, open: () -> Unit) {
    if (rows.isEmpty()) return
    item(title) {
        Column {
            SectionTitle(title, open = open.takeIf { rows.size > 2 })
            LazyRow(state = rail(), contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(rows, key = { it.id }) { Card(app, it.item(), if (it.type == "artist") 116.dp else 144.dp, note = false) }
            }
        }
    }
}

/** Spotify's cards name the kind of each release in their small print. One that doesn't is listed under All only. */
private fun releaseSort(hit: Hit): String? = hit.note.split(" · ").firstNotNullOfOrNull {
    when (it.trim().lowercase()) { "album" -> "Albums"; "single", "ep" -> "Singles and EPs"; "compilation" -> "Compilations"; else -> null }
}

private fun releases(rows: List<Hit>) = rows.mapNotNull(::releaseSort).toSet().let { found -> listOf("Albums", "Singles and EPs", "Compilations").filter { it in found } }

internal fun Hit.item() = Item(title, type, path, art = art, creator = byline, release = note)

/** Long text, cut to a few lines until asked for. */
@Composable internal fun More(text: String, lines: Int = 4) {
    var all by remember(text) { mutableStateOf(false) }
    Text(text, style = body(colors.muted), maxLines = if (all) Int.MAX_VALUE else lines)
    if (text.length > 180) Link(if (all) "Show less" else "Show more") { all = !all }
}
