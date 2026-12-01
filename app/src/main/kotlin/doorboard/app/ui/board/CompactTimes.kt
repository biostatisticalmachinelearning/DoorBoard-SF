package doorboard.app.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import doorboard.app.ui.theme.BoardColors
import doorboard.core.model.Arrival
import doorboard.core.transit.ArrivalMath
import doorboard.core.transit.CompactDeparture
import doorboard.core.transit.LegendEntry
import java.time.Instant

/**
 * Line-coloured BART times laid out at their natural widths with an even [gap], wrapping onto at
 * most [maxLines] lines (as many times as fit), followed by a legend for exactly the times shown.
 */
@Composable
fun CompactTimesWithLegend(
    departures: List<CompactDeparture>,
    now: Instant,
    walkMinutes: Int,
    timeStyle: TextStyle,
    legendStyle: TextStyle,
    gap: Dp,
    lineGap: Dp,
    maxLines: Int,
    glyph: Dp,
    modifier: Modifier = Modifier,
) {
    SubcomposeLayout(modifier) { constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val gapPx = gap.roundToPx()
        val lineGapPx = lineGap.roundToPx()
        val times = subcompose("times") {
            departures.forEach { d ->
                val catchable = ArrivalMath.isCatchable(Arrival(d.time, d.source), now, walkMinutes)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(if (catchable) 1f else 0.4f)) {
                    LineTime(ArrivalMath.label(d.time, now), d.colorHex, d.pattern, timeStyle)
                    LiveGlyph(Modifier.padding(bottom = timeStyle.fontSize.toDp() * 0.5f).size(glyph))
                }
            }
        }.map { it.measure(loose) }

        // Greedy fill: times at natural widths separated by an even gap, up to maxLines lines.
        data class Spot(val index: Int, val x: Int, val line: Int)
        val spots = mutableListOf<Spot>()
        var x = 0
        var line = 0
        for ((i, p) in times.withIndex()) {
            if (x > 0 && x + gapPx + p.width > constraints.maxWidth) {
                line++
                x = 0
            }
            if (line >= maxLines) break
            val at = if (x == 0) 0 else x + gapPx
            spots += Spot(i, at, line)
            x = at + p.width
        }
        val shownDepartures = spots.map { departures[it.index] }
        val lineHeight = times.maxOfOrNull { it.height } ?: 0
        val linesUsed = (spots.maxOfOrNull { it.line } ?: -1) + 1
        val timesHeight = if (linesUsed == 0) 0 else linesUsed * lineHeight + (linesUsed - 1) * lineGapPx

        val shown = shownDepartures
        val legend = shown.map { LegendEntry(it.colorHex, it.pattern, it.destination) }
            .distinctBy { Triple(it.colorHex?.lowercase(), it.pattern, it.destination) }
        val legendPlaceable = subcompose("legend") { Legend(legend, legendStyle) }.map { it.measure(loose) }
        val legendTop = timesHeight + (if (legend.isNotEmpty()) lineGapPx else 0)
        val height = legendTop + legendPlaceable.sumOf { it.height }

        layout(constraints.maxWidth, height) {
            spots.forEach { s -> times[s.index].place(s.x, s.line * (lineHeight + lineGapPx)) }
            var y = legendTop
            legendPlaceable.forEach { it.place(0, y); y += it.height }
        }
    }
}

@Composable
private fun Legend(entries: List<LegendEntry>, style: TextStyle) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        entries.forEach { entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineDot(entry.colorHex, entry.pattern)
                Text(
                    entry.destination,
                    style = style,
                    color = BoardColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}
