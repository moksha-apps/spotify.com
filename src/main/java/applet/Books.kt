package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class BookLink(val path: String, val title: String)

internal data class BookPage(
    val title: String,
    val authors: List<BookLink>,
    val rows: List<BookLink>,
    val sample: String,
)

internal fun readBook(data: JSONObject, author: Boolean): BookPage {
    fun links(key: String, limit: Int, kinds: Set<String>): List<BookLink> {
        val rows = data.getJSONArray(key)
        require(rows.length() <= limit)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val path = row.getString("path")
            val title = row.getString("title")
            require(collectionPath.matches(path) && path.split('/')[1] in kinds)
            require(title.isNotBlank() && title.length <= 160)
            BookLink(path, title)
        }.distinctBy { it.path }
    }
    val title = data.getString("title")
    require(title.isNotBlank() && title.length <= 160)
    val sample = data.optString("sample").takeIf { it in listOf("sample", "preview", "trailer") }.orEmpty()
    val authors = links("authors", if (author) 0 else 6, setOf("author"))
    val rows = if (author) links("rows", 32, setOf("show")) else links("rows", 100, setOf("chapter", "episode"))
    return BookPage(title, authors, rows, sample)
}

@Composable internal fun Books(
    path: String, page: BookPage?, loading: Boolean, scroll: LazyListState,
    filter: String, update: (String) -> Unit, follow: (BookLink) -> Unit,
    back: () -> Unit, reload: () -> Unit, visit: (PlayerPage?) -> Unit, returnStatus: String,
) {
    val author = path.startsWith("/author/")
    val heading = if (author) "Audiobooks" else "Chapters"
    val title = page?.title ?: if (author) "Author" else "Audiobook"
    val current = BookLink(path, title)
    var selected by remember(path, page) { mutableStateOf<BookLink?>(null) }
    selected?.let { link ->
        ConfirmVisit(link.title, "Opening Spotify can stop playback. Check availability there before playing.",
            { selected = null }) { visit(PlayerPage.Entry(link.path)) }
    }
    val rows = remember(page, filter) { page?.rows.orEmpty().filter { it.title.contains(filter.trim(), true) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
        Link("Back", back)
        LazyColumn(state = scroll, modifier = Modifier.weight(1f)) {
            item {
                Title(title)
                if (loading) Note("Checking Spotify…")
                else if (page == null) {
                    Note("Spotify didn’t confirm this page. Try again or check the listing in Spotify.")
                    Link("Retry", reload)
                }
            }
            if (page != null && page.authors.isNotEmpty()) {
                item { Title(if (page.authors.size == 1) "Author" else "Authors", size = 18) }
                items(page.authors, key = { it.path }) { credit ->
                    Link(credit.title) { follow(credit) }
                }
            }
            if (!loading) item {
                if (!author && page != null) {
                    if (page.sample.isNotEmpty()) Note("Spotify lists a " + page.sample + ". Full chapters may be locked.")
                    Note("For saved progress, open the book in Spotify and return to Library. Spotify must show your account and chapter progress.")
                }
                if (!author) Note("If Spotify offers Load more chapters, expand the list there and return to refresh the links.")
                if (returnStatus.isNotBlank()) Note(returnStatus)
                Link(if (author) "View author in Spotify" else "View book in Spotify") { selected = current }
                if (page != null) {
                    Title(heading, size = 20)
                    if (page.rows.isEmpty()) Note("No separate links appeared. Check Spotify for the full list.")
                    else {
                        FilterField(filter, if (author) "Find a book" else "Find a chapter", update)
                        Label(rows.size.toString() + " of " + page.rows.size + " loaded",
                            Modifier.padding(start = 10.dp, top = 4.dp, bottom = 8.dp), colors.muted)
                    }
                }
            }
            items(rows, key = { it.path }) { row ->
                Link(row.title) { if (author) follow(row) else selected = row }
            }
        }
    }
}
