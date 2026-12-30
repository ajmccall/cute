package md.alasdair.cute.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The design's line icons: strokes of 2.2 on a 20 grid, square caps and joins, tinted by the
 * caller (design: Iconography), and the move arrows' solid triangles on a 16 grid. Back is the
 * platform's own, so it isn't here.
 */
object CuteIcons {
    /** The forward arrow on a Home mode row: `M3 10 h13 M11 5 l5 5 l-5 5`. */
    val Forward: ImageVector = ImageVector.Builder(
        name = "Forward",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
        viewportWidth = 20f,
        viewportHeight = 20f
    ).path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Square,
        strokeLineJoin = StrokeJoin.Miter
    ) {
        moveTo(3f, 10f)
        horizontalLineToRelative(13f)
        moveTo(11f, 5f)
        lineToRelative(5f, 5f)
        lineToRelative(-5f, 5f)
    }.build()

    /** The triangle on Previous move: `M12.5 2 v12 L3 8 z`. */
    val Previous: ImageVector = triangle("Previous", base = 12.5f, tip = 3f)

    /** The triangle on Next move: `M3.5 2 v12 L13 8 z`. */
    val Next: ImageVector = triangle("Next", base = 3.5f, tip = 13f)

    private fun triangle(name: String, base: Float, tip: Float) = ImageVector.Builder(
        name = name,
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 16f,
        viewportHeight = 16f
    ).path(fill = SolidColor(Color.Black)) {
        moveTo(base, 2f)
        verticalLineToRelative(12f)
        lineTo(tip, 8f)
        close()
    }.build()
}
