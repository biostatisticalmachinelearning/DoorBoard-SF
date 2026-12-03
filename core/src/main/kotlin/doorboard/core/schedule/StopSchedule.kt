package doorboard.core.schedule

import doorboard.core.net.DoorJson
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A GTFS service pattern: weekdays it runs (Mon…Sun as "1111100"), its date range, and exceptions. */
@Serializable
data class ScheduleService(
    val days: String,
    val start: Int,
    val end: Int,
    val add: List<Int> = emptyList(),
    val remove: List<Int> = emptyList(),
) {
    fun runsOn(date: LocalDate): Boolean {
        val ymd = ymd(date)
        if (ymd in add) return true
        if (ymd in remove) return false
        return ymd in start..end && days.getOrNull(date.dayOfWeek.value - 1) == '1'
    }
}

/** Where a line is in its timetable right now. */
data class ScheduledState(
    /** The last trip before the line's next break (or, during a break, the trip that started it). */
    val lastTrip: Instant?,
    /** The first trip after that break. */
    val resumesAt: Instant?,
    /** No trip for a break's length around now: the line isn't running. */
    val inBreak: Boolean,
    /** The timetable version this came from, so its track record can be kept per version. */
    val version: String = "",
)

/**
 * The scheduled departures of the user's stops, cut from an agency's GTFS timetable (see
 * [GtfsScheduleParser]); small enough to keep on the phone. A line's "last trip" is the one before
 * the next hour without service and its "first trip" the one after, which also fits owl lines that
 * run past midnight and lines that skip a stop for part of the day.
 */
@Serializable
data class StopSchedule(
    val agency: String,
    val feedStart: Int,
    val feedEnd: Int,
    val feedVersion: String = "",
    val fetchedAtMillis: Long,
    val stopCodes: List<String>,
    val services: List<ScheduleService>,
    /** "stopCode|LINE" -> departures packed as `secondsFromServiceDayStart * 4096 + serviceIndex`, sorted. */
    val departures: Map<String, List<Int>>,
) {
    fun covers(date: LocalDate): Boolean = ymd(date) in feedStart..feedEnd

    fun lines(stopCode: String): Set<String> =
        departures.keys.filter { it.startsWith("$stopCode|") }.map { it.substringAfter('|') }.toSet()

    /** Scheduled departure times of [line] at [stopCode] on GTFS service dates [from]..[to]. */
    fun times(stopCode: String, line: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<Instant> {
        val packed = departures[key(stopCode, line)] ?: return emptyList()
        val out = mutableListOf<Instant>()
        var date = from
        while (!date.isAfter(to)) {
            val running = services.map { it.runsOn(date) }
            // GTFS times count from "noon minus 12 h" of the service date (midnight, except on DST days).
            val base = date.atTime(12, 0).atZone(zone).toInstant().minus(Duration.ofHours(12))
            for (p in packed) if (running[p and 0xFFF]) out += base.plusSeconds((p ushr 12).toLong())
            date = date.plusDays(1)
        }
        return out.sorted().distinct()
    }

    /**
     * The line's place in its timetable at [now], or null if the feed doesn't cover these dates or the
     * line doesn't stop here. Looks from yesterday's service to two days ahead.
     */
    fun state(stopCode: String, line: String, now: Instant, zone: ZoneId): ScheduledState? {
        val today = now.atZone(zone).toLocalDate()
        if (!covers(today) || key(stopCode, line) !in departures) return null
        val from = today.minusDays(1)
        val to = today.plusDays(2)
        val trips = times(stopCode, line, from, to, zone)
        val covered = { t: Instant -> covers(t.atZone(zone).toLocalDate()) }
        val gap = breakFor(trips)
        val previous = trips.lastOrNull { !it.isAfter(now.minus(LATE)) }
        val next = trips.firstOrNull { it.isAfter(now.minus(LATE)) }
        // In a break: the last trip ran a while ago and the next one is at least BREAK after it.
        val gapStart = previous ?: from.atStartOfDay(zone).toInstant()
        if (next == null || Duration.between(gapStart, next) >= gap && Duration.between(now, next) > Duration.ZERO &&
            (previous == null || Duration.between(previous, now) > LATE)
        ) {
            if (next == null && !covered(now.plus(Duration.ofDays(2)))) return null
            return ScheduledState(previous, next, inBreak = true, version = feedVersion)
        }
        // Running: the last trip is the one before the next gap of BREAK or more.
        val upcoming = trips.dropWhile { it.isBefore(next) }
        val i = upcoming.zipWithNext().indexOfFirst { (a, b) -> Duration.between(a, b) >= gap }
        if (i < 0) return ScheduledState(lastTrip = null, resumesAt = null, inBreak = false, version = feedVersion) // runs on past what we can see
        return ScheduledState(upcoming[i], upcoming[i + 1], inBreak = false, version = feedVersion)
    }

    /**
     * How long a gap must be to count as a break in service for these trips: three of the line's
     * typical intervals (the median gap), and at least [BREAK]. A bus every 70 minutes is then just a
     * sparse line, not one that has stopped.
     */
    private fun breakFor(trips: List<Instant>): Duration {
        val gaps = trips.zipWithNext { a, b -> Duration.between(a, b) }.filter { !it.isZero }.sorted()
        if (gaps.isEmpty()) return BREAK
        val typical = gaps[(gaps.size - 1) / 2]
        return maxOf(BREAK, typical.multipliedBy(3))
    }

    fun encode(): String = DoorJson.encodeToString(serializer(), this)

    companion object {
        /** The shortest gap that can count as a break in service (see [breakFor]). */
        val BREAK: Duration = Duration.ofMinutes(60)

        /** A bus this late is still "the next one", so a slightly late last bus matches its trip. */
        val LATE: Duration = Duration.ofMinutes(15)

        fun key(stopCode: String, line: String) = "$stopCode|${line.uppercase()}"

        fun decode(text: String?): StopSchedule? =
            text?.let { runCatching { DoorJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

internal fun ymd(date: LocalDate) = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth

/** Where downloaded timetables are kept between wakes (a file on the phone; not DataStore, they're bigger). */
interface ScheduleStorage {
    suspend fun load(agency: String): List<StopSchedule>
    suspend fun save(agency: String, schedules: List<StopSchedule>)
}

class InMemoryScheduleStorage : ScheduleStorage {
    private val map = mutableMapOf<String, List<StopSchedule>>()
    override suspend fun load(agency: String) = map[agency].orEmpty()
    override suspend fun save(agency: String, schedules: List<StopSchedule>) { map[agency] = schedules }
}
