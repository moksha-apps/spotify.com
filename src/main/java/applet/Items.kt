package applet

import org.json.JSONObject

internal val collectionPath = Regex("/(?:(?:album|artist|track|episode|show|playlist|concert|folder|author|chapter)/[a-zA-Z0-9]{22}|user/(?![.]{1,2}(?:/|$))[a-zA-Z0-9_.-]{1,128}(?:/following|/followers)?|collection/(?:tracks|episodes)|genre/[a-zA-Z0-9_-]{1,80})")

/** One row Spotify has drawn on the page the applet is reading. */
internal data class Item(
    val title: String, val kind: String, val path: String, val section: String = "", val source: String = "",
    val art: String = "", val creator: String = "", val duration: String = "", val date: String = "",
    val explicit: Boolean = false, val unavailable: Boolean = false, val venue: String = "", val time: String = "",
    val activity: String = "", val heading: String = "", val profile: String = "", val owned: Boolean = false,
    val current: Boolean = false, val creatorLink: String = "", val albumLink: String = "", val album: String = "",
    val queueGroup: String = "", val byline: String = "", val cover: String = "", val details: String = "",
    val chapter: Boolean = false, val progress: String = "",
    /** When a release came out and what kind it is, as Spotify words it. */
    val release: String = "",
) {
    val id get() = path.substringAfterLast('/')
    val person get() = kind == "user" || kind == "artist" || kind == "author"
    val book get() = kind == "author" || section.contains("book", true)
    val length get() = if (duration.isBlank()) Int.MAX_VALUE else seconds(duration)

    /** The share of a chapter already heard, or null when Spotify shows none. */
    val heard get() = when {
        progress == "Completed" -> 1f
        progress.endsWith("%") -> progress.dropLast(1).toFloatOrNull()?.div(100f)
        else -> null
    }
    val note get() = listOf(
        if (chapter) progress else creator.ifBlank { if (kind in setOf("track", "episode", "concert")) "" else named(kind) },
        release, venue, time, if (unavailable) "Not available here" else "").filter { it.isNotBlank() }.joinToString(" · ")
}

internal fun named(kind: String) = when (kind) {
    "track" -> "Song"
    "user" -> "Profile"
    "genre" -> "Category"
    "collection" -> "Playlist"
    else -> kind.replaceFirstChar { it.uppercase() }
}

internal fun readItem(row: JSONObject): Item? {
    val path = row.optString("destination")
    val kind = path.removePrefix("/").substringBefore("/")
    if (!collectionPath.matches(path) || kind != row.optString("kind") || row.optString("title").isBlank()) return null
    return Item(row.getString("title"), kind, path, row.optString("section"), row.optString("source"),
        row.optString("art"), row.optString("artist"), row.optString("duration"), row.optString("date"),
        row.optBoolean("explicit"), row.optBoolean("unavailable"), row.optString("venue"), row.optString("time"),
        row.optString("activity"), row.optString("heading"), row.optString("profile"), row.optBoolean("owned"),
        row.optBoolean("current"), row.optString("creatorLink"), row.optString("albumLink"), row.optString("album"),
        row.optString("queueGroup"), row.optString("byline"), row.optString("cover"), row.optString("details"),
        row.optBoolean("chapter"), row.optString("progress"))
}

/** An offline copy keeps names and covers only, with no address to open. */
internal fun readKept(row: JSONObject): Item? = if (row.optString("title").isBlank()) null else
    Item(row.getString("title"), row.optString("kind"), "", art = row.optString("art"), creator = row.optString("artist"),
        duration = row.optString("duration"), heading = row.optString("heading"), explicit = row.optBoolean("explicit"))

/** What to say in place of a date added column, as Spotify words it. */
internal fun shortDate(value: String): String = runCatching {
    val parts = value.split("-").map { it.toInt() }
    val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    parts[2].toString() + " " + months[parts[1] - 1] + " " + parts[0]
}.getOrDefault("")
