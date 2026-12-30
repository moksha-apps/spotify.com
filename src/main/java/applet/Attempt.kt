package applet

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** How long after the tap Spotify's button may still be pressed for it. */
internal const val PRESSABLE = 30_000L

/** How long after that press the item may take to show itself. */
private const val SHOWN = 12_000L

/** An answer that took longer says nothing about now. */
private const val FRESH = 1_500L

/**
 * What one page showed about playing, read without pressing anything. [now] is the clock of the document [page],
 * and [got] the phone's clock when the answer came. [element] is the one local element that plays [item].
 */
internal class Sight(reply: JSONObject, val got: Long) {
    val page: String = reply.optString("page")
    val now: Double = reply.optDouble("now")
    private val member = reply.optBoolean("member")
    private val output = reply.optString("output")
    private val neutral = output == "neutral"
    private val doubt = reply.optBoolean("doubt", true)
    private val sample: JSONObject? = reply.optJSONObject("sample")
    val element: String = sample?.optString("element").orEmpty()
    val item: String = sample?.optString("item").orEmpty()
    val at: Double = sample?.optDouble("at") ?: Double.NaN

    /** The page names an account and Spotify's neutral output, and nothing plays. A page that names no output is not this. */
    val quiet = member && neutral && !doubt && reply.optBoolean("idle")
    /**
     * The one control for the item stands ready and says that it plays it. A page without any player names no
     * output and doesn't contradict one either. A player that names nothing does.
     */
    val ready = member && (neutral || output == "none") && !doubt && reply.optBoolean("idle") && reply.optString("action") == "Play"
    /** One local element plays one item, and nothing speaks against it. */
    val plays = member && neutral && !doubt && element.isNotEmpty() && !at.isNaN()
}

/** Null when the page can't say, or only said it too late. */
internal suspend fun Session.sight(context: String, path: String, item: String?): Sight? {
    val ask = JSONObject().put("action", "sight").put("path", path)
    if (item != null) ask.put("item", item)
    return try {
        withTimeoutOrNull(FRESH) { Sight(control(context, "playback", ask, ControlJson, ControlJson), SystemClock.elapsedRealtime()) }
    } catch (stop: CancellationException) { throw stop } catch (_: Exception) { null }
}

/**
 * Follows [look] until [wanted] is seen to play in the document [page]: the same element moves on twice, with at
 * least 400 ms and at most [FRESH] between two looks. Null when that isn't seen, or something else is.
 */
internal suspend fun proof(page: String, wanted: String, live: () -> Boolean, look: suspend () -> Sight?): Sight? = withTimeoutOrNull(SHOWN) {
    var last: Sight? = null
    var moves = 0
    while (live()) {
        val now = look()
        if (now != null && now.page != page) return@withTimeoutOrNull null
        // Another item that plays by itself is an answer too, and not the one that was asked for.
        if (now?.plays == true && now.item != wanted) return@withTimeoutOrNull null
        val before = last
        when {
            now == null || !now.plays -> { last = null; moves = 0 }
            before == null || before.element != now.element || now.at < before.at || now.now - before.now > FRESH -> { last = now; moves = 0 }
            now.now - before.now >= 400 && now.at > before.at -> { last = now; if (++moves == 2) return@withTimeoutOrNull now }
        }
        delay(450)
    }
    null
}

private val lock = Mutex()

/**
 * The one start that may be under way. Its key is on the phone before anything is sent, and goes once it is
 * certain what came of it. What is still there after that was never confirmed: nothing sends it again, and
 * nothing else starts until the person says that they looked. It names neither the account nor the song.
 */
internal class Attempts(private val open: () -> SharedPreferences) {
    /** A start is kept, as far as the last look at the notes says. */
    var left by mutableStateOf(false); private set
    /** The names of what was kept at that look. */
    var names: Set<String> = emptySet(); private set

    /** Whether a start is kept. Notes that can't be read may hold one. */
    suspend fun kept() = notes { true }.let { left }

    private fun note(key: Submission) = JSONObject().put("context", key.context).put("command", key.command)
        .put("target", key.target).put("submissionId", key.submissionId).put("attemptId", key.attemptId)
        .put("beforeRevision", key.beforeRevision).toString()

    /**
     * Keeps [key]. False when another start is kept, or when this one isn't certain to be on the phone, alone and
     * unchanged. Nothing may be sent then.
     */
    suspend fun begin(key: Submission) = notes { store ->
        store.all.isEmpty() && store.edit().putString(key.attemptId, note(key)).commit() && open().all == mapOf(key.attemptId to note(key))
    }

    /** It is certain what came of [key]. Only its own note goes, and only while it still says what was written for it. */
    suspend fun end(key: Submission) = notes { store ->
        store.all[key.attemptId] == note(key) && store.edit().remove(key.attemptId).commit()
    }

    /** The person looked for themselves, at the starts named [seen]. One that was kept since stays. */
    suspend fun reviewed(seen: Set<String>) = notes { store ->
        store.edit().also { edit -> seen.forEach(edit::remove) }.commit()
    }

    private suspend fun notes(work: (SharedPreferences) -> Boolean) = withContext(NonCancellable) { lock.withLock {
        val (done, more) = withContext(Dispatchers.IO) {
            runCatching { work(open()) }.getOrDefault(false) to runCatching { open().all.keys.toSet() }.getOrNull()
        }
        names = more.orEmpty()
        left = more?.isEmpty() != true
        done
    } }
}
