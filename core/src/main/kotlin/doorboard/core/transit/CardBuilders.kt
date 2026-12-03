package doorboard.core.transit

import doorboard.core.bart.BartEtd
import doorboard.core.model.Arrival
import doorboard.core.model.BartConfig
import doorboard.core.model.DepartureGroup
import doorboard.core.model.LineDepartures
import doorboard.core.model.StopConfig
import doorboard.core.model.TimeSource
import doorboard.core.model.TransitCard
import doorboard.core.sf511.StopPrediction
import java.time.Instant
import java.time.ZoneId

/** Turns parsed 511 predictions for one configured stop into a board card. */
object StopCardBuilder {
    fun build(
        config: StopConfig,
        predictions: List<StopPrediction>,
        fetchedAt: Instant?,
        now: Instant,
        isStale: Boolean = false,
        hours: (lineId: String) -> LineHours? = { null },
        zone: ZoneId = ZoneId.systemDefault(),
    ): TransitCard {
        val wanted = config.lines.map { it.trim() }.filter { it.isNotEmpty() }
        val byLine = predictions.groupBy { it.lineRef.uppercase() }
        val order = if (wanted.isEmpty()) {
            byLine.entries.sortedBy { (_, p) -> p.minOf { it.arrival } }.map { it.value.first().lineRef }
        } else {
            wanted
        }
        val lines = order.map { lineId ->
            val preds = byLine[lineId.uppercase()].orEmpty().sortedBy { it.arrival }
            val arrivals = preds.map { Arrival(it.arrival, it.source) }
            val firstUp = ArrivalMath.upcoming(arrivals, now).firstOrNull()
            val destination = preds.firstOrNull { it.arrival == firstUp?.time }?.destination ?: preds.firstOrNull()?.destination.orEmpty()
            val badge = preds.firstOrNull()?.lineRef ?: lineId
            val annotated = LastService.apply(LineDepartures(badge, badge, destination, arrivals = arrivals), now)
            withLearnedHours(annotated, hours(badge), now, zone)
        }
        return TransitCard(
            id = config.id,
            title = config.title,
            subtitle = config.subtitle.ifBlank { null },
            walkMinutes = config.walkMinutes,
            groups = listOf(DepartureGroup(null, lines)),
            notice = if (lines.isEmpty()) "No departures predicted" else null,
            fetchedAt = fetchedAt,
            isStale = isStale,
        )
    }
}

/** How close (minutes) an arrival must be to the learned last trip to be tagged LAST. */
private const val LAST_TRIP_WINDOW = 10

/**
 * Applies what the board has learned about a line's hours: tags the final predicted arrival
 * LAST when it's near the learned last trip, and explains an empty line ("no more tonight",
 * "first ~6:02a"). Without learned hours the line is unchanged.
 */
private fun withLearnedHours(line: LineDepartures, h: LineHours?, now: Instant, zone: ZoneId): LineDepartures {
    var arrivals = line.arrivals
    val final = arrivals.lastOrNull()
    if (h?.lastTrip != null && final != null && arrivals.none { it.isLastOfDay } &&
        clockDistance(final.time.atZone(zone).toLocalTime(), h.lastTrip) <= LAST_TRIP_WINDOW
    ) {
        arrivals = arrivals.dropLast(1) + final.copy(isLastOfDay = true)
    }
    // Keep every upcoming arrival: the board shows three, the expanded card shows them all.
    val result = line.copy(arrivals = ArrivalMath.upcoming(arrivals, now, max = Int.MAX_VALUE))
    if (result.arrivals.isNotEmpty() || result.resumesAt != null || h == null) return result
    val next = h.nextFirstTrip?.let { nextOccurrence(it, now, zone) }
    return when {
        h.ended -> result.copy(ended = true, resumesAt = next)
        h.notStarted -> result.copy(notStarted = true, resumesAt = next)
        else -> result
    }
}

private fun clockDistance(a: java.time.LocalTime, b: java.time.LocalTime): Int {
    val d = Math.floorMod(a.toSecondOfDay() / 60 - b.toSecondOfDay() / 60, 1440)
    return minOf(d, 1440 - d)
}

private fun nextOccurrence(t: java.time.LocalTime, now: Instant, zone: ZoneId): Instant {
    val local = now.atZone(zone)
    val today = local.toLocalDate().atTime(t).atZone(zone)
    return (if (today.toInstant().isAfter(now)) today else today.plusDays(1)).toInstant()
}

/** Turns a BART departures response into a two-column (North / South) card. */
object BartCardBuilder {
    private val directions = listOf("North", "South")

    /** The id of the departure row a BART estimate belongs to: destination and line colour. */
    fun lineIdOf(e: doorboard.core.bart.BartEstimate) = listOfNotNull(e.abbreviation.ifBlank { e.destination }, e.hexColor?.lowercase()).joinToString(":")

    fun build(
        config: BartConfig,
        etd: BartEtd?,
        fetchedAt: Instant?,
        now: Instant,
        isStale: Boolean = false,
        /** What's known about each row's last train (keyed by [lineIdOf]). */
        hours: (lineId: String) -> LineHours? = { null },
        zone: ZoneId = ZoneId.systemDefault(),
    ): TransitCard {
        val base = fetchedAt ?: now
        val estimates = etd?.estimates.orEmpty()
        val groups = if (estimates.isEmpty()) emptyList() else directions.map { dir ->
            // One row per destination *and line colour*: e.g. Red and Yellow trains both run to
            // SFO/Millbrae, and merging them would hide one line behind the other's colour dot.
            val lines = estimates.filter { it.direction.equals(dir, ignoreCase = true) }
                .groupBy { it.abbreviation.ifBlank { it.destination } to it.hexColor?.lowercase() }
                .map { (key, ests) ->
                    val sorted = ests.sortedBy { it.minutes }
                    LineDepartures(
                        lineId = listOfNotNull(key.first, key.second).joinToString(":"),
                        lineName = "",
                        destination = sorted.first().destination,
                        colorHex = sorted.first().hexColor,
                        arrivals = sorted.map { Arrival(base.plusSeconds(it.minutes * 60L), TimeSource.LIVE) },
                    )
                }
                .map { it.copy(arrivals = ArrivalMath.upcoming(it.arrivals, now, max = Int.MAX_VALUE)) }
                .filter { it.arrivals.isNotEmpty() }
                .map { withLearnedHours(it, hours(it.lineId), now, zone) }
                .sortedBy { it.arrivals.first().time }
            DepartureGroup(dir, lines)
        }
        return TransitCard(
            id = "bart-${config.station}",
            title = "${config.stationName} BART",
            walkMinutes = config.walkMinutes,
            groups = groups,
            notice = if (estimates.isEmpty()) "No trains predicted" else null,
            fetchedAt = fetchedAt,
            isStale = isStale,
        )
    }
}
