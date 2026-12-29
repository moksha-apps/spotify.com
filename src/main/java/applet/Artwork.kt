package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.*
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
) = Picture(id, modifier.size(size), name, round, cachedOnly, large)

@Composable internal fun Picture(
    id: String, modifier: Modifier, name: String = "", round: Boolean = false,
    cachedOnly: Boolean = false, large: Boolean = false, shape: Shape = if (round) CircleShape else colors.shape,
) {
    val store = LocalArtwork.current
    // Each address starts from its own picture, so the one before it is never taken for this one.
    var bitmap by remember(store, id, large) { mutableStateOf(store.cached(id, large) ?: store.cached(id)) }
    if (!cachedOnly && id.isNotEmpty()) LaunchedEffect(store, id, large) {
        if (store.cached(id, large) == null) store.load(id, large)?.let { bitmap = it } else bitmap = store.cached(id, large)
    }
    val shown = remember { Shown(bitmap?.asImageBitmap()) }
    LaunchedEffect(bitmap) { shown.show(bitmap?.asImageBitmap()) }
    // A picture that was taken away is gone in this very frame, before the effect above runs.
    val none = bitmap == null
    if (none) SideEffect { shown.clear() }
    val covered by remember(none) { derivedStateOf { !none && shown.covers } }
    val fog = colors.fog
    // Once the picture hides everything under it, only the picture is drawn.
    Box(modifier.clip(shape).drawWithContent {
        if (!covered) { drawRect(fog); drawContent() }
        if (!none) with(shown) { draw() }
    }) {
        if (name.isNotEmpty() && !covered) { if (round) Initial(name) else CategoryArt(name, name.hashCode(), Modifier.matchParentSize()) }
    }
}

/** The picture of one tile, and the one it is replacing while they fade. */
private class Shown(first: ImageBitmap?) {
    private var under by mutableStateOf<ImageBitmap?>(null)
    private var over by mutableStateOf(first)
    private var amount by mutableFloatStateOf(1f)
    private var source = first?.asAndroidBitmap()

    val covers get() = under?.hasAlpha == false || (over?.hasAlpha == false && amount == 1f)

    suspend fun show(next: ImageBitmap?) {
        if (next == null) return clear()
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

    fun clear() { source = null; under = null; over = null; amount = 1f }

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
@Composable private fun BoxScope.Initial(name: String) {
    BoxWithConstraints(Modifier.matchParentSize().background(colors.row), contentAlignment = Alignment.Center) {
        val letter = with(LocalDensity.current) { (maxWidth * .4f).toSp() }
        Text(name.trim().take(1).uppercase(), style = TextStyle(colors.accent, letter, FontWeight.Bold))
    }
}
