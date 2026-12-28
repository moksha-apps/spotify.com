package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
    cachedOnly: Boolean = false, large: Boolean = false,
) {
    val store = LocalArtwork.current
    val surface = modifier.clip(if (round) CircleShape else colors.shape).background(colors.fog)
    val bitmap by produceState(store.cached(id, large) ?: store.cached(id), store, id, large, cachedOnly) {
        value = store.cached(id, large) ?: store.cached(id)
        if (!cachedOnly && id.isNotEmpty() && store.cached(id, large) == null) value = store.load(id, large) ?: value
    }
    Box(surface) {
        if (name.isNotEmpty()) {
            if (round) Initial(name) else if (bitmap == null) CategoryArt(name, name.hashCode(), Modifier.matchParentSize())
        }
        Crossfade(bitmap, Modifier.matchParentSize(), Motion.state(), label = "picture") { ready ->
            if (ready != null) Image(ready.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** People and artists without a picture show their first letter. */
@Composable private fun BoxScope.Initial(name: String) {
    BoxWithConstraints(Modifier.matchParentSize().background(colors.row), contentAlignment = Alignment.Center) {
        val letter = with(LocalDensity.current) { (maxWidth * .4f).toSp() }
        Text(name.trim().take(1).uppercase(), style = TextStyle(colors.accent, letter, FontWeight.Bold))
    }
}
