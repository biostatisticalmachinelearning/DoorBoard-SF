package doorboard.app.ui.board

import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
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
import doorboard.app.MoreTimesState
import doorboard.app.ui.theme.BoardColors
import doorboard.core.sf511.MoreTimes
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
fun ExpandedCard(
    card: TransitCard,
    now: Instant,
    zone: ZoneId,
    use24h: Boolean,
    more: MoreTimesState?,
    onDismiss: () -> Unit,
    onAlertsClick: () -> Unit = {},
) {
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
                .weight(1f)
                .background(BoardColors.Surface, RoundedCornerShape(14.dp))
                .border(1.dp, BoardColors.SurfaceRaised, RoundedCornerShape(14.dp))
                .verticalScrollbar(scroll, inset = 6.dp, endInset = 5.dp)
                .verticalScroll(scroll)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val hasAdvisories = card.alerts.any { it.severity != doorboard.core.model.Severity.INFO }
                Text(
                    listOfNotNull(card.title, card.subtitle).joinToString(" · "),
                    style = BoardType.CardTitle.copy(fontSize = 20.sp),
                    color = if (hasAdvisories) BoardColors.AlertRed else BoardColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                // Same advisories as on the board; opens on top of this view.
                if (card.alerts.isNotEmpty()) AlertIcon(onClick = onAlertsClick)
            }
            card.notice?.let { Text(it, style = BoardType.Label, color = BoardColors.TextSecondary) }
            // Loading status sits right under the title so it's seen even on a long list.
            when {
                more?.loading == true && more.byStop.isNotEmpty() -> LoadingMore("Refreshing stale arrival times")
                more?.loading == true -> LoadingMore()
                more?.problem != null -> Text("More times: ${more.problem}.", style = BoardType.Label, color = BoardColors.AlertRed)
            }
            if (card.compactBart && card.groups.size > 1) {
                card.groups.forEach { group -> ExpandedCompactDirection(group, now, card.walkMinutes) }
            } else {
                // Groups line up with the stops in the card id ("a" or "a+b" for a merged corner card).
                val stopIds = card.id.split('+')
                card.groups.forEachIndexed { i, group ->
                    group.title?.let { DirectionTitle(it) }
                    val extra = more?.byStop?.get(stopIds.getOrNull(i)).orEmpty()
                    // Extra times from a feed over 2 minutes old are shown grey until fresh ones arrive.
                    val staleExtra = more?.fetchedAt?.let { java.time.Duration.between(it, now) > STALE_EXTRA } ?: false
                    group.lines.forEach { line ->
                        val own = line.arrivals.map { it.time }.toSet()
                        val withMore = if (extra.isEmpty()) line else line.copy(arrivals = MoreTimes.merge(line, extra, now))
                        ExpandedLine(withMore, now, zone, use24h, card.walkMinutes, muted = { staleExtra && it.time !in own })
                    }
                }

            }
            Text("Tap anywhere to close", style = BoardType.Small, color = BoardColors.TextMuted)
        }
    }
}

/** One line with all its times, wrapping onto as many rows as needed. */
@Composable
private fun ExpandedLine(line: LineDepartures, now: Instant, zone: ZoneId, use24h: Boolean, walk: Int, muted: (Arrival) -> Boolean = { false }) {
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
                val slot = 76.dp
                val perRow = (maxWidth / slot).toInt().coerceAtLeast(3)
                // A time with the LAST tag needs two slots; it starts a new row if it doesn't fit.
                val span = { a: Arrival -> if (a.isLastOfDay) 2 else 1 }
                val rows = mutableListOf<MutableList<Arrival>>()
                var used = perRow
                all.forEach { a ->
                    if (used + span(a) > perRow) { rows += mutableListOf<Arrival>(); used = 0 }
                    rows.last() += a
                    used += span(a)
                }
                Column {
                    rows.forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            row.forEach { a ->
                                Row(Modifier.width(slot * span(a))) { ArrivalTime(a, now, ArrivalMath.isCatchable(a, now, walk), muted = muted(a)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact BART, expanded: every train of a direction in line colours, roomy, then the full legend. */
@Composable
private fun ExpandedCompactDirection(group: doorboard.core.model.DepartureGroup, now: Instant, walk: Int) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        group.title?.let { DirectionTitle(it) }
        Spacer(Modifier.size(6.dp))
        CompactTimesWithLegend(
            departures = BartCompact.layout(group, now, max = Int.MAX_VALUE).departures,
            now = now,
            walkMinutes = walk,
            timeStyle = ExpandedMinutes,
            legendStyle = BoardType.Label.copy(fontSize = 17.sp),
            gap = 22.dp,
            lineGap = 10.dp,
            maxLines = Int.MAX_VALUE,
            glyph = 9.dp,
        )
    }
}

/** Times in the expanded view: bigger, since the page has room. */
private val ExpandedMinutes = BoardType.Minutes.copy(fontSize = 36.sp, lineHeight = 40.sp)

/** Extra times older than this are greyed while a refresh is on the way. */
private val STALE_EXTRA = java.time.Duration.ofMinutes(2)

/** "Northbound", "North"…: lighter and bolder than other labels so sections stand out. */
@Composable
private fun DirectionTitle(text: String) {
    Text(text, style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = Color(0xFFD5DBE2), modifier = Modifier.padding(top = 4.dp))
}

/** Red "Loading more times" with dots cycling . → .. → ... */
@Composable
private fun LoadingMore(text: String = "Loading more times") {
    var dots by remember { mutableIntStateOf(1) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(400)
            dots = dots % 3 + 1
        }
    }
    Text(text + ".".repeat(dots), style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = BoardColors.AlertRed)
}
