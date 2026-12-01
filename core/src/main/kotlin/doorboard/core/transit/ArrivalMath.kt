package doorboard.core.transit

import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import java.time.Duration
import java.time.Instant

/** Pure arithmetic for turning arrival instants into what the board shows. */
object ArrivalMath {
    /** Whole minutes from [now] until [arrival], floored (so 59 s → 0, −30 s → −1). */
    fun minutesUntil(arrival: Instant, now: Instant): Long =
        Math.floorDiv(Duration.between(now, arrival).seconds, 60L)

    /**
     * Whole minutes, with 0 for anything due now or just gone. A number (not "Now") keeps
     * every time the same width, so a row of three never wraps.
     */
    fun label(arrival: Instant, now: Instant): String = minutesUntil(arrival, now).coerceAtLeast(0).toString()

    /**
     * Arrivals worth showing: drops anything that left more than a minute ago,
     * sorts by time and keeps at most [max].
     */
    fun upcoming(arrivals: List<Arrival>, now: Instant, max: Int = 3): List<Arrival> {
        val cutoff = now.minusSeconds(60)
        return arrivals
            .filter { !it.time.isBefore(cutoff) }
            .sortedBy { it.time }
            .take(max)
    }

    /** Can you still make it if you leave now? A walk of 0 means always yes. */
    fun isCatchable(arrival: Arrival, now: Instant, walkMinutes: Int): Boolean =
        walkMinutes <= 0 || minutesUntil(arrival.time, now) >= walkMinutes

    /**
     * "Leave in N min" / "Leave now" for the earliest arrival at this stop you can still make.
     * Null when the walk is 0 (the chip would just repeat the time) or nothing is catchable.
     */
    fun leaveChip(lines: List<LineDepartures>, now: Instant, walkMinutes: Int): String? {
        if (walkMinutes <= 0) return null
        val first = lines
            .flatMap { it.arrivals }
            .filter { isCatchable(it, now, walkMinutes) }
            .minByOrNull { it.time }
            ?: return null
        val leaveIn = minutesUntil(first.time, now) - walkMinutes
        return if (leaveIn <= 1) "Leave now" else "Leave in $leaveIn min"
    }
}
