package applet

fun main() {
    val sorted = listOf("c", "a", "b").withIndex().sortedBy { it.value }
    fun selection(id: String?, filter: List<IndexedValue<String>>, clipped: Boolean = false) =
        albumSelection(sorted, filter, id, clipped) { it }
    check(selection("b", sorted) == AlbumSelection(2, 1, false))
    check(selection("b", sorted.drop(1)) == AlbumSelection(2, 0, false))
    check(selection("b", sorted.take(1)) == AlbumSelection(2, 1, true))
    check(selection("b", sorted, true) == null)
    check(selection(null, sorted) == null)
    check(selection("other", sorted) == null)
    val duplicates = listOf("a", "b", "a").withIndex().toList()
    check(albumSelection(duplicates, duplicates.take(1), "a", false) { it } == null)
    println("Album selection checks passed")
}
