package doorboard.core.repo

import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.net.ParseException
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.sf511.TripStopTime
import doorboard.core.sf511.TripUpdatesParser
import doorboard.core.sf511.TripUpdatesView
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    /** Reading the ~3.7 MB feed takes ~2 s on a slow phone: never on the main thread. */
    private val parseOn: CoroutineDispatcher = Dispatchers.Default,
) {
    /** The last feed, and what was read from it (for [parsedFor] stops). */
    private data class Cached(val agency: String, val body: String, val at: Instant, val parsedFor: Set<String>, val view: TripUpdatesView)

    @Volatile private var cached: Cached? = null

    /** One download at a time. Readers ([peek]) never wait for it. */
    private val download = Mutex()

    /** How far ahead the last parsed feed's lines reached (see [TripUpdatesParser.parse]). */
    @Volatile var lastReach: Instant? = null
        private set

    /** How many times the feed has been read (for tests: a card should reuse what's been read). */
    @Volatile var parses = 0
        private set

    /**
     * The last feed if it's at most [SHOW_STALE_FOR] old, without a request and without waiting for a
     * download in progress, so an expanded card fills in at once.
     */
    suspend fun peek(agency: String, stopIds: Set<String>): Fetched<List<TripStopTime>>? {
        val c = cached?.takeIf { it.agency == agency && Duration.between(it.at, clock.instant()) <= SHOW_STALE_FOR } ?: return null
        return fromCache(c, stopIds, FetchStatus.CACHED_RECENT).takeIf { it.data != null }
    }

    suspend fun forStops(agency: String, stopIds: Set<String>): Fetched<List<TripStopTime>> = download.withLock {
        val now = clock.instant()
        cached?.takeIf { it.agency == agency && Duration.between(it.at, now) < FRESH_FOR }?.let { c ->
            return@withLock fromCache(c, stopIds, FetchStatus.CACHED_RECENT)
        }
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) return@withLock Fetched(null, null, FetchStatus.NO_KEY)
        throttle.pausedFor()?.let { return@withLock Fetched(null, null, FetchStatus.QUOTA_LIMITED, retryIn = it) }
        val url = "https://api.511.org/transit/tripupdates?api_key=${enc(key)}&agency=${enc(agency)}&format=json"
        when (val r = http.get(HttpRequest(url, "511-trips"))) {
            is HttpResult.Ok -> {
                throttle.onResponse(r.code, r.rateLimitRemaining)
                val view = parse(r.body, stopIds) ?: return@withLock Fetched(null, null, FetchStatus.FAILED)
                cached = Cached(agency, r.body, now, stopIds, view)
                Fetched(view.times, now, FetchStatus.FRESH)
            }
            is HttpResult.HttpError -> {
                throttle.onResponse(r.code, r.rateLimitRemaining)
                if (r.code == 429) Fetched(null, null, FetchStatus.QUOTA_LIMITED, retryIn = throttle.pausedFor(), httpCode = 429)
                else Fetched(null, null, FetchStatus.FAILED, httpCode = r.code)
            }
            is HttpResult.NetworkError -> Fetched(null, null, FetchStatus.FAILED)
        }
    }

    /** [stopIds]' times from the cached feed: no new read when they were already read for. */
    private suspend fun fromCache(c: Cached, stopIds: Set<String>, status: FetchStatus): Fetched<List<TripStopTime>> {
        if (c.parsedFor.containsAll(stopIds)) return Fetched(c.view.times.filter { it.stopId in stopIds }, c.at, status)
        val wanted = c.parsedFor + stopIds
        val view = parse(c.body, wanted) ?: return Fetched(null, null, FetchStatus.FAILED)
        if (cached === c) cached = c.copy(parsedFor = wanted, view = view)
        return Fetched(view.times.filter { it.stopId in stopIds }, c.at, status)
    }

    private suspend fun parse(body: String, stops: Set<String>): TripUpdatesView? = withContext(parseOn) {
        parses++
        try {
            TripUpdatesParser.parse(body, stops).also { lastReach = it.reach }
        } catch (e: ParseException) {
            null
        }
    }

    companion object {
        /** Re-fetch after this: under the board's one-minute refresh, so each refresh gets a fresh feed. */
        val FRESH_FOR: Duration = Duration.ofSeconds(45)

        /** Show a saved feed up to this old while a fresh one loads. */
        val SHOW_STALE_FOR: Duration = Duration.ofMinutes(5)
    }
}
