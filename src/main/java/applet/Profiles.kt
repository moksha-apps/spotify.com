package applet

import java.security.SecureRandom

/**
 * What this phone has noted about its sign-ins. [open] is empty when the notes don't say which one was
 * in use, and then only the person can say, even when there is just one. A sign-in that can't be read makes
 * [unread] true and stays as it is.
 */
internal class Profiles(val ready: List<Int>, val open: Int?, val next: Int, val unread: Boolean) {
    /** Nothing was ever noted, so the first profile may be made. */
    val fresh get() = open == 0 && ready.isEmpty()

    companion object {
        private val slot = Regex("slot-(\\d{1,6})")
        private val handle = Regex("[0-9a-f]{32}")

        fun key(index: Int) = "slot-$index"
        fun create() = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        fun valid(value: Any?) = value is String && handle.matches(value)

        /** [traces] says that something was stored here before, although [notes] may show nothing of it. */
        fun read(notes: Map<String, *>, traces: Boolean = false): Profiles {
            val slots = notes.keys.mapNotNull { slot.matchEntire(it)?.groupValues?.get(1)?.toInt() }.distinct().sorted()
            val ready = slots.filter { valid(notes[key(it)]) }
            val active = notes["active"]
            val count = notes["count"]
            val open = if (notes.isEmpty() && !traces) 0 else (active as? Int)?.takeIf { it in ready }
            val known = (count as? Int)?.takeIf { it in 1..999_999 } ?: 1
            // A new profile never takes the number of one that is missing or can't be read.
            val next = maxOf(slots.maxOrNull()?.plus(1) ?: 0, known, (active as? Int)?.takeIf { it in 0..999_999 }?.plus(1) ?: 0)
            return Profiles(ready, open, next, slots.size != ready.size || notes.isEmpty() && traces)
        }
    }
}
