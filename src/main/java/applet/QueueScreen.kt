package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * What plays next, in Spotify's own order. A row moves only after Spotify has moved it. The list comes from
 * another page than the sound, so it shows only while both name the same song.
 */
@Composable internal fun QueueScreen(app: App) {
    val listed = app.site.queue
    val playing = app.player.song
    val same = playing != null && listed.filter { it.queueGroup.equals("Now playing", true) }.singleOrNull()?.id == playing
    val groups = remember(listed, same) { if (same) listed.groupBy { it.queueGroup }.mapValues { keyed(it.value) } else emptyMap() }
    // Right after a song change one page is ahead of the other for a moment.
    val apart by produceState(false, same, playing) { value = false; if (!same) { delay(4000); value = true } }
    val options = app.actions.options
    val clear = options.firstOrNull { it.path == "/queue" && it.label == "Clear queue" }
    Column(Modifier.fillMaxSize()) {
        PageHeader("Queue", { app.back() }, cross = true) {
            if (clear != null && same) Link("Clear", Modifier.padding(horizontal = 12.dp)) { app.actions.choose(clear, "/queue") }
        }
        LazyColumn(Modifier.weight(1f), state = app.site.view("/queue").scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (groups.isEmpty()) item("wait") {
                if (app.member && listed.isEmpty()) Waiting(app, "/queue") { RowBones(6) }
                else if (app.member && playing == null) Empty("Nothing is playing here", "Your queue shows once something plays in this applet.")
                else if (app.member && !apart) RowBones(6)
                else if (app.member) Empty("This queue can’t be shown", "Spotify’s list doesn’t match what’s playing here. It may belong to another device.",
                    action = "Open Spotify") { app.host.website() }
                else Empty("Nothing is queued", "Log in to see what Spotify plays next.", action = "Log in") { app.host.login() }
            }
            for ((group, items) in groups) {
                item("g-$group") { Label(group, Modifier.padding(start = Gutter, top = 18.dp, bottom = 6.dp), colors.muted) }
                items(items, key = { group + it.first }, contentType = { "row" }) { (_, item) ->
                    val here = options.filter { it.path == item.path }
                    val now = group.equals("Now playing", true)
                    // Spotify's queue page cannot be pressed from here, and the song alone would replace the queue.
                    MediaRow(item.title, item.creator, glide(), item.art, explicit = item.explicit,
                        current = now, playing = app.player.sounding, enabled = !item.unavailable,
                        trailing = {
                            if (!now) here.firstOrNull { it.label == "Move up" }?.let { IconButton(Icon.Up, "Move ${item.title} up", tint = colors.muted, size = 20.dp, target = 44.dp) { app.actions.choose(it, "/queue") } }
                            if (!now) here.firstOrNull { it.label == "Move down" }?.let { IconButton(Icon.Down, "Move ${item.title} down", tint = colors.muted, size = 20.dp, target = 44.dp) { app.actions.choose(it, "/queue") } }
                        },
                        menu = { app.menu(item, "/queue") }) { if (item.unavailable) app.open(item) else app.menu(item, "/queue") }
                }
            }
            if (groups.isNotEmpty()) item("foot") { ListFoot(app, "/queue", listed.size) }
        }
    }
}

/** Making things happens on Spotify, so each row says what opens and what is still up to the person. */
@Composable internal fun CreateScreen(app: App) {
    Column(Modifier.fillMaxSize()) {
        RootHeader("Create") { AccountButton(app) }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column {
                    if (!app.member) Text("Log in to make playlists. You can still search and look around.", Modifier.padding(Gutter), small())
                    MenuRow("Playlist", icon = Icon.Note, note = "Collect songs and episodes", chevron = true) {
                        make(app, "a playlist", "Choose Create, then Playlist. Spotify makes the list as soon as you do, and you can name it there.")
                    }
                    MenuRow("Blend", icon = Icon.People, note = "Mix your taste with a friend’s", chevron = true) {
                        make(app, "a Blend", "Choose Create, then Blend. Check the invitation before you send it.")
                    }
                    MenuRow("Folder", icon = Icon.Folder, note = "Keep playlists together", chevron = true) {
                        make(app, "a folder", "Choose Create, then Folder. Nothing is made until you choose it.")
                    }
                }
            }
        }
    }
}

internal fun make(app: App, what: String, note: String) {
    if (!app.member) app.needAccount("Log in to make $what", "Playlists and folders are kept in your Spotify library.")
    else app.over.ask("Make $what on Spotify", "$note Opening Your Library there can pause what’s playing.", "Open Spotify") { app.visit("/collection", "Your Library") }
}
