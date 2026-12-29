package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private fun icon(label: String) = when {
    label.startsWith("Remove from this") || label.startsWith("Remove from queue") || label == "Clear queue" -> Icon.Minus
    label.startsWith("Add to Liked") -> Icon.Heart
    label.startsWith("Save") || label.startsWith("Add") -> Icon.Plus
    label.startsWith("Remove from") -> Icon.Check
    label.contains("ollow") -> Icon.Person
    label.contains("notifications") -> Icon.Bell
    label.contains("collaborator") -> Icon.People
    label == "Make public" -> Icon.Globe
    label == "Make private" || label.contains("private session") -> Icon.Lock
    label.startsWith("Move up") -> Icon.Up
    label.startsWith("Move down") -> Icon.Down
    label.startsWith("Pin") || label.startsWith("Unpin") -> Icon.Pin
    label.startsWith("Mark as") -> Icon.Check
    label.contains("taste") -> Icon.Star
    label.contains("ide song") -> Icon.Hidden
    label.contains("this artist") -> Icon.Block
    label.contains("name") -> Icon.Pencil
    else -> Icon.More
}

/** The menu of one song, album, person or list. The top part is what Spotify offers for it right now. */
internal fun App.menu(item: Item, from: String? = null, credits: List<Credit> = emptyList()) = over.open {
    val app = this@menu
    // The page behind can change while this is open. A change to a list belongs to the list it was opened from.
    val list = remember { from ?: trail.path }
    var waited by remember { mutableStateOf(!member) }
    if (member && item.path.isNotEmpty()) {
        val claim = remember { actions.claim() }
        LaunchedEffect(Unit) { actions.reveal(item.path, claim); delay(700); waited = true }
        DisposableEffect(Unit) { onDispose { actions.leave(claim) } }
    }
    if (member && (site.owner == null || site.lapsed)) return@open RowBones(4, 24.dp)
    val options = actions.of(item.path).filter { it.label != KEPT }
    Row(Modifier.fillMaxWidth().hairline(colors.hairline).padding(horizontal = Gutter, vertical = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(item.art, 56.dp, name = item.title, round = item.person)
        Column(Modifier.weight(1f)) {
            Text(item.title, style = body(weight = FontWeight.Bold))
            Text(item.note.ifEmpty { named(item.kind) }, style = small(), maxLines = 2)
        }
    }
    if (item.unavailable) MenuRow("Not available here", icon = Icon.Info) { over.close(); app.open(item) }
    else if (from != "/queue" && (item.kind == "track" || item.kind == "episode" || item.kind == "chapter"))
        MenuRow("Play", icon = Icon.Play) { over.close(); play(from ?: item.path, item.path.takeIf { from != null }) }
    val copies = if (list?.startsWith("/playlist/") == true) site.page(list).rows.orEmpty().count { it.path == item.path } else 0
    val mine = member && item.kind == "playlist" && (item.owned || app.owns(item.path))
    // Spotify's own remove entry cannot say which copy it means, so this way stays open without it.
    if (copies > 1 && app.owns(list)) MenuRow("Remove one copy", icon = Icon.Minus, trailing = outside) { over.close(); removeCopy(item, list!!, copies) }
    for (option in options) if (copies < 2 || option.label != "Remove from this playlist")
        MenuRow(option.label, icon = icon(option.label), trailing = if (option.on) null else outside) { over.close(); actions.choose(option, list) }
    if (member && item.kind in listable && (waited || options.isNotEmpty())) {
        MenuRow(ADD_TO_LIST, icon = Icon.Plus, trailing = outside) { over.close(); actions.elsewhere(item.path, ADD_TO_LIST, item.title, null) }
    }
    if (mine) {
        MenuRow("Edit details", icon = Icon.Pencil, chevron = true) { over.close(); prepare(item, EDIT) }
        MenuRow("Add songs", icon = Icon.Plus, chevron = true) { over.close(); prepare(item, ADD) }
        MenuRow("Move to folder", icon = Icon.Folder, chevron = true) { moveToFolder(item) }
        MenuRow("Invite others", icon = Icon.People, trailing = outside) { invite(item) }
        MenuRow("Delete", icon = Icon.Trash, danger = true, trailing = outside) { over.close(); deletePlaylist(item) }
    }
    if (member && item.kind == "folder") {
        MenuRow("Rename", icon = Icon.Pencil, chevron = true) { over.close(); renameFolder(item) }
        MenuRow("Delete folder", icon = Icon.Trash, danger = true, trailing = outside) { over.close(); deleteFolder(item) }
    }
    if (member && item.kind == "user" && site.profile.isNotEmpty()) if (item.path == site.profile) {
        MenuRow("Change your name", icon = Icon.Pencil, chevron = true) { changeName(item.title) }
    } else {
        MenuRow("Report", icon = Icon.Info, trailing = outside) { over.close(); report(item) }
        MenuRow("Block", icon = Icon.Block, danger = true, trailing = outside) { over.close(); block(item) }
    }
    if (options.isEmpty() && member) {
        if (!waited) RowBones(3, 24.dp)
        else if (item.kind !in listable && !mine && item.kind != "folder") Text("Spotify offers no changes for this here. You can still use its own page.",
            Modifier.padding(horizontal = Gutter, vertical = 12.dp), small())
    }
    if (!member) MenuRow("Log in to save this", icon = Icon.Person) { over.close(); host.login() }
    if (item.creatorLink.isNotEmpty() && collectionPath.matches(item.creatorLink)) {
        val person = item.creatorLink.startsWith("/user/")
        val show = item.creatorLink.startsWith("/show/")
        MenuRow(if (person) "Go to profile" else if (show) "Go to show" else "Go to artist", icon = if (show) Icon.Podcast else Icon.Person) {
            over.close(); app.open(item.creatorLink, item.creator)
        }
    }
    for (credit in credits) MenuRow(if (credits.size == 1) "Go to artist" else "Go to " + credit.name, icon = Icon.Person) {
        over.close(); app.open("/artist/" + credit.id, credit.name)
    }
    if (item.albumLink.isNotEmpty() && collectionPath.matches(item.albumLink)) MenuRow("Go to album", icon = Icon.Disc) {
        over.close(); app.open(item.albumLink, item.album, item.art)
    }
    if (item.kind == "track" && (credits.isNotEmpty() || item.creator.isNotEmpty())) MenuRow("Credits", icon = Icon.Info, chevron = true) { credits(item, credits) }
    if (item.kind == "user" && shareable(item.path)) MenuRow("Copy link", icon = Icon.Link) { copyLink(item.path) }
    if (shareable(item.path)) MenuRow("Share", icon = Icon.Share) { share(item.path, item.title) }
    MenuRow("See it on Spotify", icon = Icon.Out, line = false) { over.close(); visit(item.path, item.title) }
}

/** Marks a change that opens Spotify's page. */
private val outside: @Composable () -> Unit = { Glyph(Icon.Out, colors.muted, size = 18.dp) }

private val inPlace = setOf("Move up", "Move down", "Remove from queue", "Clear queue", "Add to this playlist", "Remove from this playlist",
    "Hide song", "Unhide song", "Make collaborator", "Remove as collaborator")

/** Offers Spotify's own page for a change the applet does not make, on the list when the change belongs to one. */
internal fun App.elsewhere(path: String, label: String, title: String, from: String?) {
    val who = site.holder
    val list = from.takeIf { label in inPlace && (it == "/queue" || it?.startsWith("/playlist/") == true) }
    val what = when { list == "/queue" -> "your queue"; list != null -> "this playlist"; path == SETTINGS -> "Spotify’s settings"; else -> "“$title”" }
    over.ask("${label.replace("Draft", "Change")} on Spotify?", "This opens $what on Spotify’s own page, where you can do it. It can pause what’s playing.", "Open Spotify") {
        // Spotify opens on whoever is signed in now, and this was chosen by somebody else.
        if (site.holder == who) visit(list ?: path, title, check(title)) else over.say("The account changed, so nothing was opened")
    }
}

private val listable = setOf("track", "episode", "album")

/** One choice out of a few, such as the order of a list. */
internal fun Overlay.pick(title: String, options: List<String>, chosen: String, select: (String) -> Unit) = open(title) {
    for (option in options) RadioRow(option, option == chosen) { select(option); close() }
}
