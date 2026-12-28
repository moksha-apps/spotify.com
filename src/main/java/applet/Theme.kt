package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import applet.android.R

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

@Composable internal fun TopicArt(index: Int) {
    val palette = listOf(0xff4e1430, 0xffa0322f, 0xffd8673f, 0xffeba985, 0xfff2d6c4, 0xfff6ebe0)
    Canvas(Modifier.size(54.dp)) {
        val edge = size.width
        val center = Offset(edge * if (index % 2 == 0) .32f else .68f, edge * if (index < 3) .38f else .62f)
        clipRect {
            for (band in 0..5) {
                drawCircle(Color(palette[(index + band) % palette.size]), edge * (1f - .17f * band), center)
            }
        }
    }
}
