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
import androidx.compose.foundation.text.BasicText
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
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import org.json.JSONObject

internal data class Credit(val id: String, val name: String)
internal data class Track(val id: String, val number: String, val name: String, val duration: String, val credits: List<Credit>) {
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
            })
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

// Keep the filter in this composition only. Never save it in the Activity bundle.
internal class AlbumViewState {
    var query by mutableStateOf("")
    val scroll = LazyListState()
}

@Composable internal fun ShareLink(kind: String, id: String, title: String) {
    if (!id.matches(Regex("[A-Za-z0-9]{22}")) || kind !in setOf("album", "track", "artist", "episode")) return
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
        BasicText("Share", style = TextStyle(Color(0xff50e79a), 14.sp, FontWeight.Medium))
    }
}

@Composable internal fun TrackPrompt(track: Track, visited: Boolean, dismiss: () -> Unit, nativeArtist: Boolean, artist: (Credit) -> Unit, open: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(Color(0xff19211d), RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp)) {
            BasicText(track.name, Modifier.semantics { heading() },
                TextStyle(Color.White, 22.sp, FontWeight.Bold))
            if (track.artists.isNotBlank()) BasicText(track.artists,
                Modifier.padding(top = 4.dp), TextStyle(Color(0xffb7c1bb), 16.sp))
            val notice = if (visited && nativeArtist) "Opening the track can stop playback. Artist releases open separately."
                else if (visited && track.credits.isEmpty()) "Opening the track can stop playback. Choose Play in Spotify."
                else if (visited) "Opening a track or artist reloads Spotify and can stop playback. Choose Play in Spotify."
                else "Open the player first to check playback. Return here to open the track."
            BasicText(notice, Modifier.padding(vertical = 18.dp), TextStyle(Color.White, 16.sp))
            Box(Modifier.fillMaxWidth().background(Color(0xff50e79a), RoundedCornerShape(28.dp))
                .clickable(role = Role.Button, onClick = open).heightIn(min = 50.dp).padding(12.dp),
                contentAlignment = Alignment.Center) {
                BasicText(if (visited) "Open track" else "Open Spotify player",
                    style = TextStyle(Color(0xff101312), 16.sp, FontWeight.Bold))
            }
            if (visited || nativeArtist) for (credit in track.credits) {
                Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { artist(credit) }
                    .heightIn(min = 50.dp), contentAlignment = Alignment.Center) {
                    BasicText(if (nativeArtist) "Releases by ${credit.name}" else "View ${credit.name} in Spotify", style = TextStyle(Color(0xff50e79a), 16.sp))
                }
            }
            Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = dismiss).heightIn(min = 50.dp),
                contentAlignment = Alignment.Center) {
                BasicText("Cancel", style = TextStyle(Color.White, 16.sp))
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
    val quiet = Color(0xffb7c1bb)
    val query = state.query
    val matches = remember(album.tracks, query) {
        val term = query.trim()
        album.tracks.withIndex().filter { (_, track) ->
            track.name.contains(term, ignoreCase = true) || track.artists.contains(term, ignoreCase = true)
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = state.scroll) {
        item("album") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (album.art.isNotBlank()) {
                    Cover(album.art, 92.dp, expandable = true)
                    Spacer(Modifier.width(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    BasicText(album.title, Modifier.semantics { heading() }, TextStyle(Color.White, 26.sp, FontWeight.Bold))
                    if (album.artist.isNotEmpty()) {
                        BasicText(album.artist, Modifier.padding(top = 5.dp), TextStyle(quiet, 16.sp))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(if (album.clipped) "First ${album.tracks.size} tracks · More in Spotify"
                    else "${album.tracks.size} tracks loaded · Full list in Spotify", Modifier.weight(1f),
                    TextStyle(quiet, 14.sp))
                ShareLink("album", album.id, album.title)
            }
        }
        item("filter") {
            BasicTextField(
                value = query,
                onValueChange = {
                    state.query = it.take(120)
                    state.scroll.requestScrollToItem(1)
                },
                singleLine = true,
                textStyle = TextStyle(Color.White, 16.sp),
                cursorBrush = SolidColor(Color(0xff50e79a)),
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                    .background(Color(0xff252c29), RoundedCornerShape(14.dp))
                    .semantics { contentDescription = "Filter loaded tracks by song or artist" }
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) BasicText("Find a song or artist", style = TextStyle(quiet, 16.sp))
                        field()
                    }
                },
            )
        }
        if (matches.isEmpty()) {
            item("empty") { BasicText("No matches in the loaded tracks", style = TextStyle(quiet, 15.sp)) }
        }
        items(matches, key = { (index, track) -> "$index-${track.id}" }) { (_, track) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Track options") {
                        focus.clearFocus(force = true)
                        selection = track
                    }.semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically) {
                    if (track.number.isNotBlank()) BasicText(track.number, Modifier.widthIn(min = 32.dp), TextStyle(quiet, 14.sp))
                    Column(Modifier.weight(1f)) {
                        BasicText(track.name, style = TextStyle(Color.White, 16.sp, FontWeight.Medium))
                        if (track.artists.isNotBlank()) {
                            BasicText(track.artists, style = TextStyle(quiet, 14.sp))
                        }
                    }
                    if (track.duration.isNotBlank()) {
                        BasicText(track.duration, Modifier.padding(start = 8.dp), TextStyle(quiet, 14.sp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                ShareLink("track", track.id, track.name)
            }
        }
    }
}
