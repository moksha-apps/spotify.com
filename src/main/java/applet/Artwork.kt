package applet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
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

    fun cached(id: String) = cache.get(id)

    suspend fun load(id: String): Bitmap? {
        if (!imageKey.matches(id)) return null
        cache.get(id)?.let { return it }
        val started = generation
        repeat(2) { attempt ->
            try {
                return reads.withPermit {
                    cache.get(id)?.let { return it }
                    val result = withContext(Dispatchers.IO) {
                        withTimeout(10_000) { fetch(id) }
                    }
                    currentCoroutineContext().ensureActive()
                    if (result != null && started == generation) cache.put(id, result)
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

    private suspend fun fetch(id: String): Bitmap? {
        if (CookieHandler.getDefault() != null) return null
        val connection = URL("https://i.scdn.co/image/$id").openConnection() as HttpsURLConnection
        return coroutineScope {
            val download = async(Dispatchers.IO) { decode(connection) }
            try {
                download.await()
            } finally {
                // A cancelled coroutine alone cannot interrupt a blocking socket read.
                connection.disconnect()
            }
        }
    }

    private suspend fun decode(connection: HttpsURLConnection): Bitmap? {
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
        while (maxOf(options.outWidth, options.outHeight) > 384 * options.inSampleSize) {
            options.inSampleSize *= 2
        }
        currentCoroutineContext().ensureActive()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { it.prepareToDraw() }
    }
}

internal val LocalArtwork = staticCompositionLocalOf<Artwork> { error("Missing profile artwork store") }

@Composable internal fun Cover(id: String, size: Dp, expandable: Boolean = false, cachedOnly: Boolean = false) {
    val store = LocalArtwork.current
    val surface = Modifier.size(size).clip(RoundedCornerShape(6.dp)).background(colors.tile)
    key(store, id, cachedOnly) {
        val bitmap by produceState(store.cached(id)) { if (!cachedOnly && value == null) value = store.load(id) }
        val ready = bitmap
        if (ready == null) Box(surface)
        else if (!expandable) Image(ready.asImageBitmap(), null, surface, contentScale = ContentScale.Crop)
        else {
            var expanded by remember { mutableStateOf(false) }
            Image(ready.asImageBitmap(), "Enlarge album cover",
                surface.clickable(role = Role.Button) { expanded = true }, contentScale = ContentScale.Crop)
            if (expanded) Dialog(onDismissRequest = { expanded = false }) {
                Image(ready.asImageBitmap(), "Close album cover",
                    Modifier.fillMaxWidth().aspectRatio(1f).clickable(role = Role.Button) { expanded = false })
            }
        }
    }
}
