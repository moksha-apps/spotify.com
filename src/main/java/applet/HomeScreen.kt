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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

private val filters = listOf("Music", "Podcasts", "Audiobooks")

private fun matches(item: Item, choice: String) = when (choice) {
    "Music" -> item.kind in setOf("track", "album", "artist", "playlist", "collection") && !item.book
    "Podcasts" -> item.kind in setOf("show", "episode") && !item.book
    "Audiobooks" -> item.book
    else -> true
}

/** The account button in a header. It carries the person's first letter when Spotify shows no picture. */
@Composable internal fun AccountButton(app: App) {
    if (app.site.account == Account.Guest || app.site.account == Account.Expired)
        Button("Log in", Modifier.padding(horizontal = 6.dp), Look.Outline, height = 40.dp) { app.host.login() }
    else IconButton(Icon.Person, "Your account", action = { accountSheet(app) })
}

@Composable internal fun HomeScreen(app: App) {
    val site = app.site
    val view = site.view("/")
    val rows = site.page("/").rows
    Column(Modifier.fillMaxSize()) {
        RootHeader(if (app.member) greeting() else "Spotify") {
            if (app.member) {
                IconButton(Icon.Bell, "What’s new") { app.open("/content-feed", "What’s new") }
                IconButton(Icon.Clock, "Recently played") { app.open("/recently-played", "Recently played") }
            }
            AccountButton(app)
        }
        val home = rows.orEmpty()
        val choices = remember(home) { filters.filter { choice -> home.any { matches(it, choice) } } }
        if (app.member && choices.size > 1) Choices(choices, view.kind, Gutter) {
            view.kind = if (it == view.kind) "" else it
            view.scroll.requestScrollToItem(0)
        }
        val shown = remember(home, view.kind) { home.filter { matches(it, view.kind) } }
        val quick = remember(shown) { shown.filter { it.section.equals("Quick access", true) || it.section == "Home" }.take(6) }
        val shelves = remember(shown) { val first = quick.toSet(); shown.filterNot { it in first }.groupBy { it.section }.map { (name, cards) -> name to keyed(cards) } }
        val built by paced(view.scroll, home.isNotEmpty())
        LazyColumn(Modifier.weight(1f), state = view.scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (home.isEmpty()) {
                if (!app.member && site.account != Account.Checking) item("explore") { Explore(app) }
                item("wait") {
                    if (app.member || site.account == Account.Checking) Waiting(app, "/", Modifier.fillParentMaxHeight().verticalScroll(rememberScrollState())) { Column { ShelfBones(); ShelfBones() } }
                    else Text("More from Spotify appears here as its page loads.", Modifier.padding(Gutter), small())
                }
            }
            if (quick.isNotEmpty()) item("quick") {
                Column(Modifier.padding(horizontal = Gutter, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
                    val across = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
                    // Two lines of title set the height, so neighbours match without being measured twice. Android
                    // enlarges big text less than small, and Text keeps line height in step with the letters.
                    val line = small().run { with(LocalDensity.current) { fontSize.toDp() } * (lineHeight.value / fontSize.value) }
                    val tall = maxOf(56.dp, line * 2 + 13.dp)
                    for (pair in keyed(quick).chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((name, item) in pair) key(name) { QuickPick(app, item, Modifier.weight(1f).heightIn(min = tall)) }
                        if (pair.size < across) Spacer(Modifier.weight(1f))
                    }
                }
            }
            for ((name, cards) in shelves.take(if (quick.isEmpty()) built else built - 1)) item("shelf-$name", "shelf") {
                Column {
                    SectionTitle(name.ifEmpty { "On Spotify" }) { app.open("/", name) }
                    LazyRow(state = rail(), contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(cards, key = { it.first }, contentType = { it.second.person }) { (_, item) -> Card(app, item, if (item.person) 120.dp else 144.dp) }
                    }
                }
            }
        }
    }
}

private fun greeting(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable private fun QuickPick(app: App, item: Item, modifier: Modifier) {
    Row(modifier.touched(app, item, "quick").press("Open", long = { app.menu(item) }) { app.open(item) }.background(colors.tile, colors.shape),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(item.art, 56.dp, Modifier.morphFrom(app, item, "quick"), name = item.title)
        Text(item.title, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp), small(colors.ink, FontWeight.Bold), maxLines = 2)
    }
}

@Composable private fun Explore(app: App) {
    Column(Modifier.padding(horizontal = Gutter)) {
        Title("Look around", Modifier.padding(top = 20.dp, bottom = 12.dp), 18)
        CategoryGrid(listOf("Music", "Podcasts", "Audiobooks", "New releases", "Focus", "Workout")) { topic ->
            app.choose(Tab.Search)
            app.search.submit(topic, if (topic == "Podcasts") SearchKind.Shows else SearchKind.All)
        }
    }
}

@Composable private fun CategoryGrid(names: List<String>, open: (String) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((line, pair) in names.chunked(2).withIndex()) CategoryPair(line, pair, open)
    }

@Composable internal fun CategoryPair(line: Int, pair: List<String>, open: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    pair.forEachIndexed { at, name -> CategoryTile(name, line * 2 + at, Modifier.weight(1f).height(88.dp)) { open(name) } }
    if (pair.size == 1) Spacer(Modifier.weight(1f))
}

/** One Home shelf in full. */
@Composable internal fun ShelfScreen(app: App, place: Place) {
    val rows = app.site.page("/").rows.orEmpty().filter { it.section == place.title }
    val unproven = app.member && app.site.owner == null
    Column(Modifier.fillMaxSize()) {
        // A shelf can be named after the person, so its name goes out of sight with their account.
        PageHeader(place.title.takeUnless { it.isEmpty() || unproven } ?: "On Spotify", { app.back() })
        LazyColumn(Modifier.weight(1f), state = place.scroll) {
            items(app, rows, "Grid", null)
            if (rows.isEmpty()) item {
                if (unproven) Empty("Checking your account", "This shelf comes back once Spotify confirms who is signed in.")
                else Empty("This shelf has changed", "Spotify replaced it. Go back to see what’s there now.")
            }
        }
    }
}
