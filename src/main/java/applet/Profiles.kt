package applet

import java.security.SecureRandom

/**
 * What this phone has noted about its sign-ins. [open] is empty when the notes don't say which one was
 * in use, and then only the person can say, even when there is just one. A sign-in that can't be read makes
 * [unread] true and stays as it is. [next] is the number a new one would take, or empty when none is left.
 */
internal class Profiles(val ready: List<Int>, val open: Int?, val next: Int?, val unread: Boolean) {
    /** Nothing was ever noted, so the first profile may be made. */
    val fresh get() = open == 0 && ready.isEmpty()
    /** Something is stored and it leads to no sign-in, even if only a setting is left. Any note written now could take its place. */
    val lost get() = !fresh && ready.isEmpty()

    companion object {
        private val slot = Regex("slot-(0|[1-9]\\d{0,5})")
        private const val LAST = 999_999
        private val handle = Regex("[0-9a-f]{32}")

        fun key(index: Int) = "slot-$index"
        fun create() = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        fun valid(value: Any?) = value is String && handle.matches(value)

        /** The count to note when [index] is opened, always one that can be read back. */
        fun count(index: Int, next: Int?) = maxOf(index + 1, next ?: LAST).coerceAtMost(LAST)

        /** [traces] says that something was stored here before, although [notes] may show nothing of it. */
        fun read(notes: Map<String, *>, traces: Boolean = false): Profiles {
            val slots = notes.keys.mapNotNull { slot.matchEntire(it)?.groupValues?.get(1)?.toInt() }.distinct().sorted()
            val ready = slots.filter { valid(notes[key(it)]) }
            val active = notes["active"]
            val count = notes["count"]
            val open = if (notes.isEmpty() && !traces) 0 else (active as? Int)?.takeIf { it in ready }
            val known = (count as? Int)?.takeIf { it in 1..LAST } ?: 1
            // A new profile never takes the number of one that is missing or can't be read.
            val next = maxOf(slots.maxOrNull()?.plus(1) ?: 0, known, (active as? Int)?.takeIf { it in 0..LAST }?.plus(1) ?: 0)
            // A number outside the range counts as one that can't be read, and so does every other broken name.
            val named = notes.keys.count { it.startsWith("slot-") }
            return Profiles(ready, open, next.takeIf { it <= LAST }, named != ready.size || notes.isEmpty() && traces)
        }
    }
}
