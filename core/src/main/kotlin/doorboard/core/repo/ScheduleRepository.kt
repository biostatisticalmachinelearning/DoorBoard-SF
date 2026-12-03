package doorboard.core.repo

import doorboard.core.net.HttpRequest
import doorboard.core.net.StreamFetcher
import doorboard.core.net.StreamResult
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.schedule.GtfsScheduleParser
import doorboard.core.schedule.ScheduleStorage
import doorboard.core.schedule.StopSchedule
import doorboard.core.schedule.ymd
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/**
 * Each agency's published timetable (511 `transit/datafeeds`, one request, ~9 MB for Muni), cut down
 * to the user's stops. Downloaded when there's none for these stops, it's over a week old, or it has
 * ended; never while 511 is pausing us. 511 often publishes the *next* timetable before it starts, so
 * the current and an upcoming one are kept side by side and [forDate] picks the one that applies.
 */
class ScheduleRepository(
    private val http: StreamFetcher,
    private val throttle: Sf511Throttle,
    private val clock: Clock,
    private val apiKey: suspend () -> String?,
    private val storage: ScheduleStorage,
    private val zone: ZoneId,
    private val baseUrl: String = "https://api.511.org/transit/",
) {
    private val mutex = Mutex()
    private val loaded = mutableMapOf<String, List<StopSchedule>>()

    suspend fun all(agency: String): List<StopSchedule> = mutex.withLock { schedules(agency) }

    /** The timetable that covers [date], if any. */
    suspend fun forDate(agency: String, date: LocalDate): StopSchedule? = all(agency).firstOrNull { it.covers(date) }

    private suspend fun schedules(agency: String) = loaded.getOrPut(agency) { storage.load(agency) }

    /**
     * Downloads the timetable when it's due: none for these stops, over a week old, ended, not yet
     * covering today (daily), or [suspect] (a line's buses disagreed with it; daily).
     */
    suspend fun refreshIfNeeded(agency: String, stopCodes: Set<String>, suspect: Boolean = false, force: Boolean = false): List<StopSchedule> = mutex.withLock {
        val now = clock.instant()
        val today = now.atZone(zone).toLocalDate()
        val have = schedules(agency).filter { ymd(today) <= it.feedEnd } // ended timetables are dropped
        val newest = have.maxByOrNull { it.fetchedAtMillis }
        val stale = newest == null ||
            !newest.stopCodes.containsAll(stopCodes) ||
            Duration.ofMillis(now.toEpochMilli() - newest.fetchedAtMillis) > MAX_AGE ||
            (have.none { it.covers(today) } || suspect) && Duration.ofMillis(now.toEpochMilli() - newest.fetchedAtMillis) > RETRY_UNCOVERED
        if (!(stale || force) || stopCodes.isEmpty()) return@withLock have
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty() || throttle.pausedFor() != null) return@withLock have
        val url = "${baseUrl}datafeeds?api_key=${enc(key)}&operator_id=${enc(agency)}"
        when (val r = http.stream(HttpRequest(url, "511-schedule")) { GtfsScheduleParser.parse(it, agency, stopCodes, now) }) {
            is StreamResult.Ok -> {
                throttle.onResponse(r.code, r.rateLimitRemaining)
                // Keep the new one plus any other timetable still to come or still running (by version).
                val kept = (listOf(r.value) + have.filter { it.feedVersion != r.value.feedVersion && it.stopCodes.containsAll(stopCodes) })
                    .sortedBy { it.feedStart }.takeLast(2)
                loaded[agency] = kept
                storage.save(agency, kept)
                kept
            }
            is StreamResult.HttpError -> { throttle.onResponse(r.code, r.rateLimitRemaining); have }
            is StreamResult.NetworkError -> have
        }
    }

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(7)
        /** When no timetable covers today yet, or the timetable disagrees with what ran, look again at most daily. */
        val RETRY_UNCOVERED: Duration = Duration.ofDays(1)
    }
}
