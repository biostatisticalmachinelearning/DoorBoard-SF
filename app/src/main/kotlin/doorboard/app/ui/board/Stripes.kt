package doorboard.app.ui.board

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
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

/**
 * A thin always-visible scroll bar on the right edge, shown only when there's more to scroll,
 * so long notices obviously scroll. Put it *before* `verticalScroll(state)` in the chain.
 */
fun Modifier.verticalScrollbar(
    state: androidx.compose.foundation.ScrollState,
    color: Color = Color.White,
    width: Dp = 3.dp,
    /** Space kept clear at the top and bottom (e.g. a bubble's rounded corners). */
    inset: Dp = 0.dp,
    /** Space between the bar and the right edge. */
    endInset: Dp = 0.dp,
): Modifier =
    this.drawWithContent {
        drawContent()
        val max = state.maxValue
        if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
        val pad = inset.toPx()
        val track = size.height - 2 * pad
        val w = width.toPx()
        val thumb = (track * size.height / (size.height + max)).coerceAtLeast(w * 6)
        val top = pad + (track - thumb) * state.value / max
        val x = size.width - w - endInset.toPx()
        drawRoundRect(color.copy(alpha = 0.25f), topLeft = Offset(x, pad), size = Size(w, track), cornerRadius = CornerRadius(w / 2, w / 2))
        drawRoundRect(color.copy(alpha = 0.85f), topLeft = Offset(x, top), size = Size(w, thumb), cornerRadius = CornerRadius(w / 2, w / 2))
    }
