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
    val here = remember { actions.of(item.path).isNotEmpty() }
    if (member && !here) DisposableEffect(Unit) {
        actions.visit(item.path)
        onDispose { actions.leave() }
    }
    val options = actions.of(item.path)
    var waited by remember { mutableStateOf(!member) }
    LaunchedEffect(Unit) { delay(9000); waited = true }
    Row(Modifier.fillMaxWidth().hairline(colors.hairline).padding(horizontal = Gutter, vertical = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(item.art, 56.dp, name = item.title, round = item.person)
        Column(Modifier.weight(1f)) {
            Text(item.title, style = body(weight = FontWeight.Bold), maxLines = 2)
            Text(item.note.ifEmpty { named(item.kind) }, style = small(), maxLines = 1)
        }
    }
    if (item.unavailable) MenuRow("Not available here", icon = Icon.Info) { over.close(); app.open(item) }
    else if (item.kind == "track" || item.kind == "episode" || item.kind == "chapter")
        MenuRow("Play", icon = Icon.Play) { over.close(); play(from ?: item.path, item.path.takeIf { from != null }) }
    for (option in options) MenuRow(option.label, icon = icon(option.label)) {
        over.close()
        if (option.rename) actions.rename(option) else actions.choose(option)
    }
    if (options.isEmpty() && member) {
        if (!waited) RowBones(3, 24.dp)
        else Text("Spotify offers no changes for this here. You can still use its own page.",
            Modifier.padding(horizontal = Gutter, vertical = 12.dp), small())
    }
    if (!member) MenuRow("Log in to save this", icon = Icon.Person) { over.close(); host.login() }
    if (item.creatorLink.isNotEmpty() && collectionPath.matches(item.creatorLink)) {
        val person = item.creatorLink.startsWith("/user/")
        MenuRow(if (person) "Go to profile" else "Go to artist", icon = Icon.Person) {
            over.close(); app.open(item.creatorLink, item.creator)
        }
    }
    for (credit in credits) MenuRow(if (credits.size == 1) "Go to artist" else "Go to " + credit.name, icon = Icon.Person) {
        over.close(); app.open("/artist/" + credit.id, credit.name)
    }
    if (item.albumLink.isNotEmpty() && collectionPath.matches(item.albumLink)) MenuRow("Go to album", icon = Icon.Disc) {
        over.close(); app.open(item.albumLink, item.album, item.art)
    }
    if (shareable(item.path)) MenuRow("Share", icon = Icon.Share) { share(item.path, item.title) }
    MenuRow("See it on Spotify", icon = Icon.Out, line = false) { over.close(); visit(item.path, item.title) }
}

/** One choice out of a few, such as the order of a list. */
internal fun Overlay.pick(title: String, options: List<String>, chosen: String, select: (String) -> Unit) = open(title) {
    for (option in options) RadioRow(option, option == chosen) { select(option); close() }
}
