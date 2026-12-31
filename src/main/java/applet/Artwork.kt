package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieHandler
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val maxBytes = 2 * 1024 * 1024
private val imageKey = Regex("[a-f0-9]{40}")

// One store per profile composition. No disk cache or browser session access.
internal class Artwork {
    private val reads = Semaphore(3)
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private var generation = 0
    val bytes get() = cache.size()

    fun clear(): Int {
        generation++
        val before = bytes
        cache.evictAll()
        return before - bytes
    }

    /** Lists read covers at list size. The full player and the picture page ask for the [large] one. */
    fun cached(id: String, large: Boolean = false): Bitmap? = cache.get(if (large) "$id+" else id)

    suspend fun load(id: String, large: Boolean = false): Bitmap? {
        if (!imageKey.matches(id)) return null
        val name = if (large) "$id+" else id
        cache.get(name)?.let { return it }
        val started = generation
        repeat(2) { attempt ->
            try {
                return reads.withPermit {
                    cache.get(name)?.let { return it }
                    val result = withContext(Dispatchers.IO) {
                        withTimeout(10_000) { fetch(id, if (large) 1024 else 384) }
                    }
                    currentCoroutineContext().ensureActive()
                    if (result != null && started == generation) cache.put(name, result)
                    result
                }
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
            } catch (_: IOException) {
                currentCoroutineContext().ensureActive()
            } catch (_: SecurityException) {
                return null
            }
            // Release the slot before backing off. Invalid responses never retry.
            if (attempt == 0) delay(1_500)
        }
        return null
    }

    private suspend fun fetch(id: String, limit: Int): Bitmap? {
        if (CookieHandler.getDefault() != null) return null
        val connection = URL("https://i.scdn.co/image/$id").openConnection() as HttpsURLConnection
        return coroutineScope {
            val download = async(Dispatchers.IO) { decode(connection, limit) }
            try {
                download.await()
            } finally {
                // A cancelled coroutine alone cannot interrupt a blocking socket read.
                connection.disconnect()
            }
        }
    }

    private suspend fun decode(connection: HttpsURLConnection, limit: Int): Bitmap? {
        currentCoroutineContext().ensureActive()
        connection.setRequestProperty("User-Agent", "Android Album Artwork")
        connection.connectTimeout = 4000
        connection.readTimeout = 5000
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "image/jpeg, image/png, image/webp")
        if (connection.responseCode != 200 || connection.contentLengthLong > maxBytes) return null
        val mime = connection.contentType?.substringBefore(';')?.trim()
        if (mime !in setOf("image/jpeg", "image/png", "image/webp")) return null
        val bytes = connection.inputStream.use { stream ->
            val buffer = ByteArray(16384)
            val output = ByteArrayOutputStream()
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..2048 || options.outHeight !in 1..2048 || options.outMimeType != mime) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) > limit * options.inSampleSize) {
            options.inSampleSize *= 2
        }
        currentCoroutineContext().ensureActive()
        // A hardware bitmap reaches the graphics memory here, not in the first frame that shows it.
        options.inPreferredConfig = Bitmap.Config.HARDWARE
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let { return it }
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { it.prepareToDraw() }
    }
}

internal val LocalArtwork = staticCompositionLocalOf<Artwork> { error("Missing profile artwork store") }

/**
 * A picture from the site at [size]. While it loads, and when there is none, the tile keeps its
 * shape: a flat tone, or quiet drawn artwork when [name] says what the row is.
 */
@Composable internal fun Cover(
    id: String, size: Dp, modifier: Modifier = Modifier, name: String = "", round: Boolean = false,
    cachedOnly: Boolean = false, large: Boolean = false,
) = Picture(id, modifier.size(size), name, round, cachedOnly, large, side = size)

/**
 * Everything here is one drawing, so a picture that arrives during a scroll is only drawn again and nothing
 * is built or measured for it. [side] is about how wide it shows.
 */
@Composable internal fun Picture(
    id: String, modifier: Modifier, name: String = "", round: Boolean = false,
    cachedOnly: Boolean = false, large: Boolean = false, shape: Shape = if (round) CircleShape else colors.shape, side: Dp = 360.dp,
) {
    val store = LocalArtwork.current
    val on = LocalMorph.current?.on
    // Each address starts from its own picture, so the one before it is never taken for this one.
    val turn = remember(store, id, large) { Turn(store.cached(id, large) ?: store.cached(id)) }
    val shown = remember { Shown(turn.first?.asImageBitmap()) }
    // A picture that was taken away is gone in this very frame, before the effect below runs.
    SideEffect { shown.turnTo(turn) }
    LaunchedEffect(turn, cachedOnly) {
        val fade = turn.first?.let { launch { shown.show(it.asImageBitmap()) } }
        val best = store.cached(id, large) ?: if (cachedOnly || id.isEmpty()) null else store.load(id, large)
        if (best == null) return@LaunchedEffect
        // A screen that is out of sight takes its pictures when it is seen again.
        if (on != null) snapshotFlow { on() }.first { it }
        fade?.cancelAndJoin()
        shown.show(best.asImageBitmap())
    }
    if (name.isNotEmpty() && !round && turn.first == null) {
        // Two sizes serve every tile, so the same few motifs are painted once and not once per layout.
        val wide = if (side <= 64.dp) 160 else 384
        LaunchedEffect(turn, name, wide) {
            // Most pictures are there sooner than this, and then nothing has to be painted for them.
            if (id.isNotEmpty() && !cachedOnly) delay(250)
            if (!shown.covers) shown.blank = Painted.paint(motif(name, name.hashCode()), IntSize(wide, wide))
        }
    }
    val fog = colors.fog
    val row = colors.row
    val ink = colors.accent
    val letters = if (round && name.isNotEmpty()) rememberTextMeasurer(1) else null
    // Once the picture hides everything under it, only the picture is drawn.
    Spacer(modifier.clip(shape).drawBehind {
        if (!shown.covers) {
            drawRect(if (letters == null) fog else row)
            if (letters != null) initial(letters, name, ink) else shown.blank?.let { fill(it, 1f) }
        }
        with(shown) { draw() }
    })
}

/** One address in one tile, and what was there for it at once. */
private class Turn(val first: Bitmap?)

/** The picture of one tile, and the one it is replacing while they fade. */
private class Shown(first: ImageBitmap?) {
    private var under by mutableStateOf<ImageBitmap?>(null)
    private var over by mutableStateOf(first)
    private var amount by mutableFloatStateOf(1f)
    private var source = first?.asAndroidBitmap()
    private var turn: Turn? = null
    /** What is drawn for the name while there is no picture. */
    var blank by mutableStateOf<ImageBitmap?>(null)

    val covers get() = under?.hasAlpha == false || (over?.hasAlpha == false && amount == 1f)

    suspend fun show(next: ImageBitmap) {
        // The change itself is one step. Only the fade can be cut short, and what comes next then replaces the newer picture.
        if (next.asAndroidBitmap() !== source) {
            source = next.asAndroidBitmap()
            under = over
            over = next
            amount = 0f
        }
        if (amount != 1f) animate(amount, 1f, animationSpec = Motion.state()) { now, _ -> amount = now }
        under = null
    }

    fun turnTo(next: Turn) {
        if (turn === next) return
        if (turn != null) { blank = null; if (next.first == null) clear() }
        turn = next
    }

    private fun clear() { source = null; under = null; over = null; amount = 1f }

    fun DrawScope.draw() {
        under?.let { fill(it, 1f) }
        over?.let { fill(it, amount) }
    }
}

/** Fills the box and keeps the proportions, cutting what is left over on two sides. */
private fun DrawScope.fill(image: ImageBitmap, alpha: Float) {
    val by = maxOf(size.width / image.width, size.height / image.height)
    withTransform({
        translate((size.width - image.width * by) / 2, (size.height - image.height * by) / 2)
        scale(by, by, Offset.Zero)
    }) { drawImage(image, alpha = alpha) }
}

/** People and artists without a picture show their first letter. */
private fun DrawScope.initial(letters: TextMeasurer, name: String, ink: Color) {
    val text = letters.measure(name.trim().take(1).uppercase(), TextStyle(ink, (size.width * .4f).toSp(), FontWeight.Bold, fontFamily = Sans))
    drawText(text, topLeft = Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2))
}
