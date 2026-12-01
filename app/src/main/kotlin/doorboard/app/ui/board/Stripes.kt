package doorboard.app.ui.board

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import doorboard.app.ui.theme.BoardColors
import doorboard.core.model.Banner
import doorboard.core.model.Severity

/** The colour that stands for each kind of alert: red warnings, orange advisories, blue info. */
fun Severity.alertColor(): Color = when (this) {
    Severity.WARNING -> BoardColors.AlertRed
    Severity.ADVISORY -> BoardColors.Windy
    Severity.INFO -> BoardColors.Rain
}

fun Severity.bubbleBackground(): Color = when (this) {
    Severity.WARNING -> BoardColors.AlertBoxBg
    Severity.ADVISORY -> BoardColors.AdvisoryBoxBg
    Severity.INFO -> BoardColors.InfoBoxBg
}

/** One colour per kind of alert present, most severe first. */
fun List<Banner>.alertColors(): List<Color> = map { it.severity }.distinct().sortedBy { it.ordinal }.map { it.alertColor() }

/**
 * A rounded border in one colour, or striped in several (e.g. orange/blue when a card holds both
 * an advisory and a rain notice). Pass a large [corner] for a circle.
 */
fun Modifier.stripedBorder(colors: List<Color>, width: Dp = 2.dp, corner: Dp = 12.dp, segment: Dp = 10.dp): Modifier = when {
    colors.isEmpty() -> this
    colors.size == 1 -> this.border(width, colors.single(), RoundedCornerShape(corner))
    else -> this.drawBehind {
        val w = width.toPx()
        val seg = segment.toPx()
        val n = colors.size
        val inset = w / 2
        val radius = minOf(corner.toPx(), size.minDimension / 2) - inset
        colors.forEachIndexed { i, color ->
            drawRoundRect(
                color = color,
                topLeft = Offset(inset, inset),
                size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(
                    width = w,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(seg, seg * (n - 1)), phase = -i * seg),
                ),
            )
        }
    }
}
