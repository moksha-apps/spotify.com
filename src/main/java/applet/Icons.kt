package applet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The icon set: 24 by 24, one 1.8 line, round ends. A few marks are solid by nature. */
internal enum class Icon(private val line: String, private val solid: String = "") {
    Home("M4 10.5 12 4l8 6.5V20h-5.5v-6h-5v6H4z"),
    Search("M11 4a7 7 0 1 0 0 14a7 7 0 0 0 0-14zM16 16l4.5 4.5"),
    Library("M5 4v16M10 4v16M14.5 4.8 19.5 19.6"),
    Plus("M12 5v14M5 12h14"),
    Minus("M5 12h14"),
    Back("M19 12H5M11 6l-6 6 6 6"),
    Close("M6 6l12 12M18 6 6 18"),
    Down("M6 9.5l6 6 6-6"),
    Up("M6 14.5l6-6 6 6"),
    Forward("M9.5 6l6 6-6 6"),
    More("", "M12 4.2a1.7 1.7 0 1 0 0 3.4a1.7 1.7 0 0 0 0-3.4zM12 10.3a1.7 1.7 0 1 0 0 3.4a1.7 1.7 0 0 0 0-3.4zM12 16.4a1.7 1.7 0 1 0 0 3.4a1.7 1.7 0 0 0 0-3.4z"),
    Check("M5 12.5l4.5 4.5L19 7.5"),
    Select("M5 4.5h14a.5.5 0 0 1 .5.5v14a.5.5 0 0 1-.5.5H5a.5.5 0 0 1-.5-.5V5a.5.5 0 0 1 .5-.5zM8 12.3l2.8 2.8L16 9.5"),
    Play("", "M7.5 4.8v14.4L19.5 12z"),
    Pause("", "M7 5h3.6v14H7zM13.4 5H17v14h-3.6z"),
    Previous("M6.5 5.5v13", "M18.5 5.5v13L8.5 12z"),
    Next("M17.5 5.5v13", "M5.5 5.5v13l10-6.5z"),
    Shuffle("M4 7h3.5l8 10H20M4 17h3.5l2.4-3M13 9.5 15.5 7H20M17.5 4.5 20 7l-2.5 2.5M17.5 14.5 20 17l-2.5 2.5"),
    Repeat("M5 11V9a2.5 2.5 0 0 1 2.5-2.5H19M16.5 4 19 6.5 16.5 9M19 13v2a2.5 2.5 0 0 1-2.5 2.5H5M7.5 20 5 17.5 7.5 15"),
    RepeatOne("M5 11V9a2.5 2.5 0 0 1 2.5-2.5H19M16.5 4 19 6.5 16.5 9M19 13v2a2.5 2.5 0 0 1-2.5 2.5H5M7.5 20 5 17.5 7.5 15M11 10.8l1.3-.8v4"),
    Device("M4 6h9v12H4zM16 9.5h4.5V18H16zM18.2 12.6v.1M7 18h3"),
    Phone("M7.5 3.5h9v17h-9zM11 17.6h2"),
    Speaker("M6.5 3.5h11v17h-11zM12 11a3 3 0 1 0 0 6a3 3 0 0 0 0-6zM12 7v.1"),
    Volume("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11"),
    Queue("M4 6h16M4 11h16M4 16h9M17 14v6l4-3z"),
    Lyrics("M14.5 4a4 4 0 1 0 0 8a4 4 0 0 0 0-8zM11 9.8 4.5 17.6l1.9 1.9 7.8-6.5M7 20.5h11"),
    Quote("M4 5h16v11.5h-9L6.5 20v-3.5H4zM8 9h8M8 12.5h5"),
    Chapters("M9 6h11M9 12h11M9 18h11M4.5 6h.1M4.5 12h.1M4.5 18h.1"),
    Info("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM12 11v5M12 8v.1"),
    Send("M20.5 3.5 3.5 10l7 3.5 3.5 7zM20.5 3.5l-10 10"),
    Share("M12 4v11M8 7.5 12 4l4 3.5M6 11v9h12v-9"),
    Link("M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1"),
    Code("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.5v2.5H14zM20 14v6h-3"),
    Download("M12 4v11M7.5 11 12 15.5 16.5 11M5 20h14"),
    Pencil("M4 20l1-4.5L16.5 4 20 7.5 8.5 19zM14 6.5l3.5 3.5"),
    Heart("M12 20S4 15 4 9.3A4.3 4.3 0 0 1 12 7a4.3 4.3 0 0 1 8 2.3C20 15 12 20 12 20z"),
    Bell("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4"),
    Clock("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM12 7.5V12l3 2"),
    Person("M12 4a4 4 0 1 0 0 8a4 4 0 0 0 0-8zM4.5 20.5a7.5 7.5 0 0 1 15 0"),
    People("M9 5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 0 0 0-7zM2.5 20a6.5 6.5 0 0 1 13 0M16 5.3a3.5 3.5 0 0 1 0 6.5M18 14.5a6.5 6.5 0 0 1 3.5 5.5"),
    Settings("M12 9a3 3 0 1 0 0 6a3 3 0 0 0 0-6zM12 3.5v2.5M12 18v2.5M3.5 12H6M18 12h2.5M6 6l1.8 1.8M16.2 16.2 18 18M18 6l-1.8 1.8M7.8 16.2 6 18"),
    Sort("M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3"),
    Filter("M4 7h16M7 12h10M10 17h4"),
    List("M9 6h11M9 12h11M9 18h11M4 5h2v2H4zM4 11h2v2H4zM4 17h2v2H4z"),
    Grid("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    Lines("M4 6h16M4 10h16M4 14h16M4 18h16"),
    LargeGrid("M4 5h16v14H4zM4 15h16"),
    Numbers("M10 6h10M10 12h10M10 18h10M4 4.5 5.5 4v4.5M4 11h2.5L4 14.5h2.5"),
    AddToList("M4 6h16M4 11h16M4 16h8M17.5 14v6M14.5 17h6"),
    Pin("M9 4h6l-.8 6 3.3 3.5h-11L9.8 10zM12 13.5V20.5"),
    Folder("M3.5 6h6l2 2.5h9V19h-17z"),
    Trash("M5 7h14M9.5 7V4.5h5V7M7 7l1 13h8l1-13M10.5 11v5M13.5 11v5"),
    Lock("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3"),
    Globe("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM4 12h16M12 4c3 3 3 13 0 16c-3-3-3-13 0-16"),
    Hidden("M4 12s3-5.5 8-5.5 8 5.5 8 5.5-3 5.5-8 5.5-8-5.5-8-5.5zM12 10a2 2 0 1 0 0 4a2 2 0 0 0 0-4zM5 5l14 14"),
    Radio("M12 11a1.5 1.5 0 1 0 0 3a1.5 1.5 0 0 0 0-3zM8.5 16a5 5 0 0 1 0-7M15.5 9a5 5 0 0 1 0 7M5.7 18.5a9 9 0 0 1 0-12M18.3 6.5a9 9 0 0 1 0 12"),
    Disc("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM12 10a2 2 0 1 0 0 4a2 2 0 0 0 0-4z"),
    Podcast("M9 5.5a3 3 0 0 1 6 0V11a3 3 0 0 1-6 0zM5.5 11a6.5 6.5 0 0 0 13 0M12 17.5v3M9 20.5h6"),
    Book("M5 4.5h9.5A3.5 3.5 0 0 1 18 8v12H8a3 3 0 0 1-3-3zM5 17a3 3 0 0 1 3-3h10"),
    Note("M9 17.5V5.5l10-2v12M6.5 15a2.5 2.5 0 1 0 0 5a2.5 2.5 0 0 0 0-5zM16.5 13a2.5 2.5 0 1 0 0 5a2.5 2.5 0 0 0 0-5z"),
    Refresh("M19 12a7 7 0 1 1-2-5M19 4v4h-4"),
    Offline("M4 4l16 16M7 9.5A4.5 4.5 0 0 0 7.5 18.5h9M10 6.5a5.5 5.5 0 0 1 7.8 4.2A4 4 0 0 1 20 17"),
    Moon("M19.5 14.5A8 8 0 1 1 9.5 4.5a6.5 6.5 0 0 0 10 10z"),
    Sun("M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8zM12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6 7 7M17 17l1.4 1.4M18.4 5.6 17 7M7 17l-1.4 1.4"),
    Star("M12 4l2.4 5.2 5.6.6-4.2 3.8 1.2 5.6L12 16.4 7 19.2l1.2-5.6L4 9.8l5.6-.6z"),
    StarFull("", "M12 4l2.4 5.2 5.6.6-4.2 3.8 1.2 5.6L12 16.4 7 19.2l1.2-5.6L4 9.8l5.6-.6z"),
    Drag("M5 9h14M5 15h14"),
    Calendar("M4.5 6h15v14h-15zM4.5 10.5h15M8.5 3.5V7M15.5 3.5V7"),
    Place("M12 21s-6.5-6-6.5-11a6.5 6.5 0 0 1 13 0c0 5-6.5 11-6.5 11zM12 7.8a2.3 2.3 0 1 0 0 4.6a2.3 2.3 0 0 0 0-4.6z"),
    Camera("M4 8h4l1.5-2.5h5L16 8h4v11H4zM12 10.5a3 3 0 1 0 0 6a3 3 0 0 0 0-6z"),
    Out("M13.5 4.5H19.5V10.5M19.5 4.5 11 13M17 13.5v6H4.5V7H11"),
    Leave("M10 4.5H4.5v15H10M9.5 12H20M16 8l4 4-4 4"),
    Type("M4 18 9 6l5 12M5.7 14h6.6M15 18l3-7 3 7M16 15.8h4"),
    Block("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM6.5 6.5l11 11"),
    Help("M12 4a8 8 0 1 0 0 16a8 8 0 0 0 0-16zM9.7 10a2.3 2.3 0 1 1 3.3 2c-.7.4-1 .8-1 1.5M12 16.2v.1"),
    Warning("M12 4 21 19.5H3zM12 10v4.5M12 17v.1"),
    Bars("M6 14v5M12 6v13M18 10v9"),
    Shield("M12 3.5 19 6v6c0 4.5-3 7-7 8.5-4-1.5-7-4-7-8.5V6z"),
    Rewind15("M12 5a7.5 7.5 0 1 1-7.5 7.5M12 2.5 9 5l3 2.5"),
    Forward15("M12 5a7.5 7.5 0 1 0 7.5 7.5M12 2.5 15 5l-3 2.5");

    val stroke: Path? by lazy { line.takeIf(String::isNotEmpty)?.let { PathParser().parsePathString(it).toPath() } }
    val fill: Path? by lazy { solid.takeIf(String::isNotEmpty)?.let { PathParser().parsePathString(it).toPath() } }
}

/** Decorative by default. Pass [description] only when no words nearby say the same. */
@Composable internal fun Glyph(
    icon: Icon, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp,
    /** A light fill behind the line, for the selected tab. */
    wash: Boolean = false, description: String? = null, seconds: String? = null,
) {
    Box(modifier.size(size).then(if (description == null) Modifier else Modifier.semantics {
        contentDescription = description
    }).drawBehind { glyph(icon, tint, wash) }, contentAlignment = Alignment.Center) {
        if (seconds != null) Text(seconds, style = mono(tint).copy(
            fontSize = with(LocalDensity.current) { (size * .32f).toSp() }))
    }
}

/** The same, for a [tint] that changes from frame to frame. Only the drawing follows it. */
@Composable internal fun Glyph(icon: Icon, tint: () -> Color, wash: Boolean) = Spacer(Modifier.size(24.dp).drawBehind { glyph(icon, tint(), wash) })

private fun DrawScope.glyph(icon: Icon, tint: Color, wash: Boolean) = scale(size.width / 24, Offset.Zero) {
    icon.stroke?.let {
        if (wash) drawPath(it, tint.copy(alpha = .16f))
        drawPath(it, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    icon.fill?.let { drawPath(it, tint) }
}
