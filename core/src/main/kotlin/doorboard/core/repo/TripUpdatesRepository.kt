package doorboard.core.repo

import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.net.ParseException
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.sf511.TripStopTime
import doorboard.core.sf511.TripUpdatesParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 511's full trip-updates feed (one 511 request, ~300 KB compressed / ~3.7 MB of JSON): fetched last
 * on each board refresh when 511's quota allows, and when a card is expanded; kept in memory for a
 * minute, never written to disk.
 */
class TripUpdatesRepository(
    private val http: HttpFetcher,
    private val throttle: Sf511Throttle,
    private val clock: Clock,
    private val apiKey: suspend () -> String?,
) {
    private data class Cached(val agency: String, val body: String, val at: Instant)

    /** How far ahead the last parsed feed's lines reached (see [TripUpdatesParser.parse]). */
    @Volatile var lastReach: Instant? = null
        private set

    private val mutex = Mutex()
    private var cached: Cached? = null

    /** The last feed if it's at most [SHOW_STALE_FOR] old, without a request, so a card can fill in at once. */
    suspend fun peek(agency: String, stopIds: Set<String>): Fetched<List<TripStopTime>>? = mutex.withLock {
        val c = cached?.takeIf { it.agency == agency && Duration.between(it.at, clock.instant()) <= SHOW_STALE_FOR } ?: return@withLock null
        parse(c.body, stopIds, c.at, FetchStatus.CACHED_RECENT).takeIf { it.data != null }
    }

    suspend fun forStops(agency: String, stopIds: Set<String>): Fetched<List<TripStopTime>> = mutex.withLock {
        val now = clock.instant()
        cached?.takeIf { it.agency == agency && Duration.between(it.at, now) < FRESH_FOR }?.let { c ->
            return@withLock parse(c.body, stopIds, c.at, FetchStatus.CACHED_RECENT)
        }
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) return@withLock Fetched(null, null, FetchStatus.NO_KEY)
        throttle.pausedFor()?.let { return@withLock Fetched(null, null, FetchStatus.QUOTA_LIMITED, retryIn = it) }
        val url = "https://api.511.org/transit/tripupdates?api_key=${enc(key)}&agency=${enc(agency)}&format=json"
        when (val r = http.get(HttpRequest(url, "511-trips"))) {
            is HttpResult.Ok -> {
                throttle.onResponse(r.code, r.rateLimitRemaining)
                cached = Cached(agency, r.body, now)
                parse(r.body, stopIds, now, FetchStatus.FRESH)
            }
            is HttpResult.HttpError -> {
                throttle.onResponse(r.code, r.rateLimitRemaining)
                if (r.code == 429) Fetched(null, null, FetchStatus.QUOTA_LIMITED, retryIn = throttle.pausedFor(), httpCode = 429)
                else Fetched(null, null, FetchStatus.FAILED, httpCode = r.code)
            }
            is HttpResult.NetworkError -> Fetched(null, null, FetchStatus.FAILED)
        }
    }

    private fun parse(body: String, stops: Set<String>, at: Instant, status: FetchStatus): Fetched<List<TripStopTime>> = try {
        val view = TripUpdatesParser.parse(body, stops)
        lastReach = view.reach
        Fetched(view.times, at, status)
    } catch (e: ParseException) {
        Fetched(null, null, FetchStatus.FAILED)
    }

    companion object {
        /** Re-fetch after this: under the board's one-minute refresh, so each refresh gets a fresh feed. */
        val FRESH_FOR: Duration = Duration.ofSeconds(45)

        /** Show a saved feed up to this old while a fresh one loads. */
        val SHOW_STALE_FOR: Duration = Duration.ofMinutes(5)
    }
}
