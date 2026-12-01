package doorboard.app.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TransitCard
import doorboard.core.transit.ArrivalMath
import doorboard.core.transit.BartCompact
import java.time.Instant
import java.time.ZoneId

/**
 * A transit card opened up over the board: every time the API returned, per line (or, for a
 * compact BART card, every train in line colours with the full legend). A tap anywhere closes it.
 */
@Composable
fun ExpandedCard(card: TransitCard, now: Instant, zone: ZoneId, use24h: Boolean, onDismiss: () -> Unit) {
    val dismiss = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = dismiss, indication = null, onClick = onDismiss)
            .padding(12.dp),
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .background(BoardColors.Surface, RoundedCornerShape(14.dp))
                .border(1.dp, BoardColors.SurfaceRaised, RoundedCornerShape(14.dp))
                .verticalScrollbar(scroll)
                .verticalScroll(scroll)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                listOfNotNull(card.title, card.subtitle).joinToString(" · "),
                style = BoardType.CardTitle.copy(fontSize = 20.sp),
                color = BoardColors.TextPrimary,
            )
            card.notice?.let { Text(it, style = BoardType.Label, color = BoardColors.TextSecondary) }
            if (card.compactBart && card.groups.size > 1) {
                card.groups.forEach { group -> ExpandedCompactDirection(group, now, card.walkMinutes) }
            } else {
                card.groups.forEach { group ->
                    group.title?.let { Text(it, style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = BoardColors.TextSecondary) }
                    group.lines.forEach { line -> ExpandedLine(line, now, zone, use24h, card.walkMinutes) }
                }
            }
            Text("Tap anywhere to close", style = BoardType.Small, color = BoardColors.TextMuted)
        }
    }
}

/** One line with all its times, wrapping onto as many rows as needed. */
@Composable
private fun ExpandedLine(line: LineDepartures, now: Instant, zone: ZoneId, use24h: Boolean, walk: Int) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (line.lineName.isBlank()) ColorDot(line.colorHex) else RouteBadge(line)
            Text(
                line.destination,
                style = BoardType.Label,
                color = BoardColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        val all = ArrivalMath.upcoming(line.arrivals, now, max = Int.MAX_VALUE)
        when {
            all.isEmpty() && line.ended -> Text(
                "No more tonight" + (line.resumesAt?.let { " · first ~${formatClock(it, zone, use24h)}" } ?: ""),
                style = BoardType.Label, color = BoardColors.TextMuted,
            )
            all.isEmpty() -> Text("No predictions", style = BoardType.Label, color = BoardColors.TextMuted)
            else -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val slot = 64.dp
                val perRow = (maxWidth / slot).toInt().coerceAtLeast(3)
                Column {
                    all.chunked(perRow).forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            row.forEach { a ->
                                Row(Modifier.width(slot)) { ArrivalTime(a, now, ArrivalMath.isCatchable(a, now, walk)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact BART, expanded: every train of a direction in line colours, then the full legend. */
@Composable
private fun ExpandedCompactDirection(group: doorboard.core.model.DepartureGroup, now: Instant, walk: Int) {
    val compact = BartCompact.layout(group, now, max = Int.MAX_VALUE)
    Column(Modifier.fillMaxWidth()) {
        group.title?.let { Text(it, style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = BoardColors.TextSecondary) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The expanded view has room: roomier slots than the board's.
            val slot = COMPACT_SLOT + 9.dp
            val perRow = (maxWidth / slot).toInt().coerceAtLeast(3)
            Column {
                compact.departures.chunked(perRow).forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        row.forEach { d ->
                            val catchable = ArrivalMath.isCatchable(Arrival(d.time, d.source), now, walk)
                            Row(Modifier.width(slot).alpha(if (catchable) 1f else 0.4f), verticalAlignment = Alignment.CenterVertically) {
                                LineTime(ArrivalMath.label(d.time, now), d.colorHex, d.pattern)
                                LiveGlyph(Modifier.padding(bottom = 13.dp).size(7.dp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.size(4.dp))
        compact.legend.forEach { entry ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                LineDot(entry.colorHex, entry.pattern)
                Text(entry.destination, style = BoardType.Label, color = BoardColors.TextSecondary, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
