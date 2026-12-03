package doorboard.core.bart

import doorboard.core.net.DoorJson
import doorboard.core.net.ParseException
import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import doorboard.core.schedule.ScheduledState
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class BartScheduledTrain(val platform: String, val colour: String, val head: String, val departsAtMillis: Long)

/**
 * One station's BART schedule for one service day (`sched.aspx?cmd=stnsched`), with each train's line
 * colour from BART's route list. BART publishes the schedule in effect for any date, so fetching
 * today's once a day is always current.
 */
@Serializable
data class BartStationSchedule(
    val station: String,
    /** The service date (BART's day runs past midnight). */
    val date: String,
    val fetchedAtMillis: Long,
    val trains: List<BartScheduledTrain>,
) {
    /**
     * A live departure group's place in tonight's schedule: its trains are those at [platform] with
     * line [colour]; when that covers several destinations, the ones sharing a word with
     * [destination] ("SF Airport" ~ "San Francisco Int'l Airport/Millbrae"). Null for another
     * service day or no matching trains.
     */
    fun state(platform: String?, colour: String?, destination: String, now: Instant): ScheduledState? {
        val nowDate = now.atZone(ZONE).minusHours(3).toLocalDate().toString()
        if (nowDate != date || colour == null) return null
        var trains = trains.filter { it.colour.equals(colour, ignoreCase = true) && (platform == null || it.platform == digits(platform)) }
        if (trains.map { it.head }.distinct().size > 1) {
            val wanted = words(destination)
            trains.filter { words(it.head).any(wanted::contains) }.takeIf { it.isNotEmpty() }?.let { trains = it }
        }
        val last = trains.maxOfOrNull { it.departsAtMillis }?.let(Instant::ofEpochMilli) ?: return null
        val ended = Duration.between(last, now) > LATE
        return ScheduledState(lastTrip = last, resumesAt = null, inBreak = ended, version = VERSION)
    }

    fun encode(): String = DoorJson.encodeToString(serializer(), this)

    companion object {
        /** BART publishes no schedule versions; its day's schedule is always the one in effect. */
        const val VERSION = "bart"
        private val LATE: Duration = Duration.ofMinutes(5)
        private val ZONE: ZoneId = ZoneId.of("America/Los_Angeles")
        internal fun digits(s: String) = s.filter(Char::isDigit)
        internal fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }.toSet()

        fun decode(text: String?): BartStationSchedule? =
            text?.let { runCatching { DoorJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

object BartScheduleParser {
    private val clock = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)

    /** Route number ("ROUTE 1") -> line colour, from `route.aspx?cmd=routes`. */
    fun routeColours(routesJson: String): Map<String, String> {
        val routes = parseTree(routesJson).obj("root")?.obj("routes") ?: throw ParseException("no routes")
        return routes.listAt("route").mapNotNull { r ->
            val n = r.str("number") ?: return@mapNotNull null
            val hex = r.str("hexcolor") ?: return@mapNotNull null
            "ROUTE $n" to hex.lowercase()
        }.toMap()
    }

    fun parse(schedJson: String, routesJson: String, date: LocalDate, zone: ZoneId, fetchedAt: Instant): BartStationSchedule {
        val colours = routeColours(routesJson)
        val station = parseTree(schedJson).obj("root")?.obj("station") ?: throw ParseException("no station")
        val trains = station.listAt("item").mapNotNull { i ->
            val time = i.str("@origTime")?.let { runCatching { LocalTime.parse(it.trim().uppercase(), clock) }.getOrNull() } ?: return@mapNotNull null
            // The service day runs past midnight: times before 3 am are the next calendar day.
            val day = if (time.isBefore(LocalTime.of(3, 0))) date.plusDays(1) else date
            BartScheduledTrain(
                platform = BartStationSchedule.digits(i.str("@platform").orEmpty()),
                colour = colours[i.str("@line")] ?: return@mapNotNull null,
                head = i.str("@trainHeadStation").orEmpty(),
                departsAtMillis = day.atTime(time).atZone(zone).toInstant().toEpochMilli(),
            )
        }
        return BartStationSchedule(station.str("abbr").orEmpty(), date.toString(), fetchedAt.toEpochMilli(), trains)
    }
}

/** Where today's BART schedule is kept between wakes (a small file on the phone). */
interface BartScheduleStorage {
    suspend fun load(): BartStationSchedule?
    suspend fun save(schedule: BartStationSchedule)
}

class InMemoryBartScheduleStorage : BartScheduleStorage {
    private var s: BartStationSchedule? = null
    override suspend fun load() = s
    override suspend fun save(schedule: BartStationSchedule) { s = schedule }
}
