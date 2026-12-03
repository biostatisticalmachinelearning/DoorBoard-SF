package doorboard.core.sf511

import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import doorboard.core.net.ParseException
import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import kotlinx.serialization.json.JsonObject
import java.time.Duration
import java.time.Instant

/** One predicted stop time from 511's GTFS-Realtime trip-updates feed. */
data class TripStopTime(
    val routeId: String,
    val stopId: String,
    val time: Instant,
    /** True when the feed reports a real-time delay for it (non-zero); otherwise treat as scheduled. */
    val live: Boolean,
)

/**
 * Parses 511 `tripupdates?format=json` (all of an agency's trips, ~3.7 MB for Muni), keeping only
 * the stop times at [stopIds]. Every trip carries a vehicle id, even before it starts, so a time
 * counts as live only when the feed reports a non-zero delay for it.
 */
object TripUpdatesParser {
    fun parseForStops(body: String, stopIds: Set<String>): List<TripStopTime> = parse(body, stopIds).times

    /**
     * The stop times at [stopIds], plus the feed's [TripUpdatesView.reach]: the lower median of each
     * line's furthest predicted time, i.e. how far ahead a line's trips typically appear.
     */
    fun parse(body: String, stopIds: Set<String>): TripUpdatesView {
        val root = parseTree(body) as? JsonObject ?: throw ParseException("not an object")
        if (root["Entities"] == null && root["entity"] == null) throw ParseException("no entities")
        val entities = root.listAt("Entities").ifEmpty { root.listAt("entity") }
        val furthest = mutableMapOf<String, Long>()
        val times = entities.flatMap { e ->
            val tu = e.obj("TripUpdate") ?: return@flatMap emptyList()
            val route = tu.obj("Trip").str("RouteId") ?: return@flatMap emptyList()
            tu.listAt("StopTimeUpdates").mapNotNull { s ->
                val event = s.obj("Arrival") ?: s.obj("Departure") ?: return@mapNotNull null
                val seconds = event.str("Time")?.toLongOrNull() ?: return@mapNotNull null
                furthest[route] = maxOf(furthest[route] ?: 0L, seconds)
                val stop = s.str("StopId") ?: return@mapNotNull null
                if (stop !in stopIds) return@mapNotNull null
                val delay = event.str("Delay")?.toLongOrNull() ?: 0L
                TripStopTime(route, stop, Instant.ofEpochSecond(seconds), live = delay != 0L)
            }
        }
        val reach = furthest.values.sorted().let { if (it.isEmpty()) null else Instant.ofEpochSecond(it[(it.size - 1) / 2]) }
        return TripUpdatesView(times, reach)
    }
}

/** What one trip-updates feed showed for the user's stops, and how far ahead its lines reach. */
data class TripUpdatesView(val times: List<TripStopTime>, val reach: Instant?)

object MoreTimes {
    /** Times within this of a stop-endpoint arrival are the same trip. */
    private val SAME_TRIP: Duration = Duration.ofSeconds(90)

    /** How far ahead the expanded card lists times. */
    val HORIZON: Duration = Duration.ofMinutes(90)

    /**
     * A line's arrivals for the expanded card: the stop endpoint's own (authoritative, ~3 per line)
     * plus every later time the trip-updates feed has for that line up to [HORIZON], oldest first.
     */
    fun merge(line: LineDepartures, extra: List<TripStopTime>, now: Instant): List<Arrival> {
        val cutoff = now.minusSeconds(60)
        val until = now.plus(HORIZON)
        val own = line.arrivals
        val more = extra
            .filter { it.routeId.equals(line.lineId, ignoreCase = true) && !it.time.isBefore(cutoff) && !it.time.isAfter(until) }
            .filter { t -> own.none { Duration.between(it.time, t.time).abs() <= SAME_TRIP } }
            .map { Arrival(it.time, if (it.live) TimeSource.LIVE else TimeSource.SCHEDULED) }
        val all = (own + more).sortedBy { it.time }.distinctBy { it.time }
        // A LAST tag can't stand with a later time for the line in the list.
        return all.mapIndexed { i, a -> if (a.isLastOfDay && i < all.lastIndex) a.copy(isLastOfDay = false) else a }
    }
}
