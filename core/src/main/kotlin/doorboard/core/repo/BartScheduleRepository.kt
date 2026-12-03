package doorboard.core.repo

import doorboard.core.bart.BartScheduleParser
import doorboard.core.bart.BartScheduleStorage
import doorboard.core.bart.BartStationSchedule
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Today's BART schedule for the configured station: fetched once per service day (it runs past
 * midnight, so until 3 am "today" is the day before), with the route list for line colours. Two small
 * BART API requests a day; BART's API has no 511-style quota.
 */
class BartScheduleRepository(
    private val http: HttpFetcher,
    private val clock: Clock,
    private val apiKey: suspend () -> String?,
    private val storage: BartScheduleStorage,
    private val zone: ZoneId,
    private val baseUrl: String = "https://api.bart.gov/api/",
) {
    private val mutex = Mutex()
    private var loaded: BartStationSchedule? = null
    private var loadedOnce = false

    private suspend fun stored(): BartStationSchedule? {
        if (!loadedOnce) { loaded = storage.load(); loadedOnce = true }
        return loaded
    }

    private fun serviceDate(): LocalDate = clock.instant().atZone(zone).minusHours(3).toLocalDate()

    /** The stored schedule for [station] if it's for today's service day. */
    suspend fun current(station: String): BartStationSchedule? = mutex.withLock {
        stored()?.takeIf { it.station.equals(station, ignoreCase = true) && it.date == serviceDate().toString() }
    }

    /** The stored schedule for [station] whatever its date (for Settings). */
    suspend fun latest(station: String): BartStationSchedule? = mutex.withLock { stored()?.takeIf { it.station.equals(station, ignoreCase = true) } }

    suspend fun refreshIfNeeded(station: String): BartStationSchedule? = mutex.withLock {
        val date = serviceDate()
        stored()?.takeIf { it.station.equals(station, ignoreCase = true) && it.date == date.toString() }?.let { return@withLock it }
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) return@withLock null
        val routes = http.get(HttpRequest("${baseUrl}route.aspx?cmd=routes&key=${enc(key)}&json=y", "bart-schedule")) as? HttpResult.Ok ?: return@withLock null
        val day = date.format(DateTimeFormatter.ofPattern("MM/dd/yyyy"))
        val sched = http.get(HttpRequest("${baseUrl}sched.aspx?cmd=stnsched&orig=${enc(station)}&date=$day&key=${enc(key)}&json=y", "bart-schedule")) as? HttpResult.Ok
            ?: return@withLock null
        val parsed = runCatching { BartScheduleParser.parse(sched.body, routes.body, date, zone, clock.instant()) }.getOrNull() ?: return@withLock null
        loaded = parsed
        storage.save(parsed)
        parsed
    }
}
