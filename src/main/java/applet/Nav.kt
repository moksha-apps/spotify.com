package applet

import android.net.Uri
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*

internal sealed class PlayerPage(val path: String) {
    class Destination(path: String) : PlayerPage(path.also {
        require(it in setOf("/", "/search", "/collection", "/content-feed", "/recently-played", "/settings", "/concerts", "/queue"))
    })
    class Entry(path: String) : PlayerPage(path.also { require(collectionPath.matches(it)) })
    class Chapter(id: String, seconds: Int) : PlayerPage("/episode/" +
        id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) } + "?t=" + seconds.also { require(it in 0..86399) })
    class Artist(id: String) : PlayerPage("/artist/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Song(id: String) : PlayerPage("/track/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Release(id: String) : PlayerPage("/album/" + id.also { require(it.matches(Regex("[A-Za-z0-9]{22}"))) })
    class Profile(id: String) : PlayerPage("/user/" + id.also {
        require(it.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && it != "." && it != "..")
    })
    class Search(val term: String, val kind: SearchKind, val keepPlayer: Boolean = false) : PlayerPage("/search/" + (if (kind == SearchKind.All || kind.mixedFallback) "" else kind.path + "/") + Uri.encode(term.also {
        require(it.isNotBlank() && it != "." && it != ".." && it.length <= 90)
    })) {
        val mobilePath = "/search/" + (if (kind.mixedFallback) "all" else kind.path) + "/" + Uri.encode(term)
        val desktopPath = "/search/" + Uri.encode(term) + if (kind.desktop.isEmpty()) "" else "/" + kind.desktop
    }
}

internal val spotifyId = Regex("[A-Za-z0-9]{22}")

/** Lists every account has, so their names tell nothing about anyone. */
internal val shared = mapOf("/collection/tracks" to "Liked Songs", "/collection/episodes" to "Your Episodes")

/** One opened screen. It keeps its scroll, filter and loaded details while it is in the stack. */
internal class Place(val path: String, title: String = "", art: String = "", byline: String = "",
    /** Whose lists were open when this was. Its name is theirs, and shows to nobody else. */
    val who: String? = null) {
    var title by mutableStateOf(title)
    var art by mutableStateOf(art)
    var byline by mutableStateOf(byline)
    val kind = path.removePrefix("/").substringBefore('/')
    val id = path.substringAfterLast('/')
    val scroll = LazyListState()
    val view = AlbumViewState()
    /** What was typed in this screen's own field, and what of it was asked for. They stay while the screen itself is covered. */
    var term by mutableStateOf("")
    var asked by mutableStateOf("")
    /** Later places have higher numbers, which says whether a change of screen goes forward. */
    var order = 0

    var album by mutableStateOf<Album?>(null)
    var artist by mutableStateOf<Discography?>(null)
    var show by mutableStateOf<Show?>(null)
    var notes by mutableStateOf<Notes?>(null)
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    /** Why Spotify's page could not be read, when the page itself says so. */
    var reason by mutableStateOf("")
    var book by mutableStateOf(kind == "author")
    /** Another layout of the same page may list what this one hides. */
    var alternate by mutableStateOf(false)
    var desktop = false
    /** How the page of all releases is sorted and drawn. */
    val look = ListView()
    /** The shelf of the artist page that has the screen to itself. Empty for none. */
    var part by mutableStateOf("")
    /** The one kind of release the artist page lists. Empty means all. */
    var release by mutableStateOf("")
    /** The artist page shows all its popular songs, not only the first five. */
    var songs by mutableStateOf(false)

    /** Somebody else is here now, and finds the screen as it opens. */
    fun forget() {
        term = ""
        asked = ""
        view.find(false)
        look.forget()
    }

    /** These have public details, which load without touching the player. */
    val public get() = kind in setOf("album", "artist", "show", "episode", "author") && spotifyId.matches(id)
    val filled get() = album != null || artist != null || show != null || notes != null
}

internal enum class Tab(val label: String, val icon: Icon) {
    Home("Home", Icon.Home), Search("Search", Icon.Search), Library("Library", Icon.Library);

    /** The Spotify page this tab reads, if it needs one. */
    val path get() = when (this) { Home -> "/"; Library -> "/collection"; else -> null }
}

/** Going back this far is rare, and each place keeps its loaded details. */
private const val DEEPEST = 20

/** Each tab keeps its own stack, so leaving and coming back lands on the same screen. */
internal class Trail {
    var tab by mutableStateOf(Tab.Home); private set
    private val stacks = Tab.entries.associateWith { mutableStateListOf<Place>() }

    val stack: List<Place> get() = stacks.getValue(tab)
    val top get() = stack.lastOrNull()
    val under get() = stack.getOrNull(stack.size - 2)
    val path get() = top?.path ?: tab.path

    fun open(place: Place) {
        if (top?.path == place.path) return
        place.order = ++opened
        val list = stacks.getValue(tab)
        list.add(place)
        if (list.size > DEEPEST) list.removeAt(0)
    }

    private var opened = 0
    val places get() = stacks.values.flatten()
    /** Every address the person can come back to. */
    val paths get() = stacks.flatMap { (tab, list) -> list.map { it.path } + listOfNotNull(tab.path) }.toSet()

    fun back(): Boolean {
        if (stack.isEmpty()) {
            if (tab == Tab.Home) return false
            choose(Tab.Home)
            return true
        }
        stacks.getValue(tab).removeAt(stack.lastIndex)
        return true
    }

    fun choose(next: Tab) { tab = next }

    fun root() { stacks.getValue(tab).clear() }
    fun clear() { stacks.values.forEach { it.clear() } }
}
