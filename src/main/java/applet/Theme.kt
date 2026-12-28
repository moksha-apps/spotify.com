package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import applet.android.R
import kotlin.math.sin

// Zen Maru Gothic (Latin subset, 400/500/700) carries every title, body and control
// label. IBM Plex Mono Regular is reserved for eyebrows, counts, times and code. Both are
// bundled under res/font so the welcome screen renders offline. Characters outside the Latin
// subset fall back to the platform typeface.
internal val Sans = FontFamily(
    Font(R.font.zen_maru_regular, FontWeight.Normal),
    Font(R.font.zen_maru_medium, FontWeight.Medium),
    Font(R.font.zen_maru_bold, FontWeight.Bold),
)
internal val Mono = FontFamily(Font(R.font.ibm_plex_mono, FontWeight.Normal))

internal enum class Theme(
    val label: String, val page: Color, val bar: Color, val tile: Color, val ink: Color,
    val muted: Color, val accent: Color, val onAccent: Color, val line: Color,
    val footer: Color, val red: Color,
) {
    Moksha("Moksha theme", Color.White, Color(0xfffbf7ef), Color(0xfff7f1e6), Color(0xff22100c),
        Color(0xff65585e), Color(0xff5e1a14), Color.White, Color(0x403c1828),
        Color(0xfff3ece0), Color(0xffa0322f)),
    Dark("Classic dark", Color(0xff121212), Color(0xff191919), Color(0xff282828), Color.White,
        Color(0xffbcbcbc), Color(0xff50e79a), Color(0xff101312), Color(0xff777777),
        Color(0xff191919), Color(0xffffb4ab));

    val shape get() = RoundedCornerShape(if (this == Moksha) 3.dp else 16.dp)
}

internal val LocalTheme = staticCompositionLocalOf { Theme.Moksha }
internal val colors: Theme @Composable get() = LocalTheme.current

// Every applet label funnels through here so the bundled family applies even when a call
// site builds its own TextStyle. A style that already names a family (the mono roles) keeps it.
@Composable internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    maxLines: Int = Int.MAX_VALUE,
) = BasicText(text, modifier, style.copy(fontFamily = style.fontFamily ?: Sans), maxLines = maxLines)

@Composable internal fun Title(value: String, modifier: Modifier = Modifier, size: Int = 22) {
    Text(value, modifier.semantics { heading() },
        TextStyle(colors.ink, size.sp, FontWeight.Bold, lineHeight = (size * 1.18f).sp))
}

@Composable internal fun Note(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, TextStyle(colors.muted, 15.sp, lineHeight = 23.sp))
}

// Uppercase mono eyebrow for section labels and the welcome banner.
@Composable internal fun Label(value: String, modifier: Modifier = Modifier, color: Color = colors.red) {
    Text(value.uppercase(), modifier,
        TextStyle(color, 11.sp, FontWeight.Medium, fontFamily = Mono, letterSpacing = 0.08.em))
}

@Composable internal fun Link(label: String, action: () -> Unit) {
    Box(Modifier.clickable(role = Role.Button, onClick = action).heightIn(min = 48.dp)
        .padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, style = TextStyle(colors.accent, 15.sp, FontWeight.Bold))
    }
}

@Composable internal fun FilterField(value: String, hint: String, update: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(colors.tile, colors.shape).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, { update(it.take(100)) }, Modifier.weight(1f)
            .heightIn(min = 48.dp).semantics { contentDescription = hint }.padding(vertical = 12.dp),
            singleLine = true, textStyle = TextStyle(colors.ink, 16.sp, fontFamily = Sans),
            cursorBrush = SolidColor(colors.accent),
            decorationBox = { field -> Box { if (value.isEmpty()) Note(hint); field() } })
        if (value.isNotEmpty()) Link("Clear") { update("") }
    }
}

@Composable internal fun Choices(options: List<String>, choice: String, select: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (label in options) {
            val chosen = label == choice
            Box(Modifier.semantics { selected = chosen }.clickable(role = Role.Button) { select(label) }
                .heightIn(min = 48.dp).padding(vertical = 6.dp).background(if (chosen) colors.accent else colors.bar, colors.shape)
                .border(1.dp, colors.line, colors.shape).padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = TextStyle(if (chosen) colors.onAccent else colors.ink, 15.sp,
                    if (chosen) FontWeight.Bold else FontWeight.Medium))
            }
        }
    }
}

@Composable internal fun Glyph(name: String, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24
        val stroke = 1.8f * unit
        fun line(x: Int, y: Int, endX: Int, endY: Int) = drawLine(tint, Offset(x * unit, y * unit),
            Offset(endX * unit, endY * unit), stroke, StrokeCap.Round)
        when (name) {
            "Home" -> {
                line(4,10,12,3); line(12,3,20,10); line(4,10,4,21); line(20,10,20,21)
                line(4,21,10,21); line(14,21,20,21); line(10,21,10,14); line(14,21,14,14); line(10,14,14,14)
            }
            "Search" -> {
                drawCircle(tint, 7 * unit, Offset(10 * unit,10 * unit), style = Stroke(stroke))
                line(15,15,21,21)
            }
            "Library" -> { line(4,4,4,20); line(10,4,10,20); line(15,5,20,20) }
            "Create" -> { line(4,12,20,12); line(12,4,12,20) }
            "Profile" -> {
                drawCircle(tint, 4 * unit, Offset(12 * unit,7 * unit), style = Stroke(stroke))
                drawArc(tint, 180f, 180f, false, Offset(3 * unit,14 * unit), Size(18 * unit,15 * unit), style = Stroke(stroke))
            }
            "Settings" -> {
                drawCircle(tint, 7.5f * unit, style = Stroke(stroke))
                drawCircle(tint, 3 * unit, style = Stroke(stroke))
                for (i in 0..7) {
                    val angle = i * Math.PI / 4
                    val radial = Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
                    drawLine(tint, center + radial * (8 * unit), center + radial * (10 * unit), stroke * 1.6f)
                }
            }
        }
    }
}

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
        "podcast" in n -> "rings"
        "audiobook" in n || "book" in n -> "bottle"
        "live" in n || "event" in n || "concert" in n -> "bars"
        "workout" in n || "energy" in n -> "bars"
        "new release" in n || "release" in n -> "flower"
        "made for you" in n || "mix" in n -> "sunrise"
        "focus" in n || "folk" in n || "acoustic" in n -> "peaks"
        "indie" in n || "jazz" in n -> "arch"
        "sleep" in n || "ambient" in n || "chill" in n -> "dunes"
        "music" in n -> "waves"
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
            var x = 0f
            val step = size.width / 18f
            while (x <= size.width) {
                lineTo(x, base + a * sin(x / size.width * 6.2832f * cycles + i * 1.4f))
                x += step
            }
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

/** Full-bleed native category artwork: a distinct geometric motif per name. */
@Composable internal fun CategoryArt(name: String, seed: Int, modifier: Modifier) {
    val palette = ArtPalettes[((seed % ArtPalettes.size) + ArtPalettes.size) % ArtPalettes.size]
    Canvas(modifier) {
        clipRect {
            when (motifFor(name)) {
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

/** Landscape browse tile: full-bleed artwork, a bottom scrim, and a white label. */
@Composable internal fun CategoryTile(label: String, seed: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(colors.shape)
            .clickable(role = Role.Button, onClickLabel = "Browse $label", onClick = onClick)
    ) {
        CategoryArt(label, seed, Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xcc17090c))
            )
        )
        Text(
            label,
            Modifier.align(Alignment.BottomStart).padding(12.dp),
            TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 2,
        )
    }
}
