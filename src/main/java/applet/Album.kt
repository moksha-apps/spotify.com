package applet

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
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

// Keep the filter in this composition only. Never save it in the Activity bundle.
internal class AlbumViewState {
    var query by mutableStateOf("")
    var finding by mutableStateOf(false); private set
    var order by mutableStateOf("Track order")
    val scroll = LazyListState()

    fun find(on: Boolean) { finding = on; query = "" }
}
