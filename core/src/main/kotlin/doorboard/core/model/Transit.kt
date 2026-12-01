package doorboard.core.model

import java.time.Instant

/** Where an arrival time came from. The board styles the two very differently. */
enum class TimeSource {
    /** Predicted from a tracked vehicle. */
    LIVE,

    /** Taken from the timetable; the vehicle may not be tracked (or may not come). */
    SCHEDULED,
}

data class Arrival(
    val time: Instant,
    val source: TimeSource,
    /** True when this is the line's last scheduled trip of the service day. */
    val isLastOfDay: Boolean = false,
)

/** Upcoming departures for one line (or one BART destination) at a stop. */
data class LineDepartures(
    val lineId: String,
    /** Short label for the route badge, e.g. "14" or "J". */
    val lineName: String,
    val destination: String,
    /** Optional badge colour as `#RRGGBB` (BART lines carry one). */
    val colorHex: String? = null,
    val arrivals: List<Arrival>,
    /** When service next starts, if nothing is predicted (tomorrow's first trip, or later today). */
    val resumesAt: Instant? = null,
    /** Service has ended for tonight. */
    val ended: Boolean = false,
    /** Too early: today's first trip hasn't come yet. */
    val notStarted: Boolean = false,
)

/** A titled column of lines inside a card, e.g. BART "North" / "South". */
data class DepartureGroup(
    val title: String?,
    val lines: List<LineDepartures>,
)

/** One card on the board: a bus stop, a BART station, etc. */
data class TransitCard(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    /** Minutes to walk from the door. 0 means never grey anything out. */
    val walkMinutes: Int = 0,
    val groups: List<DepartureGroup>,
    /** A card-level message, e.g. "BART closed · opens 5:00a" or an error. */
    val notice: String? = null,
    val fetchedAt: Instant? = null,
    val isStale: Boolean = false,
    /** Service advisories for this card, most pertinent first; shown behind a red ⓘ. */
    val alerts: List<Banner> = emptyList(),
    /** Draw this (BART) card in the compact, line-coloured style. */
    val compactBart: Boolean = false,
)
