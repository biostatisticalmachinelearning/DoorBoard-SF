package doorboard.app.ui.board

import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.foundation.layout.BoxWithConstraints
import doorboard.core.transit.BartCompact
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import doorboard.core.model.TransitCard
import doorboard.core.transit.ArrivalMath
import java.time.Instant
import java.time.ZoneId

@Composable
fun TransitCardView(
    card: TransitCard,
    now: Instant,
    zone: ZoneId,
    use24h: Boolean,
    modifier: Modifier = Modifier,
    onAlertsClick: () -> Unit = {},
    onExpand: () -> Unit = {},
) {
    val allLines = card.groups.flatMap { it.lines }
    val chip = ArrivalMath.leaveChip(allLines, now, card.walkMinutes)
    val hasAlerts = card.alerts.isNotEmpty()
    // Red outline and title only for real service advisories, not for an update pause (INFO).
    val hasAdvisories = card.alerts.any { it.severity != doorboard.core.model.Severity.INFO }
    Column(
        modifier
            .fillMaxWidth()
            .background(BoardColors.Surface, RoundedCornerShape(12.dp))
            // A card with service advisories is outlined in red, with a red title, so it stands out.
            .then(if (hasAdvisories) Modifier.border(2.dp, BoardColors.AlertRed, RoundedCornerShape(12.dp)) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Show all times", onClick = onExpand)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    append(card.title)
                    card.subtitle?.let { withStyle(SpanStyle(color = BoardColors.TextSecondary, fontWeight = FontWeight.Normal)) { append(" · $it") } }
                },
                style = BoardType.CardTitle,
                color = if (hasAdvisories) BoardColors.AlertRed else BoardColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
            )
            if (card.isStale) Text("stale", style = BoardType.Small, color = BoardColors.Stale, modifier = Modifier.padding(end = 6.dp))
            chip?.let { Pill(it, BoardColors.LeaveChip, Color.White) }
            if (hasAlerts) AlertIcon(onClick = onAlertsClick, modifier = Modifier.padding(start = 6.dp))
        }
        card.notice?.let {
            Text(it, style = BoardType.Label, color = BoardColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
        }
        if (card.compactBart && card.groups.size > 1) {
            CompactBartColumns(card, now)
        } else if (card.groups.size <= 1) {
            card.groups.firstOrNull()?.lines?.forEach { line ->
                LineRow(line, now, zone, use24h, card.walkMinutes, card.isStale)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 2.dp)) {
                card.groups.forEach { group ->
                    Column(Modifier.weight(1f)) {
                        group.title?.let { Text(it, style = BoardType.Small, color = BoardColors.TextMuted) }
                        group.lines.forEach { line -> StackedLineCell(line, now, zone, use24h, card.walkMinutes, card.isStale) }
                    }
                }
            }
        }
    }
}

/**
 * Compact BART: per direction, one merged row of times coloured by line (striped when a colour
 * serves two destinations), then a small legend. The live signal icon stays green.
 */
/** Width of one time in the compact BART view: fits "99" (26 sp) and the live icon, four per column. */
internal val COMPACT_SLOT = 37.dp

@Composable
private fun CompactBartColumns(card: TransitCard, now: Instant) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        card.groups.forEach { group ->
            BoxWithConstraints(Modifier.weight(1f)) {
            // Fixed slots (room for "99" plus the live icon) so each line holds as many as fit, two lines.
            val perLine = (maxWidth / COMPACT_SLOT).toInt().coerceAtLeast(3)
            val compact = BartCompact.layout(group, now, max = perLine * 2)
            Column {
                group.title?.let { Text(it, style = BoardType.Small, color = BoardColors.TextMuted) }
                compact.departures.chunked(perLine).forEach { line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        line.forEach { d ->
                            val catchable = ArrivalMath.isCatchable(Arrival(d.time, d.source), now, card.walkMinutes)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.width(COMPACT_SLOT).alpha(if (catchable) 1f else 0.4f),
                            ) {
                                LineTime(ArrivalMath.label(d.time, now), d.colorHex, d.pattern)
                                LiveGlyph(Modifier.padding(bottom = 13.dp).size(7.dp))
                            }
                        }
                    }
                }
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    compact.legend.forEach { entry ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LineDot(entry.colorHex, entry.pattern)
                            Text(
                                entry.destination,
                                style = BoardType.Small,
                                color = BoardColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

private fun lineColor(hex: String?): Color = hex?.let { parseHex(it) } ?: BoardColors.TextMuted

/** Compact-view time size: a little smaller than the board's 28 sp so four fit per column. */
private val CompactMinutes = BoardType.Minutes.copy(fontSize = 26.sp, lineHeight = 30.sp)

/**
 * A time in its line's colour. When one colour serves several destinations, the first is solid,
 * the second hollow (outlined), the third hollow and underlined, and so on.
 */
@Composable
fun LineTime(text: String, hex: String?, pattern: Int, style: TextStyle = CompactMinutes) {
    val color = lineColor(hex)
    Text(
        text,
        style = style.copy(
            color = color,
            drawStyle = if (pattern == 0) Fill else Stroke(width = 4f, join = StrokeJoin.Round),
            textDecoration = if (pattern >= 2) TextDecoration.Underline else null,
        ),
        maxLines = 1,
        softWrap = false,
    )
}

/** Legend dot matching [LineTime]: filled, or a ring for the hollow variant. */
@Composable
fun LineDot(hex: String?, pattern: Int) {
    val color = lineColor(hex)
    val shape = Modifier.size(12.dp)
    if (pattern == 0) Box(shape.background(color, CircleShape)) else Box(shape.border(2.5.dp, color, CircleShape))
}

/** One line on a single-column card: badge · destination · times. */
@Composable
private fun LineRow(line: LineDepartures, now: Instant, zone: ZoneId, use24h: Boolean, walk: Int, stale: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        RouteBadge(line)
        Text(
            line.destination,
            style = BoardType.Label,
            color = BoardColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Times(line, now, zone, use24h, walk, compact = false, stale = stale)
    }
}

/** One destination in a multi-column card (BART): name above, times below. */
@Composable
private fun StackedLineCell(line: LineDepartures, now: Instant, zone: ZoneId, use24h: Boolean, walk: Int, stale: Boolean) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (line.lineName.isBlank()) ColorDot(line.colorHex) else RouteBadge(line)
            Text(
                line.destination,
                style = BoardType.Label.copy(fontSize = 15.sp),
                color = BoardColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Times(line, now, zone, use24h, walk, compact = true, stale = stale)
    }
}

@Composable
private fun Times(line: LineDepartures, now: Instant, zone: ZoneId, use24h: Boolean, walk: Int, compact: Boolean, stale: Boolean) {
    val upcoming = ArrivalMath.upcoming(line.arrivals, now)
    when {
        upcoming.isNotEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState(), enabled = false)) {
            upcoming.forEachIndexed { i, arrival ->
                if (i > 0) {
                    if (compact) Spacer(Modifier.width(8.dp)) else Text(" · ", style = BoardType.Label, color = BoardColors.TextMuted)
                }
                ArrivalTime(arrival, now, ArrivalMath.isCatchable(arrival, now, walk))
            }
            if (!compact) Text(" min", style = BoardType.Small, color = BoardColors.TextMuted, modifier = Modifier.padding(top = 8.dp))
        }
        line.ended -> Text(
            "No more tonight" + (line.resumesAt?.let { " · first ~${formatClock(it, zone, use24h)}" } ?: ""),
            style = BoardType.Small,
            color = BoardColors.TextMuted,
            maxLines = 1,
        )
        line.resumesAt != null -> Text(
            (if (line.notStarted) "First ~" else "Next ~") + formatClock(line.resumesAt!!, zone, use24h),
            style = BoardType.Small,
            color = BoardColors.TextMuted,
            maxLines = 1,
        )
        // Old data (e.g. the first second after a morning wake): fresh times are on the way.
        stale -> Text("Updating…", style = BoardType.Label, color = BoardColors.TextMuted)
        else -> Text("No predictions", style = BoardType.Label, color = BoardColors.TextMuted)
    }
}

/** A single minutes value, styled so live vs scheduled is obvious from across the room. */
@Composable
internal fun ArrivalTime(arrival: Arrival, now: Instant, catchable: Boolean) {
    val live = arrival.source == TimeSource.LIVE
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.alpha(if (catchable) 1f else 0.4f),
    ) {
        if (!live) ScheduledGlyph(Modifier.size(14.dp).padding(end = 2.dp))
        Text(
            ArrivalMath.label(arrival.time, now),
            style = BoardType.Minutes.copy(
                fontWeight = if (live) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (live) FontStyle.Normal else FontStyle.Italic,
            ),
            color = if (live) BoardColors.Live else BoardColors.Scheduled,
            maxLines = 1,
            softWrap = false,
        )
        if (live) LiveGlyph(Modifier.padding(start = 1.dp, bottom = 14.dp).size(9.dp))
        if (arrival.isLastOfDay) {
            Spacer(Modifier.width(4.dp))
            Pill("LAST", BoardColors.LastTag, Color.Black)
        }
    }
}

@Composable
internal fun RouteBadge(line: LineDepartures) {
    val bg = line.colorHex?.let { parseHex(it) } ?: BoardColors.SurfaceRaised
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 40.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(line.lineName, style = BoardType.CardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary, maxLines = 1)
    }
}

@Composable
internal fun ColorDot(hex: String?) {
    Box(
        Modifier
            .size(12.dp)
            .background(hex?.let { parseHex(it) } ?: BoardColors.TextMuted, CircleShape),
    )
}

/** A red circled "i": this card has service advisories. Tap to read them. */
@Composable
fun AlertIcon(onClick: () -> Unit, modifier: Modifier = Modifier, colors: List<Color> = listOf(BoardColors.AlertRed)) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(32.dp)
            .clickable(onClickLabel = "Show service advisories", onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .stripedBorder(colors, width = 2.5.dp, corner = 14.dp, segment = 10.dp),
        ) {
            Text("i", color = colors.first(), style = BoardType.CardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Normal))
        }
    }
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Text(
        text,
        style = BoardType.Small.copy(fontWeight = FontWeight.Bold),
        color = fg,
        modifier = Modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

internal fun parseHex(hex: String): Color? = runCatching {
    Color(android.graphics.Color.parseColor(if (hex.startsWith("#")) hex else "#$hex"))
}.getOrNull()
