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

/** Words to paste on Spotify's page, with what tells two alike apart. */
internal class Copy(val text: String, val note: String = "")

/**
 * Shows what is left to do on Spotify's page, with every prepared word ready to copy. [item] is what the
 * change is about. [unseen] marks a control nobody has confirmed on Spotify's page yet.
 */
internal fun App.handOff(title: String, steps: List<String>, path: String, place: String, copies: List<Copy> = emptyList(), item: String = place, unseen: Boolean = false) {
    val who = site.owner ?: return over.say("Spotify is still checking your account. Try again.")
    over.open(title) {
        var copied by remember { mutableIntStateOf(-1) }
        val name = remember { account }
        val all = listOf((if (name.isEmpty()) "Check that Spotify shows your account" else "Check that Spotify is open as $name") +
            if (item in destinationsByName) "." else ", and that you’re changing “$item”.") + steps + listOfNotNull(FALLBACK.takeIf { unseen })
        Column(Modifier.padding(horizontal = Gutter, vertical = 14.dp), Arrangement.spacedBy(14.dp)) {
            Note("Nothing has changed yet. Finish it on Spotify’s own page:")
            all.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${index + 1}", Modifier.padding(top = 3.dp).widthIn(min = 14.dp), mono(colors.accent))
                    Text(step, Modifier.weight(1f), body())
                }
            }
        }
        copies.forEachIndexed { index, copy ->
            MenuRow(copy.text, icon = Icon.Link, note = listOf(copy.note, if (copied == index) "Copied" else "Tap to copy").filter { it.isNotEmpty() }.joinToString(" · "),
                trailing = if (copied == index) ({ Glyph(Icon.Check, colors.accent) }) else null) { if (clip(copy.text)) copied = index }
        }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 14.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            Button("Open Spotify", Modifier.fillMaxWidth(), icon = Icon.Out) {
                over.close()
                if (site.owner == who) visit(path, place, check(item)) else over.say("Spotify hasn’t confirmed your account again yet, so nothing was opened")
            }
            Text("Opening it can pause what’s playing.", style = small())
        }
    }
}

private const val FALLBACK = "If Spotify’s page has no such choice, use Spotify’s own app."
private val destinationsByName = setOf("Your Library", "Settings")

/** Asks for one name, then passes it on. */
private fun App.name(title: String, was: String, note: String, action: String, limit: Int = 100, next: (String) -> Unit) = over.open(title) {
    var draft by remember { mutableStateOf(was) }
    var eager by remember { mutableStateOf(true) }
    val clean = draft.trim()
    val ready = clean.isNotEmpty() && clean != was
    fun go() { if (ready) next(clean) }
    Column(Modifier.padding(horizontal = Gutter, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
        Label("Name", color = colors.muted)
        Field(draft, "Name", icon = null, auto = eager, settled = { eager = false }, limit = limit, keyboard = ImeAction.Done, submit = ::go) { draft = it }
        Note(note)
        Button(action, Modifier.fillMaxWidth(), enabled = ready, action = ::go)
    }
}

internal fun App.newPlaylist(copy: Boolean = false) {
    if (!member) return over.close().also { needAccount("Log in to make a playlist", "Playlists and folders are kept in your Spotify library.") }
    name(if (copy) "Copy into a new playlist" else "New playlist", "", "You finish this on Spotify’s own page.", "Create") { name ->
        handOff("Make “$name”", listOfNotNull("Choose Create, then Playlist. Spotify makes the list at once.",
            "Open Name & details, put in the name and save.",
            "Open Liked Songs and add the songs you want to the new playlist.".takeIf { copy }), "/collection", "Your Library", listOf(Copy(name)))
    }
}

internal fun App.changeName(was: String) = name("Change your name", was, "People see this name. It can differ from your username.", "Next", 30) { name ->
    handOff("Change your name", listOf("Choose your name at the top of your profile.", "Put in the new one and save."), site.profile, was, listOf(Copy(name)), unseen = true)
}

internal fun App.newFolder() {
    over.close()
    if (!member) return needAccount("Log in to make a folder", "Playlists and folders are kept in your Spotify library.")
    over.fill("New folder", "", "You finish this on Spotify’s own page.", "Create") { name ->
        handOff("Make “$name”", listOf("Choose Create, then Folder.", "Give the new folder its name."), "/collection", "Your Library", listOf(Copy(name)))
    }
}

internal fun App.renameFolder(folder: Item) = over.fill("Rename folder", folder.title, "You finish this on Spotify’s own page.", "Save") { name ->
    handOff("Rename “${folder.title}”", listOf("Find the folder in Your Library and open its menu.") + twin(folder) + "Rename it.", "/collection", "Your Library",
        listOf(Copy(name)), folder.title, unseen = true)
}

/** Folders can share a name, and Spotify shows nothing here that tells them apart. */
private fun App.twin(folder: Item) = listOfNotNull("Another folder has this name. Look inside to find the right one.".takeIf {
    site.page("/collection").rows.orEmpty().count { it.kind == "folder" && it.title.equals(folder.title, true) } > 1 })

internal fun App.deleteFolder(folder: Item) {
    val inside = Regex("""\b(\d+) playlists?\b""").find(folder.note)?.groupValues?.get(1)?.toInt()
    over.ask("Delete “${folder.title}”?", when (inside) { null -> "Playlists may be inside."; 0 -> "No playlist is inside."; 1 -> "1 playlist is inside."; else -> "$inside playlists are inside." } +
        " Spotify’s own page says what happens to them, and you finish it there.", "Delete folder", danger = true) {
        handOff("Delete “${folder.title}”", listOf("Find the folder in Your Library and open its menu.") + twin(folder) +
            "Read what Spotify says about the playlists inside, then delete the folder.", "/collection", "Your Library", item = folder.title, unseen = true)
    }
}

internal fun App.deletePlaylist(list: Item) = handOff("Delete “${list.title}”", listOf("Open the playlist’s menu and choose Delete.",
    "Read what Spotify asks before you confirm. This applet can’t bring the playlist back."), list.path, list.title)

internal fun App.block(person: Item) = handOff("Block ${person.title}", listOf("Open the menu of their profile and choose to block them.",
    "Read what Spotify says it changes before you confirm."), person.path, person.title, unseen = true)

/** Spotify's page may offer this in the person's own menu. Nobody has confirmed it there yet. */
internal fun App.report(person: Item) = handOff("Report ${person.title}", listOf("Open the menu of their profile and look for a way to report it.",
    "Spotify’s form asks what is wrong."), person.path, person.title, unseen = true)

internal fun App.moveToFolder(list: Item) = over.open("Move to folder") {
    val folders = remember { site.page("/collection").rows.orEmpty().filter { it.kind == "folder" } }
    var term by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    fun next(steps: List<String>, copy: List<Copy> = emptyList()) =
        handOff("Move “${list.title}”", listOf("Open the playlist’s menu and choose Move to folder.") + steps, list.path, list.title, copy)
    if (folders.size > 6) Field(term, "Find a folder", Modifier.padding(horizontal = Gutter, vertical = 10.dp), covered = covered) { term = it }
    MenuRow("New folder", icon = Icon.Plus) {
        over.fill("New folder", "", "The playlist moves into it. You finish this on Spotify’s own page.", "Create") { next(listOf("Choose Create folder and give it its name."), listOf(Copy(it))) }
    }
    if (folders.isNotEmpty() && term.isBlank()) RadioRow("No folder", chosen == "") { chosen = "" }
    for (folder in folders) if (folder.title.contains(term.trim(), true)) key(folder.path) { RadioRow(folder.title, chosen == folder.path,
        note = if (folders.count { it.title.equals(folder.title, true) } > 1) "Another folder has this name" else "") { chosen = folder.path } }
    if (folders.isEmpty()) Text("No folder is loaded here. Spotify’s own menu lists all of them.", Modifier.padding(Gutter), small())
    val folder = folders.firstOrNull { it.path == chosen }
    Column(Modifier.padding(Gutter)) {
        Button("Next", Modifier.fillMaxWidth(), enabled = chosen != null || folders.isEmpty()) {
            if (chosen == "") handOff("Move “${list.title}”", listOf("Find the playlist in Your Library.", "Take it out of its folder."), "/collection", "Your Library", item = list.title, unseen = true)
            else next(if (folder == null) listOf("Pick the folder there.") else twin(folder) + "Pick “${folder.title}”.")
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
    Text("Spotify’s page for this song may also name its writers and producers.", Modifier.padding(Gutter), small())
    MenuRow("See the song on Spotify", icon = Icon.Out, line = false) { over.close(); visit(item.path, item.title) }
}

/** Spotify names the list and the song but not which copy, so the person picks the copy there. */
internal fun App.removeCopy(item: Item, list: String, count: Int) = handOff("Remove one copy", listOf(
    "“${item.title}” is in this playlist at least ${if (count == 2) "twice" else "$count times"}. Find the copy you don’t want.", "Open the menu of that row and remove only that one."),
    list, site.page(list).rows?.firstOrNull()?.heading?.ifBlank { null } ?: "Playlist", item = item.title)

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
                    "Pick ${if (stars == 1) "1 star" else "$stars stars"} and send it."), show.path, show.title, unseen = true)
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
        draft.path, draft.title, listOfNotNull(name.takeIf { it != draft.title }, about.takeIf { it.isNotEmpty() }).map { Copy(it) })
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
                app.visit(draft.path, draft.title, app.check(draft.title))
            }
        }
    }
}

/** Songs are gathered here and added on Spotify, because a tap that only looks like adding would mislead. */
@Composable internal fun AddScreen(app: App, place: Place) {
    val draft = app.drafted() ?: return
    val site = app.site
    val hidden = site.owner == null || site.lapsed
    val search = app.search
    val term = place.term
    val asked = place.asked
    DisposableEffect(place) {
        val before = search.kind
        onDispose { if (place.asked.isNotEmpty()) { search.clear(); search.choose(before) } }
    }
    val here = site.page(draft.path).rows.orEmpty()
    val present = remember(here) { here.mapTo(HashSet()) { it.path } }
    fun known(path: String) = site.page(path).rows.orEmpty().filter { (it.kind == "track" || it.kind == "episode") && !it.unavailable }.distinctBy { it.path }.take(30)
    fun ask(words: String = term) { if (words.isNotBlank()) { place.asked = words.trim(); search.submit(place.asked, SearchKind.Songs) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader(if (hidden) "Add songs" else "Add to ${draft.title}", { app.back() }, cross = true)
        Field(term, "Songs or episodes", Modifier.padding(horizontal = Gutter, vertical = 8.dp), limit = 80, submit = { ask() }, covered = hidden) { place.term = it; if (it.isEmpty()) place.asked = "" }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            fun rows(name: String, list: List<Item>) = items(list, key = { name + it.path }, contentType = { "row" }) { item ->
                val on = draft.picks.any { it.path == item.path }
                MediaRow(item.title, if (item.path in present) listOf(item.creator, "In this playlist").filter { it.isNotEmpty() }.joinToString(" · ") else item.creator,
                    glide(), art = item.art, explicit = item.explicit, trailing = {
                        IconButton(if (on) Icon.Check else Icon.Plus, if (on) "Take ${item.title} out" else "Pick ${item.title}", tint = colors.accent) { app.pick(draft, item) }
                    }) { app.pick(draft, item) }
            }
            if (hidden) item("hidden") { RowBones(6) }
            else if (asked.isNotEmpty()) when {
                // Back from another screen. The results are gone, and looking again is up to the person.
                search.asked != asked -> item("again") { Empty("Look for “$asked” again?", "Its results went when you left this screen. What you picked is still here.", action = "Search again") { ask(asked) } }
                search.loading && search.hits.isEmpty() -> item("wait") { RowBones(6) }
                search.failed -> item("failed") { Empty("Search didn’t load", "Spotify’s results didn’t arrive. What you picked is still here.", action = if (search.repeated) "" else "Try again") { search.retry() } }
                search.none -> item("none") { Empty("Nothing for “$asked”", "Check the spelling, or try fewer words.") }
                else -> rows("found", search.hits.map { it.item() }.filter { it.kind == "track" || it.kind == "episode" })
            } else {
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
                    draft.picks.flatMap { pick ->
                        // Two different songs can share a name and a singer. The album and the length tell them apart.
                        val twin = draft.picks.any { it !== pick && it.title.equals(pick.title, true) }
                        listOfNotNull(Copy(listOf(pick.title, pick.creator, if (twin) pick.album else "").filter { it.isNotEmpty() }.joinToString(" "),
                            if (twin) listOf(pick.album, pick.duration, "Another pick has this name").filter { it.isNotEmpty() }.joinToString(" · ") else ""),
                            // Even those can match. The address belongs to this one alone.
                            address(pick.path)?.takeIf { twin }?.let { Copy(it, "The address of exactly this one") })
                    })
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
        Ribbons(Modifier.fillMaxWidth().height(215.dp))
        Column(Modifier.padding(20.dp)) {
            Title("Two tastes, one playlist")
            Note("Send an invitation. When your friend joins, Spotify makes a playlist from what you both play and keeps it fresh.", Modifier.padding(top = 8.dp))
            Button("Invite", Modifier.padding(top = 20.dp).fillMaxWidth(), icon = Icon.Send) {
                if (!app.member) app.needAccount("Log in to make a Blend", "A Blend is kept in your Spotify library.")
                else app.handOff("Invite someone", listOf("Choose Create, then Blend.", "Send the invitation to your friend. The Blend appears once they join."), "/collection", "Your Library", unseen = true)
            }
        }
    }
}

/** Spotify's own page of podcasts, the one its empty lists point to. */
internal fun App.podcasts() = open("/genre/podcasts-web", "Podcasts")

/** Finds people by name with Spotify's own search. */
internal fun App.findPeople() {
    choose(Tab.Search)
    trail.root()
    search.clear()
    search.choose(SearchKind.Profiles)
    search.focused = true
    search.eager = true
}
