package applet

fun main() {
    val kinds = listOf(SearchKind.Episodes, SearchKind.Books, SearchKind.Profiles, SearchKind.Genres)
    check(kinds.map { it.desktop } == listOf("episodes", "audiobooks", "users", "genres"))
    for (kind in kinds) {
        check(kind.acceptsPage("all") && kind.acceptsPage(kind.path))
        check(!kind.acceptsPage("album") && !kind.acceptsRow("track", "Song"))
        check(!kind.acceptsRow("show", "Podcast"))
        check(kind.acceptsRow("show", "Audiobook") == (kind == SearchKind.Books))
        check(kind.acceptsRow("episode", "Episode") == (kind == SearchKind.Episodes))
        check(kind.acceptsRow("genre", "Genre") == (kind == SearchKind.Genres))
        check(kind.acceptsRow("user", "Profile") == (kind == SearchKind.Profiles))
    }
    check(!SearchKind.Shows.acceptsPage("all"))
    check(SearchKind.Shows.acceptsPage("all", showFilter = true))
    check(!SearchKind.Shows.acceptsPage("artist", showFilter = true))
    check(!SearchKind.Shows.acceptsRow("episode", "Episode"))
    check(!SearchKind.Shows.acceptsRow("show", "Audiobook"))
    check(!SearchKind.Songs.acceptsPage("all"))
    println("Direct search filters passed")
}
