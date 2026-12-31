package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val UNPLAYED = "Oldest first, unplayed"

/** A podcast, an audiobook or an author. Spotify uses one kind of page for all three. */
@Composable internal fun ShowScreen(app: App, place: Place) {
    Loads(app, place)
    val show = place.show
    val book = show?.book
    val view = app.site.view(place.path)
    val scroll = place.scroll
    val author = place.kind == "author"
    // A signed-in page also carries dates, lengths and how far each part was heard.
    val live = app.site.page(place.path).rows.orEmpty().filter { it.kind == "episode" || it.kind == "chapter" }
    BackHandler(view.searching, view::unseek)
    Column(Modifier.fillMaxSize()) {
        ScrollHeader(scroll, place.title, { app.back() }) {
            if (show != null) IconButton(Icon.Search, "Find in this list", chosen = view.searching) { if (view.searching) view.unseek() else view.seek() }
        }
        if (view.searching) Field(view.term, if (author) "Find a book" else if (place.book) "Find a chapter" else "Find an episode",
            Modifier.padding(horizontal = Gutter, vertical = 8.dp), auto = view.eager, settled = { view.eager = false }, covered = app.covered) { view.term = it }
        if (place.failed && show == null && live.isEmpty()) return@Column Failed(app, place, if (place.book) "This book didn’t load" else "This show didn’t load")
        // Spotify gives the full length only of episodes nobody has started. The choice is offered when that tells some apart.
        val fresh = remember(show) { show?.episodes.orEmpty().filter { it.duration.isNotEmpty() }.mapTo(HashSet()) { "/episode/" + it.id } }
        val known = app.member && !place.book && fresh.isNotEmpty() && fresh.size < show?.episodes.orEmpty().size
        LaunchedEffect(known, show) { if (show != null && !known && view.order == UNPLAYED) view.order = "Oldest first" }
        // While the account isn't proven the rows that matched would tell what was typed.
        val covered = app.covered
        val rows = remember(show, live, covered, view.term, view.kind, view.order) {
            // Rows that say what each episode is about are worth more than the plain ones of the same page.
            val told = show?.episodes?.any { it.summary.isNotEmpty() } == true
            val all = (if (told) emptyList() else live).ifEmpty {
                book?.rows?.map { Item(it.title, it.path.split('/')[1], it.path, section = if (author) "Audiobooks" else "", chapter = !author, art = place.art) }
                    ?: show?.episodes.orEmpty().map { Item(it.title, "episode", "/episode/" + it.id, art = place.art, creator = it.meta, byline = it.summary) }
            }
            arrange(all, if (covered) ListView().also { it.order = view.order } else view).let { if (view.order.startsWith("Oldest first")) it.reversed() else it }
                .let { if (view.order == UNPLAYED) it.filter { row -> row.path in fresh } else it }
        }
        LazyColumn(Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Column {
                    if (place.book && !author) Column(Modifier.fillMaxWidth().padding(Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(place.art, 190.dp, Modifier.morph(place.path), name = place.title, large = true)
                        Title(place.title.ifEmpty { "Audiobook" }, Modifier.padding(top = 16.dp))
                        for (credit in book?.authors.orEmpty()) Link(credit.title) { app.open(credit.path, credit.title) }
                    } else CollectionHead(place.title.ifEmpty { if (author) "Author" else "Podcast" }, show?.author.orEmpty().ifEmpty { place.byline }, "", place.art, if (author) "Author" else "Podcast", place.path)
                    val next = live.firstOrNull { val heard = it.heard; heard != null && heard > 0f && heard < 1f }
                    if (!author) Tools(Modifier.padding(start = if (place.book) 4.dp else Gutter), {
                        if (place.book) SaveButton(app, place.path, place.title) else FollowButton(app, place.path)
                        ShareButton("show", place.id, place.title)
                        IconButton(Icon.More, "More for ${place.title}") {
                            app.menu(Item(place.title, "show", place.path, art = place.art, section = if (place.book) "Audiobook" else ""))
                        }
                    }) {
                        if (next != null) Button(if (app.loading(next.path)) "Stop loading" else "Continue", icon = if (app.loading(next.path)) Icon.Close else Icon.Play) { app.play(place.path, next.path) }
                        else PlayButton(false, "Play ${place.title}", waiting = app.loading(place.path)) { app.play(place.path) }
                    }
                    if (next != null) Text("${next.title} · ${next.progress} heard", Modifier.padding(horizontal = Gutter, vertical = 4.dp), small())
                    if (!show?.rating.isNullOrBlank()) Row(Modifier.press("Rate this") { app.rate(place) }.heightIn(min = 48.dp).padding(horizontal = Gutter), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        Glyph(Icon.StarFull, colors.accent, size = 18.dp); Text(show.rating, style = small(colors.ink))
                    }
                    if (!show?.description.isNullOrBlank()) Column(Modifier.padding(horizontal = Gutter, vertical = 6.dp)) {
                        Text(show.description, style = body(colors.muted), maxLines = 3)
                        Link(if (author) "About this author" else if (place.book) "About this book" else "About this show") { app.about(show) }
                    } else show?.links?.let { OutsideRows(app, it) }
                    if (book?.sample?.isNotEmpty() == true) Column(Modifier.padding(horizontal = Gutter, vertical = 10.dp)
                        .fillMaxWidth().background(colors.tile, colors.shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text("Spotify lists a ${book.sample}. The full book may not be in your plan.", style = body())
                        Link("See the options on Spotify") { app.visit(place.path) }
                    }
                }
            }
            if (rows.isEmpty() && show == null) { item("wait") { RowBones(6) }; return@LazyColumn }
            item("tools") {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 8.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    Title(if (author) "Audiobooks" else if (place.book) "Chapters" else "Episodes", size = 18)
                    if (!author) Chip(view.order.ifEmpty { SITE_ORDER }, false, icon = Icon.Sort, trailing = Icon.Down) {
                        app.over.pick("Sort by", listOfNotNull(SITE_ORDER, "Oldest first", UNPLAYED.takeIf { known }, "Alphabetical"), view.order.ifEmpty { SITE_ORDER }) { view.order = it }
                    }
                }
            }
            val kinds = kinds(live)
            if (kinds.size > 1) item("kinds") {
                Choices(listOf("All") + kinds, view.kind.ifEmpty { "All" }, Gutter) { view.kind = if (it == "All" || it == view.kind) "" else it }
            }
            items(keyed(rows), key = { it.first }, contentType = { "row" }) { (_, row) ->
                // The page already names the show, so each episode says when it came out and how long it is.
                if (row.kind == "episode" && row.byline.isNotEmpty()) return@items EpisodeRow(app, row, place, glide())
                val item = if (row.kind != "episode") row else row.copy(creator = listOf(shortDate(row.date), row.duration).filter { it.isNotBlank() }.joinToString(" · "))
                ItemRow(app, item, place.path.takeIf { !author }, glide(), compact = place.book && !author,
                    trailing = if (item.kind != "episode") null else ({
                        IconButton(if (app.sounding(item.path)) Icon.Pause else Icon.Play, "Play ${item.title}", tint = colors.accent) { app.play(place.path, item.path) }
                    }))
            }
            item("foot") {
                if (rows.isEmpty()) Empty("Nothing matches", "Try another word, or see the full list on Spotify.", action = "See it on Spotify") { app.visit(place.path) }
                else Column {
                    if (show?.more == true) MoreEpisodes(app, place)
                    ListFoot(app, place.path, rows.size)
                }
            }
        }
    }
}

/** The whole description, and the sites it names. */
internal fun App.about(show: Show) = over.open("About") {
    Text(show.description, Modifier.padding(Gutter), body())
    OutsideRows(this@about, show.links)
}

/** An episode in its own podcast, with what it is about. The podcast's cover is already on the page. */
@Composable private fun EpisodeRow(app: App, item: Item, place: Place, modifier: Modifier) {
    val playing = app.player.now?.let { it.playing && it.title == item.title } == true
    Column(modifier.fillMaxWidth().hairline(colors.hairline).press("Open", sink = false, long = { app.menu(item, place.path) }) {
        app.open(item.path, item.title, item.art, place.title)
    }.padding(top = 14.dp, bottom = 4.dp)) {
        Column(Modifier.padding(horizontal = Gutter)) {
            Text(item.title, style = body(if (playing) colors.accent else colors.ink, FontWeight.Bold), maxLines = 3)
            Text(item.byline, Modifier.padding(top = 4.dp), small(), maxLines = 2)
            if (item.creator.isNotEmpty()) Text(item.creator, Modifier.padding(top = 6.dp), mono())
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ShareButton("episode", item.id, item.title)
            IconButton(Icon.More, "More for ${item.title}", tint = colors.muted) { app.menu(item, place.path) }
            Spacer(Modifier.weight(1f))
            IconButton(if (playing) Icon.Pause else Icon.Play, "${if (playing) "Pause" else "Play"} ${item.title}", tint = colors.accent) {
                if (playing) app.player.pause() else app.play(place.path, item.path)
            }
        }
    }
}

@Composable private fun MoreEpisodes(app: App, place: Place) {
    val scope = rememberCoroutineScope()
    var waiting by remember(place) { mutableStateOf(false) }
    var missed by remember(place) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp)) {
        Button("Load more episodes", Modifier.fillMaxWidth(), look = Look.Outline, busy = waiting) {
            if (!waiting) scope.launch {
                waiting = true
                try { missed = !app.catalog.more(place) } finally { waiting = false }
            }
        }
        if (missed) Note("Spotify didn’t add any episodes. Try again, or see the full list there.", Modifier.padding(top = 8.dp))
    }
}

@Composable internal fun EpisodeScreen(app: App, place: Place) {
    Loads(app, place)
    val notes = place.notes
    val term = if (app.covered) "" else place.term
    var tab by remember(place) { mutableStateOf("Description") }
    val playing = app.sounding(place.path) || (app.player.sounding && app.player.now?.title == place.title)
    Column(Modifier.fillMaxSize()) {
        ScrollHeader(place.scroll, place.title, { app.back() })
        if (place.failed && notes == null) return@Column Failed(app, place, "This episode didn’t load")
        LazyColumn(Modifier.weight(1f), state = place.scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Column(Modifier.padding(horizontal = Gutter)) {
                    Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Cover(place.art, 104.dp, Modifier.morph(place.path), name = place.title, large = true)
                        Column(Modifier.weight(1f)) {
                            Label("Episode", color = colors.red)
                            Title(place.title.ifEmpty { "Episode" }, Modifier.padding(vertical = 4.dp), 18)
                            if (place.byline.isNotEmpty()) Text(place.byline, style = small(colors.accent), maxLines = 1)
                            if (!notes?.meta.isNullOrEmpty()) Text(notes.meta, style = mono())
                        }
                    }
                    val more = { app.menu(Item(place.title, "episode", place.path, art = place.art, creator = place.byline)) }
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(if (playing) "Pause" else if (app.loading(place.path)) "Stop loading" else "Play",
                            icon = if (playing) Icon.Pause else if (app.loading(place.path)) Icon.Close else Icon.Play) {
                            if (playing) app.player.pause() else app.play(place.path)
                        }
                        SaveButton(app, place.path, place.title, menu = more)
                        ShareButton("episode", place.id, place.title)
                        IconButton(Icon.More, "More for ${place.title}") { more() }
                    }
                }
            }
            if (notes == null) { item("wait") { RowBones(4, 0.dp) }; return@LazyColumn }
            val tabs = listOfNotNull("Description", "Chapters".takeIf { notes.chapters.isNotEmpty() }, "Transcript")
            if (tabs.size > 1) item("tabs") { Tabs(tabs, tab) { tab = it } }
            when (tab) {
                "Description" -> item("text") {
                    Column(Modifier.padding(Gutter)) {
                        if (notes.summary.isBlank()) Note("Spotify shows no description for this episode.") else More(notes.summary, 12)
                    }
                }
                "Transcript" -> {
                    if (notes.transcript.isEmpty()) item("quiet") {
                        Column(Modifier.padding(horizontal = 28.dp, vertical = 36.dp)) {
                            Title("No transcript yet")
                            Note("Spotify’s page showed none for this episode. One may appear there once the episode is open and playing.", Modifier.padding(top = 8.dp))
                        }
                    } else {
                        item("find") { Field(term, "Find words in this transcript", Modifier.padding(horizontal = Gutter, vertical = 10.dp), covered = app.covered) { place.term = it } }
                        val found = notes.transcript.filter { it.label.contains(term.trim(), true) }
                        items(found, key = { "t-${it.seconds}" }) { cue -> MenuRow(cue.label, value = clock(cue.seconds)) { seek(app, place, cue, playing) } }
                        if (found.isEmpty()) item("silent") { Text("No loaded line has “${term.trim()}”.", Modifier.padding(Gutter), small()) }
                    }
                }
                else -> items(notes.chapters, key = { "c-${it.seconds}" }) { cue ->
                    val at = app.player.now?.takeIf { it.episode && it.item == place.id }?.at
                    val here = at != null && cue == notes.chapters.lastOrNull { it.seconds <= at }
                    MenuRow(cue.label, note = if (here) "You’re here" else "", value = clock(cue.seconds)) { seek(app, place, cue, playing) }
                }
            }
            item("foot") {
                Box(Modifier.padding(horizontal = Gutter, vertical = 8.dp)) { Link("See transcript and comments on Spotify") { app.visit(place.path) } }
            }
        }
    }
}

/** Moves the player when this episode is on it. Otherwise Spotify's page opens at that moment. */
private fun seek(app: App, place: Place, cue: Cue, playing: Boolean) {
    val now = app.player.now?.takeIf { it.episode && it.item == place.id }
    if (playing && now != null && app.player.can("Seek:${cue.seconds}")) app.player.send("Seek:${cue.seconds}", now)
    else app.over.ask("Open at ${clock(cue.seconds)}?", "Spotify’s own page opens at this moment. It stops what’s playing now.", "Open") {
        app.host.website(PlayerPage.Chapter(place.id, cue.seconds), place.title)
    }
}
