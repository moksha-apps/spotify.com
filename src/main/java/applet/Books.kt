package applet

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
