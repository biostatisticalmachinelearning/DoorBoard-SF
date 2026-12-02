package doorboard.core.repo

import doorboard.core.bart.BartEtd
import doorboard.core.bart.BartEtdParser
import doorboard.core.bart.BartColourHistory
import doorboard.core.bart.BartColourStore
import doorboard.core.bart.BartColours
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.net.ParseException
import doorboard.core.sf511.StopMonitoringParser
import doorboard.core.sf511.StopPrediction
import kotlinx.serialization.Serializable
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration
import java.time.Instant

enum class FetchStatus {
    /** Just fetched. */
    FRESH,

    /** Fetched less than 30 s ago; served from cache without a request. */
    CACHED_RECENT,

    /** Over the 511 budget; serving cache. See [Fetched.retryIn]. */
    QUOTA_LIMITED,

    /** No API key configured. */
    NO_KEY,

    /** Network, HTTP or parse failure; serving cache if any. */
    FAILED,
}

data class Fetched<T>(
    val data: T?,
    val fetchedAt: Instant?,
    val status: FetchStatus,
    val retryIn: Duration? = null,
    val httpCode: Int? = null,
)

/** Raw response bodies are cached and re-parsed on read; they are small (a few KB). */
@Serializable
data class CachedBody(val body: String, val fetchedAtMillis: Long) {
    val fetchedAt: Instant get() = Instant.ofEpochMilli(fetchedAtMillis)
}

interface BodyCache {
    suspend fun get(key: String): CachedBody?
    suspend fun put(key: String, value: CachedBody)
}

class InMemoryBodyCache : BodyCache {
    private val map = mutableMapOf<String, CachedBody>()
    override suspend fun get(key: String) = map[key]
    override suspend fun put(key: String, value: CachedBody) { map[key] = value }
}

/** Never ask a source for the same thing more than once every 30 s, however often the phone wakes. */
val MIN_REFETCH: Duration = Duration.ofSeconds(30)

internal fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

/**
 * Shared fetch-with-cache flow. When [throttle] is set (511 requests), nothing is sent while it
 * is paused after a 429, and every answer's RateLimit-Remaining is reported to it.
 * [parse] may throw [ParseException].
 */
internal suspend fun <T> cachedFetch(
    cache: BodyCache,
    cacheKey: String,
    clock: Clock,
    http: HttpFetcher,
    request: () -> HttpRequest?,
    noKey: Boolean,
    throttle: Sf511Throttle?,
    parse: (String) -> T,
    freshFor: Duration = MIN_REFETCH,
): Fetched<T> {
    val now = clock.instant()
    val cached = cache.get(cacheKey)
    val cachedData = cached?.let { runCatching { parse(it.body) }.getOrNull() }
    fun fromCache(status: FetchStatus, retryIn: Duration? = null, code: Int? = null) =
        Fetched(cachedData, cached?.fetchedAt, status, retryIn, code)

    if (cached != null && cachedData != null && Duration.between(cached.fetchedAt, now) < freshFor) {
        return fromCache(FetchStatus.CACHED_RECENT)
    }
    if (noKey) return fromCache(FetchStatus.NO_KEY)
    throttle?.pausedFor()?.let { return fromCache(FetchStatus.QUOTA_LIMITED, retryIn = it) }
    val req = request() ?: return fromCache(FetchStatus.NO_KEY)

    return when (val r = http.get(req)) {
        is HttpResult.Ok -> try {
            throttle?.onResponse(r.code, r.rateLimitRemaining)
            val data = parse(r.body)
            cache.put(cacheKey, CachedBody(r.body, now.toEpochMilli()))
            Fetched(data, now, FetchStatus.FRESH)
        } catch (e: ParseException) {
            fromCache(FetchStatus.FAILED, code = r.code)
        }
        is HttpResult.HttpError -> {
            throttle?.onResponse(r.code, r.rateLimitRemaining)
            if (r.code == 429 && throttle != null) fromCache(FetchStatus.QUOTA_LIMITED, retryIn = throttle.pausedFor(), code = 429)
            else fromCache(FetchStatus.FAILED, code = r.code)
        }
        is HttpResult.NetworkError -> fromCache(FetchStatus.FAILED)
    }
}

internal suspend fun <T> peekCache(cache: BodyCache, key: String, parse: (String) -> T): Fetched<T>? {
    val c = cache.get(key) ?: return null
    val data = runCatching { parse(c.body) }.getOrNull() ?: return null
    return Fetched(data, c.fetchedAt, FetchStatus.CACHED_RECENT)
}

/** 511 StopMonitoring for any agency, behind the cache, the 30 s rule and the 511 throttle. */
class TransitRepository(
    private val http: HttpFetcher,
    private val throttle: Sf511Throttle,
    private val cache: BodyCache,
    private val clock: Clock,
    private val apiKey: suspend () -> String?,
    private val baseUrl: String = "https://api.511.org/transit/",
) {
    /** Cached data only, never a request. Null when nothing is cached. */
    suspend fun peek(agency: String, stopCode: String): Fetched<List<StopPrediction>>? =
        peekCache(cache, "511:sm:$agency:$stopCode", StopMonitoringParser::parse)

    suspend fun stop(agency: String, stopCode: String): Fetched<List<StopPrediction>> {
        val key = apiKey()?.trim().orEmpty()
        return cachedFetch(
            cache = cache,
            cacheKey = "511:sm:$agency:$stopCode",
            clock = clock,
            http = http,
            request = {
                HttpRequest(
                    "${baseUrl}StopMonitoring?api_key=${enc(key)}&agency=${enc(agency)}&stopcode=${enc(stopCode)}&format=json",
                    source = "511",
                )
            },
            noKey = key.isEmpty(),
            throttle = throttle,
            parse = StopMonitoringParser::parse,
        )
    }
}

/** BART real-time departures (legacy API; no 511 quota). */
class BartRepository(
    private val http: HttpFetcher,
    private val cache: BodyCache,
    private val clock: Clock,
    private val apiKey: suspend () -> String,
    private val baseUrl: String = "https://api.bart.gov/api/",
    /** Remembers each destination's usual line colour, for trains BART reports as WHITE. */
    private val colours: BartColourStore? = null,
) {
    suspend fun peek(station: String): Fetched<BartEtd>? =
        peekCache(cache, "bart:etd:$station", BartEtdParser::parse)?.let { paint(station, it, record = false) }

    suspend fun departures(station: String): Fetched<BartEtd> {
        val key = apiKey().trim()
        val r = cachedFetch(
            cache = cache,
            cacheKey = "bart:etd:$station",
            clock = clock,
            http = http,
            request = { HttpRequest("${baseUrl}etd.aspx?cmd=etd&orig=${enc(station)}&key=${enc(key)}&json=y", source = "bart") },
            noKey = key.isEmpty(),
            throttle = null,
            parse = BartEtdParser::parse,
        )
        return paint(station, r, record = r.status == FetchStatus.FRESH)
    }

    /** Records fresh colours, then repaints WHITE trains from the history (or this response). */
    private suspend fun paint(station: String, r: Fetched<BartEtd>, record: Boolean): Fetched<BartEtd> {
        val etd = r.data ?: return r
        var history = colours?.load() ?: BartColourHistory()
        if (record && colours != null && r.fetchedAt != null) {
            history = history.observe(station, etd, r.fetchedAt)
            colours.save(history)
        }
        val painted = BartColours.resolve(etd.estimates) { dir, dest -> history.usualColour(station, dir, dest) }
        return r.copy(data = etd.copy(estimates = painted))
    }
}
