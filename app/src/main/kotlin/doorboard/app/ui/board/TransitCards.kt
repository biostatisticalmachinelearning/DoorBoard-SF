package doorboard.app.ui.board

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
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
@Composable
private fun CompactBartColumns(card: TransitCard, now: Instant) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        card.groups.forEach { group ->
            Column(Modifier.weight(1f)) {
                group.title?.let { Text(it, style = BoardType.Small, color = BoardColors.TextMuted) }
                // As many trains as fit on two lines, evenly spaced at natural widths; the legend matches.
                CompactTimesWithLegend(
                    departures = BartCompact.layout(group, now, max = 16).departures,
                    now = now,
                    walkMinutes = card.walkMinutes,
                    timeStyle = BoardType.Minutes,
                    legendStyle = BoardType.Small,
                    gap = 7.dp,
                    lineGap = 2.dp,
                    maxLines = 2,
                    glyph = 7.dp,
                )
            }
        }
    }
}

private fun lineColor(hex: String?): Color = hex?.let { parseHex(it) } ?: BoardColors.TextMuted


/**
 * A time in its line's colour. When one colour serves several destinations, the first is solid
 * and the others carry wide white stripes (diagonal, then horizontal), same size as the rest.
 */
@Composable
fun LineTime(text: String, hex: String?, pattern: Int, style: TextStyle = BoardType.Minutes) {
    Text(text, style = style.copy(brush = lineBrush(hex, pattern)), maxLines = 1, softWrap = false)
}

/**
 * Legend dot matching [LineTime], filled with the same generated stripe pattern (shifted a few
 * pixels so the stripes sit well inside the small circle). Works for any colour that ever needs
 * stripes, no special cases.
 */
@Composable
fun LineDot(hex: String?, pattern: Int, size: androidx.compose.ui.unit.Dp = 12.dp) {
    Box(Modifier.size(size).background(lineBrush(hex, pattern, shiftPx = DOT_STRIPE_SHIFT_PX), CircleShape))
}

/** Where the stripe pattern starts inside a legend dot. */
private const val DOT_STRIPE_SHIFT_PX = 3f

/**
 * Stripe widths in pixels, measured horizontally across the diagonal: a wide band of the line
 * colour, then a white band edged in black, so the colour dominates and the stripes still stand
 * out from it and from the background.
 */
private const val STRIPE_COLOUR_PX = 12f
private const val STRIPE_EDGE_PX = 2f
private const val STRIPE_WHITE_PX = 6f

private fun lineBrush(hex: String?, pattern: Int, shiftPx: Float = 0f): Brush {
    val base = lineColor(hex)
    if (pattern == 0) return SolidColor(base)
    return ShaderBrush(stripeShader(base, pattern, shiftPx.toInt()))
}

/** Pixel tiles are tiny and few (one per colour × pattern × shift), so they're made once. */
private val stripeTiles = HashMap<Triple<Int, Int, Int>, ImageBitmap>()

/**
 * The stripe pattern as an exact pixel tile rather than a gradient: a gradient's colour edges land
 * between pixels and get rounded unevenly along a diagonal, so bands visibly thin and thicken.
 * Each pixel here takes its colour from its position, so every band is exactly
 * [STRIPE_COLOUR_PX] / [STRIPE_EDGE_PX] / [STRIPE_WHITE_PX] / [STRIPE_EDGE_PX] pixels along a row,
 * all the way along. Odd patterns run diagonally, even ones horizontally.
 */
private fun stripeShader(base: Color, pattern: Int, shift: Int): Shader {
    val tile = stripeTiles.getOrPut(Triple(base.toArgb(), pattern, shift)) {
        val colour = STRIPE_COLOUR_PX.toInt()
        val edge = STRIPE_EDGE_PX.toInt()
        val white = STRIPE_WHITE_PX.toInt()
        val period = colour + 2 * edge + white
        val bands = IntArray(period) { i ->
            when {
                i < colour -> base.toArgb()
                i < colour + edge -> android.graphics.Color.BLACK
                i < colour + edge + white -> android.graphics.Color.WHITE
                else -> android.graphics.Color.BLACK
            }
        }
        val diagonal = pattern % 2 == 1
        val pixels = IntArray(period * period) { idx ->
            val x = idx % period
            val y = idx / period
            bands[Math.floorMod(if (diagonal) x + y + shift else y + shift, period)]
        }
        android.graphics.Bitmap.createBitmap(pixels, period, period, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    return ImageShader(tile, TileMode.Repeated, TileMode.Repeated)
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
        // Short enough for a narrow column ("tonight" didn't fit, and the time was cut off).
        line.ended -> Text(
            endedText(line.resumesAt, zone, use24h),
            style = BoardType.Small,
            color = BoardColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        line.resumesAt != null -> Text(
            (if (line.notStarted) "First ~" else "Next ~") + formatClock(line.resumesAt!!, zone, use24h),
            style = BoardType.Small,
            color = BoardColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Old data (e.g. the first second after a morning wake): fresh times are on the way.
        stale -> Text("Updating…", style = BoardType.Label, color = BoardColors.TextMuted)
        else -> Text("No predictions", style = BoardType.Label, color = BoardColors.TextMuted)
    }
}

/** "No more · next ~5:41a": short enough for a narrow column, and right for evenings and midday breaks alike. */
internal fun endedText(resumesAt: Instant?, zone: ZoneId, use24h: Boolean): String =
    "No more" + (resumesAt?.let { " · next ~${formatClock(it, zone, use24h)}" } ?: "")

/** A single minutes value, styled so live vs scheduled is obvious from across the room. */
@Composable
internal fun ArrivalTime(arrival: Arrival, now: Instant, catchable: Boolean, muted: Boolean = false) {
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
            color = when {
                muted -> BoardColors.TextMuted
                live -> BoardColors.Live
                else -> BoardColors.Scheduled
            },
            maxLines = 1,
            softWrap = false,
        )
        if (live && !muted) LiveGlyph(Modifier.padding(start = 1.dp, bottom = 14.dp).size(9.dp))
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
        // A tag never wraps: squeezed, it would stack its letters ("L A S T").
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

internal fun parseHex(hex: String): Color? = runCatching {
    Color(android.graphics.Color.parseColor(if (hex.startsWith("#")) hex else "#$hex"))
}.getOrNull()
