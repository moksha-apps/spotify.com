package applet

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal val LocalHands = staticCompositionLocalOf { Hands() }

/** What the person is doing with the screen right now. Work that would get in their way waits for [idle]. */
internal class Hands(private val clock: () -> Long = SystemClock::elapsedRealtime) : NestedScrollConnection {
    var down by mutableStateOf(false)
    private var fields by mutableIntStateOf(0)
    private var last = 0L

    /** No finger rests on the screen and no field has the cursor, whether or not a keyboard shows. */
    val free get() = !down && fields == 0

    fun touch() { last = clock() }

    fun typing(on: Boolean) { fields += if (on) 1 else -1; touch() }

    /** Every list passes its steps through here, also those it makes by itself after the finger left it. */
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { touch(); return Offset.Zero }

    /** Returns once nothing has happened for [quiet] milliseconds. That time starts now, not with an earlier touch. */
    suspend fun idle(quiet: Long, front: () -> Boolean = { true }) {
        touch()
        while (true) {
            if (!free || !front()) { snapshotFlow { free && front() }.first { it }; touch() }
            val left = last + quiet - clock()
            if (left <= 0) return
            delay(left)
        }
    }
}
