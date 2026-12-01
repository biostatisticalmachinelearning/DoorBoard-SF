package doorboard.core.transit

import doorboard.core.net.DoorJson
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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

@Serializable
data class Candidate(val date: String, val minute: Int)

/** Today's observations for one line. */
@Serializable
data class DayTrack(
    val date: String,
    /** When the line was first seen with nothing predicted, before any arrival. */
    val firstEmptyAt: Int? = null,
    val earliest: Int? = null,
    val latest: Int? = null,
    /** Seen with nothing predicted after [latest] passed. */
    val emptyAfterLatest: Boolean = false,
)

@Serializable
data class LineHistory(
    val last: Map<DayType, List<Candidate>> = emptyMap(),
    val first: Map<DayType, List<Candidate>> = emptyMap(),
    val today: DayTrack? = null,
)

/** Learned last/first trips per line key ("agency:stop:line"). Small; stored as JSON. */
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
 * Learns each line's last and first trip from what the board sees while the screen is on.
 * A last trip counts only after the line is seen empty following it; a first trip only after
 * the line was seen empty before it. Keeps the latest last trip and earliest first trip of the
 * last 30 days per day type, so a bus missed while the screen was off doesn't stick.
 */
object ServiceHoursLearner {
    private const val KEEP = 5
    private const val RECENT_DAYS = 30L
    /** 8 pm, as minutes after 3 am: an empty line after its last bus from here on means "no more tonight". */
    private const val EVENING_MINUTE = 17 * 60
    private const val LAST_TRIP_SLACK = 5

    fun observe(state: ServiceHours, key: String, arrivals: List<Instant>, now: Instant, zone: ZoneId): ServiceHours {
        val sd = ServiceDay.of(now, zone)
        var history = state.lines[key] ?: LineHistory()
        var track = history.today
        if (track != null && track.date != sd.date.toString()) {
            history = finalize(history, track)
            track = null
        }
        track = track ?: DayTrack(sd.date.toString())

        val minutes = arrivals
            .filter { !it.isBefore(now.minusSeconds(60)) }
            .map { ServiceDay.minutesInto(sd.date, it, zone).toInt() }
            .filter { it in 0 until 1440 }

        track = if (minutes.isEmpty()) {
            track.copy(
                emptyAfterLatest = track.emptyAfterLatest || (track.latest != null && sd.minute > track.latest),
                firstEmptyAt = track.firstEmptyAt ?: sd.minute.takeIf { track.earliest == null },
            )
        } else {
            val newLatest = maxOf(track.latest ?: Int.MIN_VALUE, minutes.max())
            track.copy(
                earliest = track.earliest ?: minutes.min(),
                latest = newLatest,
                emptyAfterLatest = track.emptyAfterLatest && newLatest == track.latest,
            )
        }
        return state.copy(lines = state.lines + (key to history.copy(today = track)))
    }

    private fun finalize(h: LineHistory, track: DayTrack): LineHistory {
        val type = ServiceDay.dayTypeOf(LocalDate.parse(track.date))
        var last = h.last
        var first = h.first
        if (track.emptyAfterLatest && track.latest != null) {
            last = last + (type to (last[type].orEmpty() + Candidate(track.date, track.latest)).takeLast(KEEP))
        }
        if (track.firstEmptyAt != null && track.earliest != null && track.earliest > track.firstEmptyAt) {
            first = first + (type to (first[type].orEmpty() + Candidate(track.date, track.earliest)).takeLast(KEEP))
        }
        return h.copy(last = last, first = first)
    }

    fun status(state: ServiceHours, key: String, now: Instant, zone: ZoneId): LineHours {
        val sd = ServiceDay.of(now, zone)
        val h = state.lines[key] ?: LineHistory()
        val cutoff = sd.date.minusDays(RECENT_DAYS)
        fun recent(list: List<Candidate>?) = list.orEmpty().filter { LocalDate.parse(it.date).isAfter(cutoff) }

        val lastMin = recent(h.last[sd.dayType]).maxOfOrNull { it.minute }
        val firstMin = recent(h.first[sd.dayType]).minOfOrNull { it.minute }
        val tomorrowFirst = recent(h.first[ServiceDay.dayTypeOf(sd.date.plusDays(1))]).minOfOrNull { it.minute }
        val track = h.today?.takeIf { it.date == sd.date.toString() }

        val endedTonight = track != null && track.emptyAfterLatest && track.latest != null &&
            sd.minute > track.latest && sd.minute >= EVENING_MINUTE
        val endedLearned = lastMin != null && sd.minute > lastMin + LAST_TRIP_SLACK
        val ended = endedTonight || endedLearned
        val notStarted = !ended && firstMin != null && sd.minute < firstMin
        return LineHours(
            lastTrip = lastMin?.let(ServiceDay::clock),
            firstTrip = firstMin?.let(ServiceDay::clock),
            nextFirstTrip = (if (ended) tomorrowFirst else firstMin)?.let(ServiceDay::clock),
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
