package applet

internal enum class SearchKind(val path: String, val label: String, val hint: String, val desktop: String) {
    All("all", "All", "What do you want to hear?", ""),
    Songs("track", "Songs", "Song or artist", "tracks"),
    Artists("artist", "Artists", "Artist name", "artists"),
    Playlists("playlist", "Playlists", "Playlist name", "playlists"),
    Albums("album", "Albums", "Album or artist", "albums"),
    Shows("show", "Podcasts & Shows", "Podcast or show", "shows"),
    Episodes("episode", "Episodes", "Episode title", "episodes"),
    Books("book", "Audiobooks", "Book title or author", "audiobooks"),
    Profiles("user", "Profiles", "Profile name", "users"),
    Genres("genre", "Genres & moods", "Genre or mood", "genres");

    // Some filters only appear on the desktop site. The mobile site can
    // return a mixed list, which still needs type checks on every row.
    val mixedFallback get() = this == Episodes || this == Books || this == Profiles || this == Genres

    fun acceptsPage(category: String, showFilter: Boolean = false) =
        this == All || path == category || (category == "all" && (mixedFallback || (this == Shows && showFilter)))

    fun acceptsRow(type: String, byline: String): Boolean {
        val book = type == "show" && byline == "Audiobook"
        return when (this) {
            All -> true
            Books -> book
            Shows -> type == "show" && !book
            else -> type == path
        }
    }
}
