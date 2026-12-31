package applet

internal data class AlbumSelection(val original: Int, val position: Int, val clearFilter: Boolean)

// Resolve the occurrence before filtering. Hiding one of two copies of
// the same recording does not make the other one the current track.
internal fun <T> albumSelection(
    ordered: List<IndexedValue<T>>, matches: List<IndexedValue<T>>,
    track: String?, clipped: Boolean, id: (T) -> String,
): AlbumSelection? {
    if (track == null || clipped) return null
    val row = ordered.singleOrNull { id(it.value) == track } ?: return null
    val index = matches.indexOf(row)
    return AlbumSelection(row.index, if (index < 0) ordered.indexOf(row) else index, index < 0)
}
