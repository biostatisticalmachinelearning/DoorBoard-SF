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

/** Turns parsed 511 predictions for one configured stop into a board card. */
object StopCardBuilder {
    fun build(
        config: StopConfig,
        predictions: List<StopPrediction>,
        fetchedAt: Instant?,
        now: Instant,
        isStale: Boolean = false,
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
            annotated.copy(arrivals = ArrivalMath.upcoming(annotated.arrivals, now))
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

/** Turns a BART departures response into a two-column (North / South) card. */
object BartCardBuilder {
    private val directions = listOf("North", "South")

    fun build(
        config: BartConfig,
        etd: BartEtd?,
        fetchedAt: Instant?,
        now: Instant,
        isStale: Boolean = false,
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
                .map { it.copy(arrivals = ArrivalMath.upcoming(it.arrivals, now)) }
                .filter { it.arrivals.isNotEmpty() }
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
