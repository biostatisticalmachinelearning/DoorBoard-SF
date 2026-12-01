package doorboard.core.transit

import doorboard.core.model.DepartureGroup
import doorboard.core.model.TimeSource
import java.time.Instant

/** One train in the compact BART view: its time, coloured by line. */
data class CompactDeparture(
    val time: Instant,
    val source: TimeSource,
    val colorHex: String?,
    /** 0 = solid colour; 1, 2… = striped variants when one colour serves several destinations. */
    val pattern: Int,
    val destination: String,
)

data class LegendEntry(val colorHex: String?, val pattern: Int, val destination: String)

data class CompactDirection(val title: String?, val departures: List<CompactDeparture>, val legend: List<LegendEntry>)

/**
 * The compact BART view: a direction's trains merged into one time-ordered list, each coloured by
 * its line, plus a legend for the lines shown. When one colour runs to several destinations (e.g.
 * yellow to Antioch and to Pittsburg/Bay Point), each extra destination gets a striped pattern,
 * assigned alphabetically so it doesn't swap between wakes.
 */
object BartCompact {
    fun layout(group: DepartureGroup, now: Instant, max: Int = 6): CompactDirection {
        val patterns = group.lines
            .groupBy { it.colorHex?.lowercase() }
            .flatMap { (_, sameColour) ->
                sameColour.map { it.destination }.distinct().sorted().mapIndexed { i, dest -> (sameColour.first().colorHex?.lowercase() to dest) to i }
            }
            .toMap()

        val departures = group.lines
            .flatMap { line ->
                ArrivalMath.upcoming(line.arrivals, now, max = Int.MAX_VALUE).map { a ->
                    CompactDeparture(a.time, a.source, line.colorHex, patterns[line.colorHex?.lowercase() to line.destination] ?: 0, line.destination)
                }
            }
            .sortedBy { it.time }
            .take(max)

        val legend = departures.map { LegendEntry(it.colorHex, it.pattern, it.destination) }
            .distinctBy { Triple(it.colorHex?.lowercase(), it.pattern, it.destination) }
        return CompactDirection(group.title, departures, legend)
    }
}
