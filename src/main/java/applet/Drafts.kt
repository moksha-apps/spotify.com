package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/** Screens where something is prepared before it is taken to Spotify. */
internal const val EDIT = "edit"
internal const val ADD = "add"
internal const val BLEND = "blend"

/**
 * What the person has prepared for one of their playlists. It stays in memory, belongs to the account it
 * was made under, and changes nothing until they carry it out on Spotify's own page.
 */
internal class Draft(val who: String, val path: String, val title: String, val art: String) {
    var name by mutableStateOf(title)
    var about by mutableStateOf("")
    val picks = mutableStateListOf<Item>()
}

/** Shows what is left to do on Spotify's page, with every prepared word ready to copy. */
internal fun App.handOff(title: String, steps: List<String>, path: String, place: String, copies: List<String> = emptyList()) {
    val who = site.owner ?: return over.say("Spotify is still checking your account. Try again.")
    over.open(title) {
        var copied by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = Gutter, vertical = 14.dp), Arrangement.spacedBy(14.dp)) {
            Note("Nothing has changed yet. Finish it on Spotify’s own page:")
            steps.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${index + 1}", Modifier.padding(top = 3.dp).widthIn(min = 14.dp), mono(colors.accent))
                    Text(step, Modifier.weight(1f), body())
                }
            }
        }
        for (text in copies) MenuRow(text, icon = Icon.Link, note = if (copied == text) "Copied" else "Tap to copy",
            trailing = if (copied == text) ({ Glyph(Icon.Check, colors.accent) }) else null) { if (clip(text)) copied = text }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            Button("Open Spotify", Modifier.fillMaxWidth(), icon = Icon.Out) {
                over.close()
                if (site.holder == who) visit(path, place) else over.say("The account changed, so nothing was opened")
            }
            Text("Opening it can pause what’s playing.", style = small())
        }
    }
}

/** Asks for one name, then passes it on. */
private fun App.name(title: String, was: String, note: String, action: String, limit: Int = 100, next: (String) -> Unit) = over.open(title) {
    var draft by remember { mutableStateOf(was) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val clean = draft.trim()
    val ready = clean.isNotEmpty() && clean != was
    fun go() { if (ready) next(clean) }
    Column(Modifier.padding(horizontal = Gutter, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
        Label("Name", color = colors.muted)
        Field(draft, "Name", icon = null, focus = focus, limit = limit, keyboard = ImeAction.Done, submit = ::go) { draft = it }
        Note(note)
        Button(action, Modifier.fillMaxWidth(), enabled = ready, action = ::go)
    }
}

internal fun App.newPlaylist(copy: Boolean = false) {
    if (!member) return needAccount("Log in to make a playlist", "Playlists and folders are kept in your Spotify library.")
    name(if (copy) "Copy into a new playlist" else "New playlist", "", "Spotify makes the playlist. This only prepares its name.", "Next") { name ->
        handOff("Make “$name”", listOfNotNull("Choose Create, then Playlist. Spotify makes the list at once.",
            "Open Name & details, put in the name and save.",
            "Open Liked Songs and add the songs you want to the new playlist.".takeIf { copy }), "/collection", "Your Library", listOf(name))
    }
}

/** A name Spotify offers to change: the person's own, or a playlist's. */
internal fun App.prepareName(option: Option) {
    if ("display" !in option.label) return prepare(Item(option.title, "playlist", option.path), EDIT)
    name("Change your name", option.title, "People see this name. It can differ from your username.", "Next", 30) { name ->
        handOff("Change your name", listOf("Choose your name at the top of your profile.", "Put in the new one and save."), option.path, option.title, listOf(name))
    }
}

internal fun App.newFolder() {
    if (!member) return needAccount("Log in to make a folder", "Playlists and folders are kept in your Spotify library.")
    name("New folder", "", "Folders keep playlists together. Only you see them.", "Next") { name ->
        handOff("Make “$name”", listOf("Choose Create, then Folder.", "Give the new folder its name."), "/collection", "Your Library", listOf(name))
    }
}

internal fun App.renameFolder(folder: Item) = name("Rename folder", folder.title, "Only you see folder names.", "Next") { name ->
    handOff("Rename “${folder.title}”", listOf("Find the folder in Your Library and open its menu.", "Rename it."), "/collection", "Your Library", listOf(name))
}

internal fun App.deleteFolder(folder: Item) = over.ask("Delete “${folder.title}”?", "The playlists inside go back to your library. You delete it on Spotify’s page, " +
    "from the folder’s own menu. Opening it can pause what’s playing.", "Open Spotify", danger = true, act = still { visit("/collection", "Your Library") })

internal fun App.deletePlaylist(list: Item) = over.ask("Delete “${list.title}”?", "You delete it on Spotify’s page, from the playlist’s own menu. Spotify’s account page " +
    "can bring it back for 90 days. Opening it can pause what’s playing.", "Open Spotify", danger = true, act = still { visit(list.path, list.title) })

internal fun App.block(person: Item) = over.ask("Block ${person.title}?", "They can’t see your profile or listening activity. You block them on Spotify’s page, " +
    "from the menu of their profile. Opening it can pause what’s playing.", "Open Spotify", danger = true, act = still { visit(person.path, person.title) })

/** Runs only while the account that was asked is still the one signed in. */
private fun App.still(act: () -> Unit): () -> Unit {
    val who = site.holder
    return { if (who != null && site.holder == who) act() else over.say("The account changed, so nothing was opened") }
}

internal fun App.moveToFolder(list: Item) = over.open("Move to folder") {
    val folders = remember { site.page("/collection").rows.orEmpty().filter { it.kind == "folder" } }
    var term by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    fun next(steps: List<String>, copy: List<String> = emptyList()) =
        handOff("Move “${list.title}”", listOf("Open the playlist’s menu and choose Move to folder.") + steps, list.path, list.title, copy)
    if (folders.size > 6) Field(term, "Find a folder", Modifier.padding(horizontal = Gutter, vertical = 10.dp)) { term = it }
    MenuRow("New folder", icon = Icon.Plus) {
        name("New folder", "", "The playlist moves into it.", "Next") { next(listOf("Choose Create folder and give it its name."), listOf(it)) }
    }
    if (folders.isNotEmpty() && term.isBlank()) RadioRow("No folder", chosen == "") { chosen = "" }
    for (folder in folders) if (folder.title.contains(term.trim(), true)) RadioRow(folder.title, chosen == folder.path) { chosen = folder.path }
    if (folders.isEmpty()) Text("No folder is loaded here. Spotify’s own menu lists all of them.", Modifier.padding(Gutter), small())
    val folder = folders.firstOrNull { it.path == chosen }
    Column(Modifier.padding(Gutter)) {
        Button("Next", Modifier.fillMaxWidth(), enabled = chosen != null || folders.isEmpty()) {
            if (chosen == "") handOff("Move “${list.title}”", listOf("Find the playlist in Your Library.", "Take it out of its folder."), "/collection", "Your Library")
            else next(listOf(if (folder == null) "Pick the folder there." else "Pick “${folder.title}”."))
        }
    }
}

internal fun App.invite(list: Item) = handOff("Invite others", listOf("Open the playlist’s menu and choose Invite collaborators.",
    "Send the link only to people you trust. Anyone who has it can change the playlist."), list.path, list.title)

/** The menu of Liked Songs, which is the same list for everybody and has no page of its own to change. */
internal fun App.likedMenu() = over.open {
    MenuRow("Copy into a new playlist", icon = Icon.Note) { newPlaylist(copy = true) }
    MenuRow("See it on Spotify", icon = Icon.Out, line = false) { over.close(); visit("/collection/tracks", "Liked Songs") }
}

internal fun App.credits(item: Item, people: List<Credit>) = over.open("Credits") {
    val app = this@credits
    Column(Modifier.padding(start = Gutter, end = Gutter, top = 12.dp)) { Title(item.title, size = 18) }
    Label("Performed by", Modifier.padding(start = Gutter, top = 16.dp, bottom = 4.dp))
    for (person in people) MenuRow(person.name, icon = Icon.Person, chevron = true) { over.close(); app.open("/artist/" + person.id, person.name) }
    if (people.isEmpty()) MenuRow(item.creator, icon = Icon.Person)
    Text("Writers, producers and sources are listed on Spotify’s page, where you can also report a wrong credit.", Modifier.padding(Gutter), small())
    MenuRow("See all credits on Spotify", icon = Icon.Out, line = false) { over.close(); visit(item.path, item.title) }
}

/** Spotify names the list and the song but not which copy, so the person picks the copy there. */
internal fun App.removeCopy(item: Item, list: String, count: Int) = over.ask("Remove one copy?",
    "“${item.title}” is in this playlist ${if (count == 2) "twice" else "$count times"}. On Spotify’s page, open the menu of the copy you don’t want and remove only that one.",
    "Open Spotify", act = still { visit(list, "Playlist") })

internal fun App.rate(show: Place) {
    if (!member) return needAccount("Log in to rate this", "Ratings belong to your Spotify account.")
    over.open("Rate ${show.title}") {
        var stars by remember { mutableIntStateOf(0) }
        Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), Arrangement.Center) {
            for (star in 1..5) Box(Modifier.semantics { selected = star == stars; role = Role.RadioButton; contentDescription = if (star == 1) "1 star" else "$star stars" }
                .press(null) { stars = star }.size(56.dp), Alignment.Center) {
                Glyph(if (star <= stars) Icon.StarFull else Icon.Star, if (star <= stars) colors.accent else colors.muted, size = 34.dp)
            }
        }
        Column(Modifier.padding(horizontal = Gutter).padding(bottom = 10.dp), Arrangement.spacedBy(12.dp)) {
            Note("Spotify asks you to play an episode or two before it takes a rating.")
            Button("Next", Modifier.fillMaxWidth(), enabled = stars > 0) {
                handOff("Give it ${if (stars == 1) "1 star" else "$stars stars"}", listOf("Choose the rating under the show’s name.",
                    "Pick ${if (stars == 1) "1 star" else "$stars stars"} and send it.", "If the page takes no rating, rate the show in Spotify’s phone app."), show.path, show.title)
            }
        }
    }
}

/** Opens the editor or the song picker for one of the person's own playlists, with what was prepared before. */
internal fun App.prepare(list: Item, screen: String) {
    val who = site.owner ?: return over.say("Spotify is still checking your account. Try again.")
    if (draft?.path != list.path || draft?.who != who) draft = Draft(who, list.path, list.title, list.art)
    open(screen, if (screen == ADD) "Add songs" else "Edit playlist")
}

/** The draft on the screen, or null once its account is gone. Then the screen closes itself. */
@Composable private fun App.drafted(): Draft? {
    val draft = draft?.takeIf { it.who == site.holder }
    LaunchedEffect(draft == null) { if (draft == null) back() }
    return draft
}

@Composable internal fun EditScreen(app: App) {
    val draft = app.drafted() ?: return
    val hidden = app.site.owner == null || app.site.lapsed
    val name = draft.name.trim()
    val about = draft.about.trim()
    val changed = name != draft.title || about.isNotEmpty()
    fun save() = app.handOff("Save “${name}”", listOfNotNull("Open the playlist’s menu and choose Edit details.",
        "Change the name.".takeIf { name != draft.title }, "Put in the description.".takeIf { about.isNotEmpty() }, "Save there."),
        draft.path, draft.title, listOfNotNull(name.takeIf { it != draft.title }, about.takeIf { it.isNotEmpty() }))
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader("Edit playlist", { app.back() }, cross = true) {
            Button("Next", Modifier.padding(end = 8.dp), enabled = changed && name.isNotEmpty() && !hidden, height = 44.dp, action = ::save)
        }
        if (hidden) return@Column RowBones(4)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) { Cover(draft.art, 160.dp, name = draft.title, large = true) }
            Column(Modifier.padding(horizontal = Gutter), Arrangement.spacedBy(8.dp)) {
                Label("Name", color = colors.muted)
                Field(draft.name, "Playlist name", icon = null, keyboard = ImeAction.Next) { draft.name = it }
                if (name.isEmpty()) Text("A playlist needs a name.", style = small(colors.red))
                Label("Description", Modifier.padding(top = 10.dp), colors.muted)
                Field(draft.about, "Leave empty to keep what’s there", icon = null, limit = 300, keyboard = ImeAction.Done) { draft.about = it }
                Text("${draft.about.length}/300", style = mono())
            }
            Label("Cover", Modifier.padding(start = Gutter, top = 20.dp, bottom = 4.dp))
            Text("This applet can’t send pictures. Change the cover in Spotify’s own app or in a browser.", Modifier.padding(horizontal = Gutter, vertical = 6.dp), small())
            Label("Order and songs", Modifier.padding(start = Gutter, top = 20.dp, bottom = 4.dp))
            MenuRow("Add songs", icon = Icon.Plus, chevron = true) { app.open(ADD, "Add songs") }
            MenuRow("Reorder or remove songs", icon = Icon.Sort, note = "On Spotify’s page. It can pause what’s playing.", trailing = { Glyph(Icon.Out, colors.muted, size = 18.dp) }) {
                app.visit(draft.path, draft.title)
            }
        }
    }
}

/** Songs are gathered here and added on Spotify, because a tap that only looks like adding would mislead. */
@Composable internal fun AddScreen(app: App) {
    val draft = app.drafted() ?: return
    val site = app.site
    val hidden = site.owner == null || site.lapsed
    val search = app.search
    var term by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        val before = search.kind
        onDispose { if (asked.isNotEmpty()) { search.clear(); search.choose(before) } }
    }
    val here = site.page(draft.path).rows.orEmpty()
    val present = remember(here) { here.mapTo(HashSet()) { it.path } }
    fun known(path: String) = site.page(path).rows.orEmpty().filter { (it.kind == "track" || it.kind == "episode") && !it.unavailable }.distinctBy { it.path }.take(30)
    fun ask() { if (term.isNotBlank()) { asked = term.trim(); search.submit(asked, SearchKind.Songs) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader(if (hidden) "Add songs" else "Add to ${draft.title}", { app.back() }, cross = true)
        Field(term, "Songs or episodes", Modifier.padding(horizontal = Gutter, vertical = 8.dp), limit = 80, submit = ::ask) { term = it; if (it.isEmpty()) asked = "" }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            fun rows(name: String, list: List<Item>) = items(list, key = { name + it.path }, contentType = { "row" }) { item ->
                val on = draft.picks.any { it.path == item.path }
                MediaRow(item.title, if (item.path in present) listOf(item.creator, "In this playlist").filter { it.isNotEmpty() }.joinToString(" · ") else item.creator,
                    glide(), art = item.art, explicit = item.explicit, trailing = {
                        IconButton(if (on) Icon.Check else Icon.Plus, if (on) "Take ${item.title} out" else "Pick ${item.title}", tint = colors.accent) { app.pick(draft, item) }
                    }) { app.pick(draft, item) }
            }
            if (asked.isNotEmpty()) when {
                search.loading && search.hits.isEmpty() -> item("wait") { RowBones(6) }
                search.failed -> item("failed") { Empty("Search didn’t load", "Spotify’s results didn’t arrive. What you picked is still here.", action = "Try again") { search.retry() } }
                search.none -> item("none") { Empty("Nothing for “$asked”", "Check the spelling, or try fewer words.") }
                else -> rows("found", search.hits.map { it.item() }.filter { it.kind == "track" || it.kind == "episode" })
            } else if (hidden) item("hidden") { RowBones(6) }
            else {
                val liked = known("/collection/tracks")
                val recent = known("/recently-played")
                if (recent.isNotEmpty()) { item("t-recent") { SectionTitle("Recently played") }; rows("recent", recent) }
                if (liked.isNotEmpty()) { item("t-liked") { SectionTitle("Liked Songs") }; rows("liked", liked) }
                if (recent.isEmpty() && liked.isEmpty()) item("start") { Note("Search for a song to pick it.", Modifier.padding(Gutter)) }
            }
        }
        val count = draft.picks.size
        if (count > 0) Row(Modifier.fillMaxWidth().background(colors.bar).hairline(colors.hairline, top = true).padding(horizontal = Gutter, vertical = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(if (count == 1) "1 picked" else "$count picked", Modifier.weight(1f), body(weight = FontWeight.Medium))
            Button("Next", enabled = !hidden, height = 44.dp) {
                app.handOff(if (count == 1) "Add 1 song" else "Add $count songs", listOf("Copy a name below and look for it with the search on the playlist’s page.",
                    "Choose Add beside the right one. Repeat for the rest."), draft.path, draft.title,
                    draft.picks.map { listOf(it.title, it.creator).filter { word -> word.isNotEmpty() }.joinToString(" ") }.distinct())
            }
        }
    }
}

private fun App.pick(draft: Draft, item: Item) {
    if (draft.picks.removeAll { it.path == item.path }) return
    if (draft.picks.size < 20) draft.picks.add(item) else over.say("Take these 20 to Spotify first")
}

@Composable internal fun BlendScreen(app: App) = Column(Modifier.fillMaxSize()) {
    PageHeader("Blend", { app.back() })
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Empty("Two tastes, one playlist", "Send an invitation. When your friend joins, Spotify makes a playlist from what you both play and refreshes it.",
            art = "chill", action = "Invite someone") {
            if (!app.member) app.needAccount("Log in to make a Blend", "A Blend is kept in your Spotify library.")
            else app.handOff("Invite someone", listOf("Choose Create, then Blend.", "Send the invitation to your friend. The Blend appears once they join."), "/collection", "Your Library")
        }
    }
}

/** Finds people by name with Spotify's own search. */
internal fun App.findPeople() {
    choose(Tab.Search)
    trail.root()
    search.clear()
    search.choose(SearchKind.Profiles)
    search.focused = true
}
