package applet

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import computer.nirvana.moksha.client.SessionSignal
import kotlinx.coroutines.*
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import org.json.JSONObject

internal data class Credit(val id: String, val name: String)
internal data class Track(val id: String, val number: String, val name: String, val duration: String, val credits: List<Credit>,
    val explicit: Boolean = false, val unavailable: Boolean = false,
) {
    val artists = credits.joinToString(", ") { it.name }
}
internal data class Album(val id: String, val title: String, val artist: String, val tracks: List<Track>, val art: String, val clipped: Boolean)

private fun decodeAlbum(json: String): Album? {
    val raw = Bindings.Row_catalogue(json).field_album
    if (raw.isBlank()) return null
    return parseAlbum(JSONObject(raw))
}

internal fun parseAlbum(album: JSONObject): Album {
    val rows = album.getJSONArray("tracks")
    val tracks = List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val id = row.getString("id")
        require(id.matches(Regex("[A-Za-z0-9]{22}")))
        val credits = row.getJSONArray("credits")
        Track(id, row.getString("number"), row.getString("name"), row.getString("duration"),
            List(credits.length()) { index ->
                val credit = credits.getJSONObject(index)
                val artistId = credit.getString("id")
                require(artistId.matches(Regex("[A-Za-z0-9]{22}")))
                Credit(artistId, credit.getString("name"))
            }, row.optBoolean("explicit"), row.optBoolean("unavailable"))
    }
    return Album(album.getString("id"), album.getString("title"), album.getString("byline"), tracks, album.optString("art"), album.optBoolean("clipped"))
}

internal suspend fun Session.observeAlbum(update: (Album?) -> Unit) {
    val query = Query("main", "catalogue", emptyMap(), "memory", listOf("album"), "memory")
    observe(query, Bounds(0, 1), ::decodeAlbum).use { subscription ->
        subscription.states.collect { state ->
            if (state is FeedState.Failed || state is FeedState.Closed) error("Album unavailable")
            update((state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value)
        }
    }
}

internal val LocalPlayerSession = compositionLocalOf<Session?> { null }

@Composable private fun currentTrack(): String? {
    val client = LocalPlayerSession.current ?: return null
    var track by remember(client) { mutableStateOf<String?>(null) }
    LaunchedEffect(client) {
        val job = coroutineContext.job
        var epoch: String? = null
        try {
            client.onSignal { event ->
                if (event is SessionSignal.Account && event.context == "main") {
                    if (!event.verified || (epoch != null && epoch != event.epoch)) {
                        track = null
                        job.cancel()
                    }
                    epoch = event.epoch
                }
            }.use {
                val owner = withTimeoutOrNull(5000) { client.accountScope("main") } ?: return@LaunchedEffect
                val query = Query("main", "currentTrack", mapOf("feedKey" to "current"), "account", emptyList(), "private")
                client.observeObjects(query, Bounds(0, 1)).use { feed ->
                    feed.states.collect { state ->
                        val id = (state as? FeedState.Rows)?.takeUnless { it.cached }
                            ?.items?.singleOrNull()?.value?.optString("track")
                        if (id != track) {
                            track = null
                            if (!id.isNullOrEmpty() && client.accountScope("main") == owner) {
                                ensureActive()
                                track = id
                            }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Losing the private selection must leave the public album usable.
        } finally {
            track = null
        }
    }
    return track
}

// Keep the filter in this composition only. Never save it in the Activity bundle.
internal class AlbumViewState {
    var query by mutableStateOf("")
    var order by mutableStateOf("Track order")
    val scroll = LazyListState()
}

@Composable internal fun ShareLink(kind: String, id: String, title: String) {
    if (!id.matches(Regex("[A-Za-z0-9]{22}")) || kind !in setOf("album", "track", "artist", "episode", "show")) return
    val context = LocalContext.current
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .semantics { contentDescription = "Share $kind: $title" }
        .clickable(role = Role.Button) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "https://open.spotify.com/$kind/$id")
            }
            try {
                context.startActivity(Intent.createChooser(send, null))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "Sharing is unavailable", Toast.LENGTH_SHORT).show()
            }
        }, contentAlignment = Alignment.Center) {
        Text("Share", style = TextStyle(colors.accent, 14.sp, FontWeight.Medium))
    }
}

@Composable internal fun TrackPrompt(track: Track, visited: Boolean, dismiss: () -> Unit, nativeArtist: Boolean, artist: (Credit) -> Unit, open: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(colors.bar, RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text(track.name, Modifier.semantics { heading() },
                TextStyle(colors.ink, 22.sp, FontWeight.Bold))
            if (track.artists.isNotBlank()) Text(track.artists,
                Modifier.padding(top = 4.dp), TextStyle(colors.muted, 16.sp))
            ShareLink("track", track.id, track.name)
            if (track.unavailable) Note("Unavailable here. Check Spotify for account or regional restrictions.")
            Note("Use the song menu on Spotify for likes, playlists, queue, radio and credits when available.")
            val notice = if (visited && nativeArtist) "Opening the track can stop playback. Artist releases open separately."
                else if (visited && track.credits.isEmpty()) "Opening the track can stop playback. Choose Play in Spotify."
                else if (visited) "Opening a track or artist reloads Spotify and can stop playback. Choose Play in Spotify."
                else "Open the player first to check playback. Return here to open the track."
            Text(notice, Modifier.padding(vertical = 18.dp), TextStyle(colors.ink, 16.sp))
            Box(Modifier.fillMaxWidth().background(colors.accent, RoundedCornerShape(28.dp))
                .clickable(role = Role.Button, onClick = open).heightIn(min = 50.dp).padding(12.dp),
                contentAlignment = Alignment.Center) {
                Text(if (visited) "Open track" else "Open Spotify player",
                    style = TextStyle(colors.onAccent, 16.sp, FontWeight.Bold))
            }
            if (visited || nativeArtist) for (credit in track.credits) {
                Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { artist(credit) }
                    .heightIn(min = 50.dp), contentAlignment = Alignment.Center) {
                    Text(if (nativeArtist) "Releases by ${credit.name}" else "View ${credit.name} in Spotify", style = TextStyle(colors.accent, 16.sp))
                }
            }
            Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = dismiss).heightIn(min = 50.dp),
                contentAlignment = Alignment.Center) {
                Text("Cancel", style = TextStyle(colors.ink, 16.sp))
            }
        }
    }
}

@Composable internal fun AlbumDetails(
    album: Album, state: AlbumViewState, visited: Boolean, player: (PlayerPage?) -> Unit,
    modifier: Modifier = Modifier, browseArtist: ((Credit) -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    var selection by remember(album.id) { mutableStateOf<Track?>(null) }
    selection?.takeIf { it in album.tracks }?.let { track ->
        TrackPrompt(track, visited, { selection = null }, browseArtist != null, {
            selection = null
            if (browseArtist != null) browseArtist(it) else player(PlayerPage.Artist(it.id))
        }) {
            selection = null
            player(if (visited) PlayerPage.Song(track.id) else null)
        }
    }
    val quiet = colors.muted
    val query = state.query
    val ordered = remember(album.tracks, state.order) {
        val rows = album.tracks.withIndex().toList()
        when (state.order) {
            "Title" -> rows.sortedBy { it.value.name.lowercase() }
            "Artist" -> rows.sortedBy { it.value.artists.lowercase() }
            "Duration" -> rows.sortedBy { row ->
                row.value.duration.takeIf { it.isNotEmpty() }?.split(":")?.fold(0) { sum, part ->
                    sum * 60 + (part.toIntOrNull() ?: 0)
                } ?: Int.MAX_VALUE
            }
            else -> rows
        }
    }
    val matches = remember(ordered, query) {
        val term = query.trim()
        ordered.filter { (_, track) ->
            track.name.contains(term, ignoreCase = true) || track.artists.contains(term, ignoreCase = true)
        }
    }
    val trackId = currentTrack()
    val selected = remember(ordered, matches, trackId, album.clipped) {
        albumSelection(ordered, matches, trackId, album.clipped) { it.id }
    }
    LazyColumn(modifier.fillMaxWidth(), state = state.scroll) {
        item("album") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (album.art.isNotBlank()) {
                    Cover(album.art, 92.dp, expandable = true)
                    Spacer(Modifier.width(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(album.title, Modifier.semantics { heading() }, TextStyle(colors.ink, 26.sp, FontWeight.Bold))
                    if (album.artist.isNotEmpty()) {
                        Text(album.artist, Modifier.padding(top = 5.dp), TextStyle(quiet, 16.sp))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (album.clipped) "First ${album.tracks.size} tracks · More in Spotify"
                    else "${album.tracks.size} tracks loaded · Full list in Spotify", Modifier.weight(1f),
                    TextStyle(quiet, 14.sp))
                ShareLink("album", album.id, album.title)
            }
        }
        item("filter") {
            val options = listOf("Track order", "Title", "Artist") +
                listOfNotNull("Duration".takeIf { album.tracks.any { it.duration.isNotBlank() } })
            Choices(options, state.order) { state.order = it; state.scroll.requestScrollToItem(1) }
            if (selected != null) {
                Link(if (selected.clearFilter) "Clear filter and show current track" else "Show current track") {
                    focus.clearFocus(force = true)
                    if (selected.clearFilter) state.query = ""
                    // The cover and filter occupy the first two items.
                    state.scroll.requestScrollToItem(2 + selected.position)
                }
            }
            BasicTextField(
                value = query,
                onValueChange = {
                    state.query = it.take(120)
                    state.scroll.requestScrollToItem(1)
                },
                singleLine = true,
                textStyle = TextStyle(colors.ink, 16.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                    .background(colors.tile, RoundedCornerShape(14.dp))
                    .semantics { contentDescription = "Filter loaded tracks by song or artist" }
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Find a song or artist", style = TextStyle(quiet, 16.sp))
                        field()
                    }
                },
            )
        }
        if (matches.isEmpty()) {
            item("empty") { Text("No matches in the loaded tracks", style = TextStyle(quiet, 15.sp)) }
        }
        items(matches, key = { (index, track) -> "$index-${track.id}" }) { (index, track) ->
            val current = selected?.original == index
            Row(Modifier.fillMaxWidth().background(if (current) colors.tile else Color.Transparent).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Track options") {
                        focus.clearFocus(force = true)
                        selection = track
                    }.semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically) {
                    if (track.number.isNotBlank()) Text(track.number, Modifier.widthIn(min = 32.dp), TextStyle(quiet, 14.sp))
                    Column(Modifier.weight(1f)) {
                        if (current) Text("Current track", style = TextStyle(colors.accent, 14.sp, FontWeight.Bold))
                        Text(track.name, style = TextStyle(colors.ink, 16.sp, FontWeight.Medium))
                        if (track.explicit || track.unavailable) Note(listOfNotNull(
                            "Explicit".takeIf { track.explicit }, "Unavailable".takeIf { track.unavailable }).joinToString(" · "))
                        if (track.artists.isNotBlank()) {
                            Text(track.artists, style = TextStyle(quiet, 14.sp))
                        }
                    }
                    if (track.duration.isNotBlank()) {
                        Text(track.duration, Modifier.padding(start = 8.dp), TextStyle(quiet, 14.sp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                ShareLink("track", track.id, track.name)
            }
        }
    }
}
