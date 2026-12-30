package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val openToGuests = setOf("genre", "concerts")
private val counted = Regex("([\\d.,]+) (songs?|episodes?)")

/** A playlist, saved songs, a profile, a folder or any other list Spotify has on a page of its own. */
@Composable internal fun ListScreen(app: App, place: Place) {
    val path = place.path
    val site = app.site
    val view = site.view(path)
    val page = site.page(path)
    val rows = page.rows
    // Without its proof the account's own names and covers stay out of sight too.
    val veiled = place.kind !in openToGuests && (if (app.member) site.owner == null else place.who != null)
    val first = rows?.firstOrNull()
    val title = first?.heading?.ifBlank { null } ?: page.name.ifBlank { null } ?:
        if (veiled && place.path !in shared) named(place.kind) else place.title.ifBlank { "On Spotify" }
    val person = place.kind == "user"
    val playable = place.kind in setOf("playlist", "collection")
    val picked = remember(path) { Picked() }
    val locked = !app.member && site.account != Account.Checking && place.kind !in openToGuests
    LaunchedEffect(site.lapsed) { if (site.lapsed) picked.clear() }
    if (picked.on) BackHandler(true, picked::clear)
    // A search inside a playlist has the screen to itself, with only the name above it.
    val seeking = playable && view.searching
    fun stopSeeking() { view.unseek(); view.scroll.requestScrollToItem(0) }
    if (view.searching) BackHandler(true, ::stopSeeking)
    Column(Modifier.fillMaxSize()) {
        val plain = !playable && !person
        ScrollHeader(view.scroll, if (picked.on) "${picked.paths.size} selected" else title,
            { if (picked.on) picked.clear() else if (seeking) stopSeeking() else app.back() }, always = picked.on || plain || seeking, cross = picked.on) {
            if (!rows.isNullOrEmpty() && !picked.on && !seeking) IconButton(Icon.Search, "Find in this list", chosen = view.searching) {
                if (view.searching) view.unseek() else view.seek()
                if (playable) { view.kind = ""; view.scroll.requestScrollToItem(0) }
            }
        }
        if (locked) return@Column Empty("Log in to open this", "Spotify shows this list to signed-in listeners.",
            action = "Log in", second = "See it on Spotify", other = { app.visit(path) }) { app.host.login() }
        if (view.searching) Field(view.term, "Name, artist or album", Modifier.padding(horizontal = Gutter, vertical = 8.dp), covered = veiled || app.covered,
            auto = view.eager, settled = { view.eager = false }) { view.term = it }
        val all = rows.orEmpty()
        val shown = remember(all, view.term, view.kind, view.order, view.place, view.date) { arrange(all, view) }
        LazyColumn(Modifier.weight(1f), state = view.scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (!plain && !seeking) item("head") { ListHead(app, place, title, if (veiled) "" else place.art, page.byline, first, all, picked, person, rows != null && all.isEmpty()) }
            if (place.kind == "folder" && !veiled && !picked.on && !seeking) item("folder") { FolderHead(app, place, title) }
            if (path == "/content-feed") item("intro") {
                Note("The latest from artists, podcasts and shows you follow.", Modifier.padding(horizontal = Gutter, vertical = 8.dp))
            }
            if (first != null && !seeking) item("tools") {
                Column {
                    if (first.kind == "concert") ConcertTools(app, all, view)
                    val kinds = remember(all) { if (path == "/content-feed") listOf(MUSIC, SPOKEN) else kinds(all) }
                    if (kinds.isNotEmpty()) Choices(listOf("All") + kinds, view.kind.ifEmpty { "All" }, Gutter) {
                        view.kind = if (it == "All" || it == view.kind) "" else it
                    }
                    if (first.kind != "concert") SortBar(app, all, view, grids = !playable)
                }
            }
            val now = shown.indexOfFirst { app.sounding(it.path) || it.current }
            if (now > 8 && playable && !seeking) item("now") {
                Box(Modifier.padding(horizontal = Gutter)) { Link("Show what’s playing") { view.scroll.requestScrollToItem(now + 2) } }
            }
            items(app, shown, if (playable) "List" else view.layout, path.takeIf { playable }, picked, dated = playable && view.order == LATEST)
            if (rows == null) item("wait") { Waiting(app, path) }
            else if (all.isEmpty()) item("bare") {
                if (path in shared) return@item if (path == "/collection/tracks")
                    Empty("Songs you like go here", "Open a song’s menu to like it.", art = "", action = "Find songs") { app.choose(Tab.Search) }
                else Empty("Save episodes for later", "Open an episode’s menu to save it.", art = "", action = "Find podcasts") { app.podcasts() }
                if (place.kind == "folder") return@item Empty("This folder is empty", "Move playlists here from their menu.", art = "sleep", action = "Make a playlist") { app.newPlaylist() }
                Empty("Nothing in here yet", "Find a song or an episode, open its menu and add it to this playlist.", art = "chill", action = "Find something to add",
                    second = "See it on Spotify", other = { app.visit(path) }) { app.choose(Tab.Search) }
            }
            else if (shown.isEmpty() && view.term.isNotBlank() && place.kind == "playlist" && app.owns(path)) item("absent") {
                Empty("Not in this playlist", "Look in all of Spotify and add it.", Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState()), "book", action = "Add songs") { app.prepare(Item(title, "playlist", path, art = place.art), ADD) }
            }
            else if (shown.isEmpty()) item("none") {
                Empty("Nothing matches", "No loaded item fits this search or filter.", action = "Clear filters") {
                    view.term = ""; view.kind = ""; view.place = ""; view.date = ""
                }
            } else item("foot") {
                // Spotify's own count can say "songs" only when every one of them is here to be looked through.
                val kind = first?.details.orEmpty().split(" · ").firstNotNullOfOrNull { counted.matchEntire(it) }
                    ?.takeIf { it.groupValues[1].filter(Char::isDigit).toIntOrNull() == all.size }?.groupValues?.get(2) ?: "loaded"
                ListFoot(app, path, shown.size, if (shown.size < all.size) "of ${all.size} $kind" else kind)
            }
        }
        if (picked.on) BatchBar(app, picked)
    }
}

/** How much a folder holds, in Spotify's own words from the library, and what can be done with it. */
@Composable private fun FolderHead(app: App, place: Place, title: String) {
    val row = app.site.page("/collection").rows.orEmpty().firstOrNull { it.path == place.path }
    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(listOf("Folder", row?.creator.orEmpty()).filter { it.isNotBlank() }.distinct().joinToString(" · "), Modifier.weight(1f), small())
        IconButton(Icon.Plus, "Make a playlist") { app.newPlaylist() }
        IconButton(Icon.More, "More for $title") { app.menu(row ?: Item(title, "folder", place.path)) }
    }
}

@Composable private fun ListHead(app: App, place: Place, title: String, known: String, maker: String, first: Item?, rows: List<Item>, picked: Picked, person: Boolean, bare: Boolean) {
    val art = first?.cover?.ifBlank { null } ?: known
    if (person) return Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 14.dp)) {
        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Cover(art, 92.dp, Modifier.morph(place.path), name = title, round = true)
            Column(Modifier.weight(1f)) {
                Label("Profile", color = colors.red)
                Title(title, Modifier.padding(top = 4.dp))
                if (!first?.details.isNullOrBlank()) Note(first.details)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val saved = app.actions.saved(place.path)
            if (saved != null) Button(if (saved) "Following" else "Follow", look = Look.Outline, height = 44.dp) { app.actions.toggle(place.path, saved) }
            if (place.path.count { it == '/' } == 2) {
                Button("Following", look = Look.Quiet, height = 44.dp) { app.open(place.path + "/following", "Following") }
                Button("Followers", look = Look.Quiet, height = 44.dp) { app.open(place.path + "/followers", "Followers") }
                Spacer(Modifier.weight(1f))
                ShareButton("user", place.id, title)
                if (app.site.profile.isNotEmpty()) IconButton(Icon.More, "More for $title") {
                    app.menu(Item(title, "user", place.path, art = art))
                }
            }
        }
    }
    val own = place.path in shared
    CollectionHead(title, (first?.byline ?: maker).ifEmpty { if (own && app.site.owner != null) app.account else "" },
        if (bare) (if (place.path == "/collection/episodes") "0 episodes" else "0 songs") else first?.details.orEmpty(), art, "Playlist", place.path,
        icon = when (place.path) { "/collection/tracks" -> Icon.Heart; "/collection/episodes" -> Icon.Podcast; else -> null })
    if (bare && own) return
    val saved = app.actions.saved(place.path)
    val self = Item(title, place.kind, place.path, art = art, creator = first?.byline.orEmpty())
    Tools(Modifier.padding(start = 4.dp), {
        if (saved != null) SaveMark(saved, if (saved) "Remove $title" else "Save $title", colors.ink, colors.accent, 24.dp, true) { app.actions.toggle(place.path, saved) }
        ShareButton(place.kind, place.id, title)
        if (app.owns(place.path)) IconButton(Icon.Pencil, "Edit details") { app.prepare(self, EDIT) }
        if (rows.isNotEmpty() && app.member) IconButton(Icon.Select, "Select several") { picked.on = true }
        if (place.kind == "playlist") IconButton(Icon.More, "More for $title") { app.menu(self) }
        if (place.path == "/collection/tracks" && app.member) IconButton(Icon.More, "More for $title") { app.likedMenu() }
    }) {
        if (rows.isNotEmpty()) {
            val playing = app.player.sounding && rows.any { app.sounding(it.path) }
            PlayButton(playing, if (playing) "Pause" else "Play $title", waiting = app.loading(place.path)) {
                if (playing) app.player.pause() else app.play(place.path)
            }
        }
    }
}

/** The top of a collection: its cover on the left, what it is and who made it beside it. */
@Composable internal fun CollectionHead(title: String, owner: String, details: String, art: String, eyebrow: String,
    path: String? = null, icon: Icon? = null, cover: (() -> Unit)? = null, open: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
        Box(if (cover == null) Modifier else Modifier.press("See the whole cover", action = cover)) {
            if (icon != null && art.isEmpty()) Box(Modifier.size(144.dp).background(colors.accent, colors.shape), Alignment.Center) {
                Glyph(icon, colors.onAccent, size = 56.dp)
            } else Cover(art, 144.dp, Modifier.morph(path), name = title, large = true)
        }
        Column(Modifier.weight(1f)) {
            Label(eyebrow, color = colors.red)
            Title(title, Modifier.padding(vertical = 6.dp))
            if (owner.isNotEmpty()) Box(if (open == null) Modifier else Modifier.press("Open", action = open).heightIn(min = 44.dp), Alignment.CenterStart) {
                Text(owner, style = body(colors.accent, FontWeight.Bold), maxLines = 2)
            }
            if (details.isNotEmpty()) Text(details, style = small(), maxLines = 3)
        }
    }
}

@Composable private fun ConcertTools(app: App, rows: List<Item>, view: ListView) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = Gutter), Arrangement.spacedBy(8.dp)) {
            Chip(view.place.ifEmpty { "Any place" }, view.place.isNotEmpty(), icon = Icon.Place) {
                app.over.open("City or venue") {
                    Column(Modifier.padding(Gutter), Arrangement.spacedBy(12.dp)) {
                        Field(view.place, "City or venue", submit = app.over::close) { view.place = it }
                        Button("Show concerts", Modifier.fillMaxWidth(), action = app.over::close)
                    }
                }
            }
            Chip(if (view.date.isEmpty()) "Any date" else shortDate(view.date), view.date.isNotEmpty(), icon = Icon.Calendar) {
                val dates = rows.map { it.date }.filter { it.isNotBlank() }.distinct().sorted()
                app.over.open("Date") {
                    RadioRow("Any date", view.date.isEmpty()) { view.date = ""; app.over.close() }
                    for (day in dates) RadioRow(shortDate(day), view.date == day) { view.date = day; app.over.close() }
                }
            }
        }
    }
}

/** The changes Spotify offers for every chosen row. */
@Composable private fun BatchBar(app: App, picked: Picked) {
    val actions = app.actions
    val (done, total) = actions.chosen
    Column(Modifier.fillMaxWidth().background(colors.bar).hairline(colors.hairline, top = true).padding(horizontal = Gutter, vertical = 8.dp)) {
        if (total > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$done of $total confirmed", Modifier.weight(1f), body())
            Button("Stop", look = Look.Quiet, height = 44.dp) { actions.stopBatch() }
        } else {
            val labels = batchLabels.filter { label -> picked.paths.isNotEmpty() && picked.paths.all { path -> actions.of(path).any { it.label == label } } }
            if (labels.isEmpty()) Text(if (picked.paths.isEmpty()) "Choose up to 20 rows." else "Spotify offers no change that fits all of these.",
                Modifier.heightIn(min = 44.dp).padding(vertical = 10.dp), small())
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(labels) { label -> Button(label, look = Look.Outline, height = 44.dp) {
                    if (picked.paths.all { path -> actions.of(path).any { it.label == label && it.on } }) actions.batch(label, picked.paths, picked::clear)
                    else actions.elsewhere(app.trail.path ?: "/collection", label, app.trail.top?.title ?: "Your Library", null)
                } }
            }
        }
    }
}
