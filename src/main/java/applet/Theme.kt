package applet

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    /** Selected rows and pressed list items. */
    val row: Color,
    /** Skeletons, empty covers and switched-off controls. */
    val fog: Color,
    val hairline: Color,
) {
    Moksha("Moksha theme", Color.White, Color(0xfffbf7ef), Color(0xfff7f1e6), Color(0xff22100c),
        Color(0xff65585e), Color(0xff5e1a14), Color.White, Color(0x403c1828),
        Color(0xfff3ece0), Color(0xffa0322f), Color(0xfff1e8da), Color(0xffe9e1d1), Color(0x1f3c1828)),
    Dark("Classic dark", Color(0xff121212), Color(0xff191919), Color(0xff282828), Color.White,
        Color(0xffbcbcbc), Color(0xff50e79a), Color(0xff101312), Color(0xff777777),
        Color(0xff191919), Color(0xffffb4ab), Color(0xff242424), Color(0xff333333), Color(0xff333333));

    val shape get() = RoundedCornerShape(if (this == Moksha) 3.dp else 8.dp)
}

/** The player and its sheets are always night, whichever theme the pages use. */
internal object Night {
    val page = Color(0xff231a1d); val bar = Color(0xff33272b); val text = Color(0xfffbf7ef)
    val muted = Color(0xffb9a9a7); val line = Color(0x33fbf7ef); val accent = Color(0xffecc6a0)
    val onAccent = Color(0xff231a1d)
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
    onLayout: ((TextLayoutResult) -> Unit)? = null,
) = BasicText(text, modifier, style.copy(fontFamily = style.fontFamily ?: Sans), onTextLayout = onLayout, maxLines = maxLines,
    overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis)

/** The type scale. Every size on a page comes from here. */
@Composable internal fun body(color: Color = colors.ink, weight: FontWeight = FontWeight.Normal) =
    TextStyle(color, 15.sp, weight, lineHeight = 22.sp)
@Composable internal fun small(color: Color = colors.muted, weight: FontWeight = FontWeight.Normal) =
    TextStyle(color, 13.sp, weight, lineHeight = 18.sp)
@Composable internal fun mono(color: Color = colors.muted) =
    TextStyle(color, 12.sp, fontFamily = Mono)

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

@Composable internal fun Link(label: String, modifier: Modifier = Modifier, action: () -> Unit) {
    Box(modifier.press(null, action = action).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, style = TextStyle(colors.accent, 15.sp, FontWeight.Bold))
    }
}
