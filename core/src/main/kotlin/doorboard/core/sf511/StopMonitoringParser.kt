package doorboard.core.sf511

import doorboard.core.model.TimeSource
import doorboard.core.net.ParseException
import doorboard.core.net.bool
import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseInstant
import doorboard.core.net.parseTree
import doorboard.core.net.str
import java.time.Instant

data class StopPrediction(
    /** Route number for the badge, e.g. "9", "14R", "N". */
    val lineRef: String,
    /** Route name, e.g. "SAN BRUNO". */
    val routeName: String,
    val directionRef: String,
    val destination: String,
    val arrival: Instant,
    val source: TimeSource,
    val stopName: String?,
)

/** Parses 511 SIRI StopMonitoring JSON (any agency). */
object StopMonitoringParser {
    fun parse(body: String): List<StopPrediction> {
        val root = parseTree(body)
        val delivery = root.obj("ServiceDelivery") ?: root.obj("Siri").obj("ServiceDelivery")
            ?: throw ParseException("no ServiceDelivery")
        if (delivery["StopMonitoringDelivery"] == null) throw ParseException("no StopMonitoringDelivery")
        return delivery.listAt("StopMonitoringDelivery")
            .flatMap { it.listAt("MonitoredStopVisit") }
            .mapNotNull(::visit)
    }

    private fun visit(v: kotlinx.serialization.json.JsonElement): StopPrediction? {
        val journey = v.obj("MonitoredVehicleJourney") ?: return null
        val call = journey.obj("MonitoredCall") ?: return null
        val lineRef = journey.str("LineRef")?.takeIf { it.isNotBlank() } ?: return null

        val expected = parseInstant(call.str("ExpectedArrivalTime")) ?: parseInstant(call.str("ExpectedDepartureTime"))
        val aimed = parseInstant(call.str("AimedArrivalTime")) ?: parseInstant(call.str("AimedDepartureTime"))
        // Live only when a tracked vehicle produced the estimate.
        val live = journey.bool("Monitored") && expected != null
        val time = (if (live) expected else aimed ?: expected) ?: return null

        val destination = (call.str("DestinationDisplay")?.takeIf { it.isNotBlank() } ?: journey.str("DestinationName").orEmpty())
            .replace('`', '\'')
        return StopPrediction(
            lineRef = lineRef,
            routeName = journey.str("PublishedLineName").orEmpty(),
            directionRef = journey.str("DirectionRef").orEmpty(),
            destination = destination,
            arrival = time,
            source = if (live) TimeSource.LIVE else TimeSource.SCHEDULED,
            stopName = call.str("StopPointName"),
        )
    }
}
