package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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

internal data class Track(val number: String, val name: String, val artists: String, val duration: String)
internal data class Album(val title: String, val artist: String, val tracks: List<Track>)

private fun decodeAlbum(json: String): Album? {
    val raw = Bindings.Row_catalogue(json).field_album
    if (raw.isBlank()) return null
    val album = JSONObject(raw)
    val rows = album.getJSONArray("tracks")
    val tracks = List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        Track(row.getString("number"), row.getString("name"), row.getString("artists"), row.getString("duration"))
    }
    return Album(album.getString("title"), album.getString("byline"), tracks)
}

internal suspend fun Session.observeAlbum(update: (Album?) -> Unit) {
    val query = Query("main", "catalogue", emptyMap(), "memory", listOf("album"), "memory")
    observe(query, Bounds(0, 1), ::decodeAlbum).use { subscription ->
        subscription.states.collect { state ->
            if (state is FeedState.Failed) error("Album unavailable")
            update((state as? FeedState.Rows)?.takeUnless { it.cached }?.items?.firstOrNull()?.value)
        }
    }
}

@Composable internal fun AlbumDetails(album: Album) {
    val quiet = Color(0xffb7c1bb)
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        BasicText(album.title, Modifier.semantics { heading() }, TextStyle(Color.White, 26.sp, FontWeight.Bold))
        BasicText(album.artist, style = TextStyle(quiet, 16.sp))
        BasicText("Tracks loaded by Spotify", Modifier.padding(vertical = 16.dp), TextStyle(quiet, 14.sp))
        for (track in album.tracks) {
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                BasicText(track.number, Modifier.widthIn(min = 32.dp), TextStyle(quiet, 14.sp))
                Column(Modifier.weight(1f)) {
                    BasicText(track.name, style = TextStyle(Color.White, 16.sp, FontWeight.Medium))
                    if (track.artists.isNotBlank()) BasicText(track.artists, style = TextStyle(quiet, 14.sp))
                }
                BasicText(track.duration, Modifier.padding(start = 12.dp), TextStyle(quiet, 14.sp))
            }
        }
    }
}
