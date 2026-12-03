package doorboard.core.transit

import doorboard.core.net.DoorJson
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import doorboard.core.schedule.ScheduledState

enum class DayType { WEEKDAY, SATURDAY, SUNDAY }

/**
 * Transit runs on service days of 3 am to 3 am, so a 12:30 am bus belongs to the evening
 * before. [minute] counts from 3 am of [date].
 */
data class ServiceDay(val date: LocalDate, val dayType: DayType, val minute: Int) {
    companion object {
        const val START_HOUR = 3L

        fun of(instant: Instant, zone: ZoneId): ServiceDay {
            val local = instant.atZone(zone).toLocalDateTime()
            val date = local.minusHours(START_HOUR).toLocalDate()
            return ServiceDay(date, dayTypeOf(date), minutesInto(date, instant, zone).toInt())
        }

        fun dayTypeOf(date: LocalDate) = when (date.dayOfWeek) {
            DayOfWeek.SATURDAY -> DayType.SATURDAY
            DayOfWeek.SUNDAY -> DayType.SUNDAY
            else -> DayType.WEEKDAY
        }

        fun minutesInto(date: LocalDate, instant: Instant, zone: ZoneId): Long =
            Duration.between(date.atTime(START_HOUR.toInt(), 0).atZone(zone).toInstant(), instant).toMinutes()

        fun clock(minute: Int): LocalTime {
            val m = ((minute + START_HOUR * 60) % 1440).toInt()
            return LocalTime.of(m / 60, m % 60)
        }
    }
}

/** What the board knows about one line's service hours right now. */
data class LineHours(
    /** Learned last trip for today's day type. */
    val lastTrip: LocalTime?,
    /** Learned first trip for today's day type. */
    val firstTrip: LocalTime?,
    /** The next first trip to show: tomorrow's after service ends, else today's. */
    val nextFirstTrip: LocalTime?,
    /** Service has ended for tonight (when nothing more is predicted). */
    val ended: Boolean,
    /** Too early: today's first trip hasn't come yet (when nothing is predicted). */
    val notStarted: Boolean,
)

/** What one service day showed for a line: its confirmed last trip and its first trip, in minutes after 3 am. */
@Serializable
data class DayRecord(
    val date: String,
    val last: Int? = null,
    val first: Int? = null,
    /** What the timetable ([scheduleVersion]) gave as that day's last trip, to check it against [last]. */
    val scheduledLast: Int? = null,
    val scheduleVersion: String? = null,
)

/** Today's observations for one line. */
@Serializable
data class DayTrack(
    val date: String,
    /** When the line was first seen with nothing predicted, before any arrival (evidence for a first trip). */
    val firstEmptyAt: Int? = null,
    val earliest: Int? = null,
    val latest: Int? = null,
    /** The deep feed showed nothing after [latest] for well over two headways: tonight's last trip. */
    val confirmedLast: Int? = null,
    /** The timetable's last trip for today (the latest it gave), and its version. */
    val scheduledLast: Int? = null,
    val scheduleVersion: String? = null,
)

@Serializable
data class LineHistory(
    /** Recent service days, newest last (up to [ServiceHoursLearner.KEEP_DAYS]). */
    val days: List<DayRecord> = emptyList(),
    val today: DayTrack? = null,
)

/** Learned service per line key ("agency:stop:line"). Small; stored as JSON. */
@Serializable
data class ServiceHours(val lines: Map<String, LineHistory> = emptyMap()) {
    fun encode(): String = DoorJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): ServiceHours =
            text?.let { runCatching { DoorJson.decodeFromString(serializer(), it) }.getOrNull() } ?: ServiceHours()

        fun key(agency: String, stopCode: String, line: String) = "$agency:$stopCode:${line.uppercase()}"
    }
}

/**
 * Works out each line's last and first trips from evidence, strongest first:
 *  1. Tonight's deep trip-updates feed: a final bus with nothing after it for well over two headways,
 *     although the feed reaches further, is the last bus ([observeDeep]).
 *  2. The agency's timetable ([ScheduledState]), when it covers today.
 *  3. The trend: the median of the last trips confirmed on recent days of the same kind (weekday,
 *     Saturday, Sunday), and likewise for first trips. One odd day doesn't move a median.
 * Any bus seen today later than an expected last trip cancels it for today.
 *
 * The timetable is a starting point, not the final word: each day keeps the timetable's last trip next
 * to the confirmed one. When the two most recent such days disagree (by more than [AGREE_MINUTES]),
 * that line stops using that timetable version and falls back on the trend until a new version comes.
 */
object ServiceHoursLearner {
    const val KEEP_DAYS = 60L
    /** A trend needs at least this many days. */
    private const val MIN_DAYS = 2
    /** At most this many recent days count towards a trend. */
    private const val TREND_DAYS = 10
    private const val LAST_TRIP_SLACK = 5
    /** Headway assumed when the feed shows too few buses to measure one. */
    private const val DEFAULT_HEADWAY = 30
    /** The timetable's and the confirmed last trip "agree" within this. */
    const val AGREE_MINUTES = 10

    /**
     * Records one fresh answer from the board's stop request. [arrivalsOnly]: the times come from a
     * partial source (e.g. the expanded card's extra times), so they can show buses running but
     * never that the line is empty.
     */
    fun observe(state: ServiceHours, key: String, arrivals: List<Instant>, now: Instant, zone: ZoneId, arrivalsOnly: Boolean = false): ServiceHours {
        val sd = ServiceDay.of(now, zone)
        val (history, current) = rolled(state.lines[key] ?: LineHistory(), sd)
        val minutes = arrivals
            .filter { !it.isBefore(now.minusSeconds(60)) }
            .map { ServiceDay.minutesInto(sd.date, it, zone).toInt() }
            .filter { it in 0 until 1440 }
        if (minutes.isEmpty() && arrivalsOnly) return state
        val track = if (minutes.isEmpty()) {
            current.copy(firstEmptyAt = current.firstEmptyAt ?: sd.minute.takeIf { current.earliest == null })
        } else {
            val latest = maxOf(current.latest ?: Int.MIN_VALUE, minutes.max())
            current.copy(
                earliest = current.earliest ?: minutes.min(),
                latest = latest,
                // A bus after tonight's confirmed last trip means it wasn't the last.
                confirmedLast = current.confirmedLast?.takeIf { latest <= it },
            )
        }
        return state.copy(lines = state.lines + (key to history.copy(today = track)))
    }

    /**
     * Records the deep trip-updates feed for a line: [times] are all its predicted times at this stop,
     * and [reach] how far ahead the feed's lines typically reach. When the latest bus is followed by
     * nothing for over two headways (plus slack) within the feed's reach, it is tonight's last bus,
     * unless the timetable expects a later one beyond what the feed can see.
     */
    fun observeDeep(state: ServiceHours, key: String, times: List<Instant>, reach: Instant, now: Instant, zone: ZoneId, scheduled: ScheduledState? = null): ServiceHours {
        val updated = observe(state, key, times, now, zone, arrivalsOnly = true).let { withScheduledLast(it, key, scheduled, now, zone) }
        val sd = ServiceDay.of(now, zone)
        val history = updated.lines[key] ?: LineHistory()
        val track = history.today?.takeIf { it.date == sd.date.toString() } ?: return updated
        val latest = track.latest ?: return updated
        val upcoming = times.filter { !it.isBefore(now) }.sorted()
            .map { ServiceDay.minutesInto(sd.date, it, zone).toInt() }
        // Only a feed that lists the line can show what comes after its buses.
        if (upcoming.isEmpty()) return updated
        val headway = upcoming.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted().let { if (it.isEmpty()) DEFAULT_HEADWAY else it[(it.size - 1) / 2] }
        val reachMinute = ServiceDay.minutesInto(sd.date, reach, zone).toInt()
        val quietAfter = reachMinute - latest
        // The timetable can only ask us to wait for a later bus the feed can't see yet. If the feed reaches
        // past the timetable's last trip and that bus isn't there, the feed wins (and the agreement check
        // records the disagreement).
        val timetableExpectsMore = scheduled != null && !scheduled.inBreak && scheduled.lastTrip != null &&
            ServiceDay.minutesInto(sd.date, scheduled.lastTrip, zone) > latest + LAST_TRIP_SLACK * 2 &&
            scheduled.lastTrip.isAfter(reach)
        if (quietAfter < 2 * headway + 15 || timetableExpectsMore) return updated
        return updated.copy(lines = updated.lines + (key to history.copy(today = track.copy(confirmedLast = latest))))
    }

    /** Notes the timetable's last trip for today (the latest seen for this version), for the agreement check. */
    private fun withScheduledLast(state: ServiceHours, key: String, scheduled: ScheduledState?, now: Instant, zone: ZoneId): ServiceHours {
        val last = scheduled?.lastTrip ?: return state
        val sd = ServiceDay.of(now, zone)
        val (history, track) = rolled(state.lines[key] ?: LineHistory(), sd)
        val minute = ServiceDay.minutesInto(sd.date, last, zone).toInt().takeIf { it in 0 until 1440 } ?: return state
        val keep = if (track.scheduleVersion == scheduled.version) maxOf(track.scheduledLast ?: minute, minute) else minute
        return state.copy(lines = state.lines + (key to history.copy(today = track.copy(scheduledLast = keep, scheduleVersion = scheduled.version))))
    }

    private fun comparable(h: LineHistory, version: String) =
        h.days.filter { it.last != null && it.scheduledLast != null && it.scheduleVersion == version }

    private fun agrees(d: DayRecord) = kotlin.math.abs(d.last!! - d.scheduledLast!!) <= AGREE_MINUTES

    /** False when the two most recent days checked against timetable [version] both disagreed. */
    fun timetableTrusted(h: LineHistory, version: String): Boolean {
        val recent = comparable(h, version).takeLast(2)
        return !(recent.size == 2 && recent.none(::agrees))
    }

    /** (days that agreed, days checked) against timetable [version], within the kept days. */
    fun agreement(h: LineHistory, version: String): Pair<Int, Int> {
        val days = comparable(h, version)
        return days.count(::agrees) to days.size
    }

    /** Starts a new [DayTrack] when the service day changes, keeping what the old one confirmed. */
    private fun rolled(h: LineHistory, sd: ServiceDay): Pair<LineHistory, DayTrack> {
        val track = h.today
        if (track != null && track.date == sd.date.toString()) return h to track
        var days = h.days
        if (track != null) {
            val first = track.earliest?.takeIf { e -> track.firstEmptyAt != null && e > track.firstEmptyAt }
            if (track.confirmedLast != null || first != null || track.scheduledLast != null) {
                days = days + DayRecord(track.date, track.confirmedLast, first, track.scheduledLast, track.scheduleVersion)
            }
        }
        val cutoff = sd.date.minusDays(KEEP_DAYS)
        days = days.filter { LocalDate.parse(it.date).isAfter(cutoff) }.takeLast(KEEP_DAYS.toInt())
        return h.copy(days = days) to DayTrack(sd.date.toString())
    }

    /** The lower median of the most recent values for days of [type], within [KEEP_DAYS]; needs [MIN_DAYS]. */
    private fun trend(h: LineHistory, type: DayType, today: LocalDate, pick: (DayRecord) -> Int?): Int? {
        val cutoff = today.minusDays(KEEP_DAYS)
        val values = h.days
            .filter { LocalDate.parse(it.date).let { d -> d.isAfter(cutoff) && d.isBefore(today) && ServiceDay.dayTypeOf(d) == type } }
            .mapNotNull(pick).takeLast(TREND_DAYS).sorted()
        return if (values.size < MIN_DAYS) null else values[(values.size - 1) / 2]
    }

    fun status(state: ServiceHours, key: String, now: Instant, zone: ZoneId, timetable: ScheduledState? = null): LineHours {
        val sd = ServiceDay.of(now, zone)
        val h = state.lines[key] ?: LineHistory()
        // A timetable version that disagreed with what ran on the last two checked days is set aside.
        val scheduled = timetable?.takeIf { timetableTrusted(h, it.version) }
        val track = h.today?.takeIf { it.date == sd.date.toString() }
        val clock = { i: Instant -> i.atZone(zone).toLocalTime() }
        val learnedFirst = trend(h, sd.dayType, sd.date) { it.first }
        val tomorrowFirst = trend(h, ServiceDay.dayTypeOf(sd.date.plusDays(1)), sd.date.plusDays(1)) { it.first }
        val seenLatest = track?.latest
        val confirmed = track?.confirmedLast

        if (scheduled != null && confirmed == null) {
            if (scheduled.inBreak) {
                return LineHours(scheduled.lastTrip?.let(clock), null, scheduled.resumesAt?.let(clock), ended = true, notStarted = false)
            }
            val lastMin = scheduled.lastTrip?.let { ServiceDay.minutesInto(sd.date, it, zone).toInt() }
            val contradicted = lastMin != null && seenLatest != null && seenLatest > lastMin + LAST_TRIP_SLACK
            return LineHours(
                lastTrip = scheduled.lastTrip?.takeUnless { contradicted }?.let(clock),
                firstTrip = null,
                nextFirstTrip = scheduled.resumesAt?.let(clock),
                ended = false,
                notStarted = false,
            )
        }

        val learnedLast = trend(h, sd.dayType, sd.date) { it.last }
        val lastMin = confirmed ?: learnedLast?.takeUnless { seenLatest != null && seenLatest > it + LAST_TRIP_SLACK }
        val ended = lastMin != null && sd.minute > lastMin + LAST_TRIP_SLACK
        val notStarted = !ended && learnedFirst != null && sd.minute < learnedFirst
        val next = scheduled?.resumesAt?.let(clock) ?: (if (ended) tomorrowFirst else learnedFirst)?.let(ServiceDay::clock)
        return LineHours(
            lastTrip = lastMin?.let(ServiceDay::clock),
            firstTrip = learnedFirst?.let(ServiceDay::clock),
            nextFirstTrip = next,
            ended = ended,
            notStarted = notStarted,
        )
    }
}

/** Where learned service hours are kept between wakes. */
interface ServiceHoursStorage {
    suspend fun load(): ServiceHours
    suspend fun save(hours: ServiceHours)
}

class InMemoryServiceHoursStorage : ServiceHoursStorage {
    private var hours = ServiceHours()
    override suspend fun load() = hours
    override suspend fun save(hours: ServiceHours) { this.hours = hours }
}
