package applet

import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

// Warm brand palettes (background, then three shape shades) rotated by tile position
// so adjacent category tiles never share a colour scheme.
private val ArtPalettes = listOf(
    listOf(Color(0xffd8673f), Color(0xffeba985), Color(0xff5e1a14), Color(0xff4e1430)),
    listOf(Color(0xff5e1a14), Color(0xffd8673f), Color(0xffeba985), Color(0xff4e1430)),
    listOf(Color(0xff4e1430), Color(0xffa0322f), Color(0xffd8673f), Color(0xffeba985)),
    listOf(Color(0xffa0322f), Color(0xffd8673f), Color(0xffeba985), Color(0xff4e1430)),
    listOf(Color(0xffeba985), Color(0xffd8673f), Color(0xff5e1a14), Color(0xff4e1430)),
    listOf(Color(0xff231a1d), Color(0xff5e1a14), Color(0xffd8673f), Color(0xffeba985)),
)

// Pick a distinct geometric motif for a category name. Known Spotify browse
// categories map to a hand-tuned motif; anything else hashes to one of the set.
private fun motifFor(name: String): String {
    val n = name.lowercase()
    return when {
        "podcast" in n || "episodes" in n -> "rings"
        "audiobook" in n || "book" in n -> "bottle"
        "live" in n || "event" in n || "concert" in n -> "bars"
        "workout" in n || "energy" in n -> "bars"
        "new release" in n || "release" in n -> "flower"
        "made for you" in n || "mix" in n -> "sunrise"
        "focus" in n || "folk" in n || "acoustic" in n -> "peaks"
        "indie" in n || "jazz" in n -> "arch"
        "sleep" in n || "ambient" in n || "chill" in n -> "dunes"
        "music" in n || "liked songs" in n -> "waves"
        else -> listOf("waves", "rings", "flower", "sunrise", "peaks", "arch", "dunes", "bars")[
            (name.hashCode() and 0x7fffffff) % 8]
    }
}

private fun DrawScope.waveField(c: List<Color>, baselines: List<Float>, amp: Float, cycles: Float) {
    baselines.forEachIndexed { i, frac ->
        val base = size.height * frac
        val a = size.height * amp
        val path = Path().apply {
            moveTo(0f, base)
            for (step in 0..18) lineTo(size.width * step / 18, base + a * sin(step / 18f * 6.2832f * cycles + i * 1.4f))
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        drawPath(path, c[1 + i % 3])
    }
}

private fun DrawScope.drawWaves(c: List<Color>) {
    drawRect(c[0]); waveField(c, listOf(0.34f, 0.52f, 0.70f), 0.10f, 1.3f)
}

private fun DrawScope.drawDunes(c: List<Color>) {
    drawRect(c[0]); waveField(c, listOf(0.40f, 0.58f, 0.76f), 0.05f, 0.8f)
}

private fun DrawScope.drawSunrise(c: List<Color>) {
    drawRect(c[0])
    drawCircle(c[2], size.width * 0.14f, Offset(size.width * 0.5f, size.height * 0.42f))
    waveField(c, listOf(0.56f, 0.74f), 0.07f, 1.0f)
}

private fun DrawScope.drawRings(c: List<Color>) {
    drawRect(c[0])
    val center = Offset(size.width * 0.40f, size.height * 0.56f)
    val maxR = size.minDimension * 1.05f
    for (i in 0 until 4) drawCircle(c[1 + i % 3], maxR * (1f - i * 0.23f), center)
    drawCircle(c[3], size.minDimension * 0.11f, Offset(size.width * 0.82f, size.height * 0.24f))
}

private fun DrawScope.drawBottle(c: List<Color>) {
    drawRect(c[0])
    drawRect(c[1], topLeft = Offset(0f, size.height * 0.80f), size = Size(size.width, size.height * 0.20f))
    val bw = size.width * 0.20f
    val bx = size.width * 0.28f
    drawRoundRect(c[3], topLeft = Offset(bx, size.height * 0.32f), size = Size(bw, size.height * 0.48f),
        cornerRadius = CornerRadius(bw * 0.22f))
    drawRect(c[3], topLeft = Offset(bx + bw * 0.32f, size.height * 0.18f), size = Size(bw * 0.36f, size.height * 0.16f))
    drawCircle(c[2], size.width * 0.11f, Offset(size.width * 0.66f, size.height * 0.60f))
}

private fun DrawScope.drawBars(c: List<Color>) {
    drawRect(c[0])
    val heights = listOf(0.45f, 0.72f, 0.34f, 0.88f, 0.55f, 0.96f)
    val n = heights.size
    val gap = size.width * 0.03f
    val bw = (size.width - gap * (n + 1)) / n
    heights.forEachIndexed { i, hf ->
        val bh = size.height * hf
        drawRect(c[1 + i % 3], topLeft = Offset(gap + i * (bw + gap), size.height - bh), size = Size(bw, bh))
    }
}

private fun DrawScope.drawFlower(c: List<Color>) {
    drawRect(c[0])
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val petalLen = size.minDimension * 0.46f
    val petalW = size.minDimension * 0.18f
    for (i in 0 until 8) {
        rotate(i * 45f, center) {
            drawOval(c[1].copy(alpha = 0.6f),
                topLeft = Offset(center.x - petalW / 2, center.y - petalLen),
                size = Size(petalW, petalLen))
        }
    }
    drawCircle(c[3], size.minDimension * 0.10f, center)
}

private fun DrawScope.drawPeaks(c: List<Color>) {
    drawRect(c[0])
    drawCircle(c[2], size.width * 0.09f, Offset(size.width * 0.74f, size.height * 0.30f))
    fun peak(cx: Float, half: Float, topY: Float, col: Color) {
        drawPath(Path().apply {
            moveTo(cx, topY); lineTo(cx - half, size.height); lineTo(cx + half, size.height); close()
        }, col)
    }
    peak(size.width * 0.34f, size.width * 0.34f, size.height * 0.30f, c[1])
    peak(size.width * 0.62f, size.width * 0.30f, size.height * 0.46f, c[3])
}

private fun DrawScope.drawArch(c: List<Color>) {
    drawRect(c[0])
    val center = Offset(size.width * 0.5f, size.height)
    val cols = listOf(c[1], c[2], c[3], c[1])
    cols.forEachIndexed { i, col -> drawCircle(col, size.width * (0.52f - i * 0.11f), center) }
}

/** One motif in one set of colours. */
internal data class Motif(private val shape: String, private val tones: Int) {
    val base get() = ArtPalettes[tones][0]

    fun DrawScope.paint() {
        val palette = ArtPalettes[tones]
        clipRect {
            when (shape) {
                "rings" -> drawRings(palette)
                "bottle" -> drawBottle(palette)
                "bars" -> drawBars(palette)
                "flower" -> drawFlower(palette)
                "sunrise" -> drawSunrise(palette)
                "peaks" -> drawPeaks(palette)
                "arch" -> drawArch(palette)
                "dunes" -> drawDunes(palette)
                else -> drawWaves(palette)
            }
        }
    }
}

internal fun motif(name: String, seed: Int) = Motif(motifFor(name), seed.mod(ArtPalettes.size))

/**
 * Motifs as pictures. Their curves are too much work for the graphics chip to repeat in every frame of a
 * scroll or a page change, so each is painted once per size, away from the thread that draws.
 */
internal object Painted {
    private val done = object : LruCache<Pair<Motif, IntSize>, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Pair<Motif, IntSize>, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(motif: Motif, size: IntSize): ImageBitmap? = done.get(motif to size)

    suspend fun paint(motif: Motif, size: IntSize): ImageBitmap = cached(motif, size) ?: withContext(Dispatchers.Default) {
        ImageBitmap(size.width, size.height).also { image ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), size.toSize()) { with(motif) { paint() } }
            image.prepareToDraw()
            done.put(motif to size, image)
        }
    }
}

/** Full-bleed native category artwork: a distinct geometric motif per name, with [over] on top of it. */
@Composable internal fun CategoryArt(name: String, seed: Int, modifier: Modifier, over: Brush? = null) {
    val motif = remember(name, seed) { motif(name, seed) }
    var room by remember { mutableStateOf(IntSize.Zero) }
    var image by remember(motif) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(motif, room) { if (room.width > 0 && room.height > 0) image = Painted.paint(motif, room) }
    Spacer(modifier.onSizeChanged { room = it }.drawBehind {
        val shown = image ?: Painted.cached(motif, IntSize(size.width.toInt(), size.height.toInt()))
        if (shown == null) drawRect(motif.base) else drawImage(shown, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        if (over != null) drawRect(over)
    })
}

/** The ribbons over a Blend: start, bend and middle height of each on a 200-wide square, its colour and its width. */
private val ribbons = listOf(
    listOf(4f, -21f, 0f, 1f, 8f), listOf(28f, -8f, 24f, 2f, 7f), listOf(52f, 34f, 48f, 3f, 9f), listOf(76f, 52f, 72f, 4f, 10f), listOf(100f, 75f, 96f, 1f, 13f),
    listOf(124f, 89f, 120f, 2f, 5f), listOf(148f, 119f, 144f, 3f, 10f), listOf(172f, 137f, 168f, 4f, 5f), listOf(196f, 159f, 192f, 1f, 12f),
)
private val ribbonColors = listOf(Color(0xfff6ebe0), Color(0xffeba985), Color(0xffd8673f), Color(0xffa0322f), Color(0xff4e1430))

@Composable internal fun Ribbons(modifier: Modifier) = Canvas(modifier) {
    val side = maxOf(size.width, size.height)
    val unit = side / 200f
    clipRect {
        translate((size.width - side) / 2, (size.height - side) / 2) {
            drawRect(Brush.verticalGradient(ribbonColors.take(2), 0f, side), size = Size(side, side))
            for ((from, bend, middle, color, width) in ribbons) drawPath(Path().apply {
                moveTo(0f, from * unit)
                quadraticTo(50 * unit, bend * unit, 100 * unit, middle * unit)
                quadraticTo(150 * unit, (2 * middle - bend) * unit, side, middle * unit)
            }, ribbonColors[color.toInt()], style = Stroke(width * unit))
        }
    }
}

private val scrim = Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xcc17090c))

/** Landscape browse tile: full-bleed artwork, a bottom scrim, and a white label. */
@Composable internal fun CategoryTile(label: String, seed: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(colors.shape)
            .press("Browse $label", action = onClick)
    ) {
        CategoryArt(label, seed, Modifier.matchParentSize(), scrim)
        Text(
            label,
            Modifier.align(Alignment.BottomStart).padding(12.dp),
            TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 2,
        )
    }
}
