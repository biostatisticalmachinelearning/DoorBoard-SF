package doorboard.core.repo

import doorboard.core.bart.BartEtd
import doorboard.core.bart.BartEtdParser
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.Priority
import doorboard.core.ratelimit.RateLimiter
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

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

/**
 * Shared fetch-with-cache flow. When [limiter] is set, each request needs a permit at
 * [priority]; [parse] may throw [ParseException].
 */
private suspend fun <T> cachedFetch(
    cache: BodyCache,
    cacheKey: String,
    clock: Clock,
    http: HttpFetcher,
    request: () -> HttpRequest?,
    noKey: Boolean,
    limiter: RateLimiter?,
    priority: Priority,
    parse: (String) -> T,
): Fetched<T> {
    val now = clock.instant()
    val cached = cache.get(cacheKey)
    val cachedData = cached?.let { runCatching { parse(it.body) }.getOrNull() }
    fun fromCache(status: FetchStatus, retryIn: Duration? = null, code: Int? = null) =
        Fetched(cachedData, cached?.fetchedAt, status, retryIn, code)

    if (cached != null && cachedData != null && Duration.between(cached.fetchedAt, now) < MIN_REFETCH) {
        return fromCache(FetchStatus.CACHED_RECENT)
    }
    if (noKey) return fromCache(FetchStatus.NO_KEY)
    val permit = limiter?.let { it.tryAcquire(priority) ?: return fromCache(FetchStatus.QUOTA_LIMITED, retryIn = it.waitFor(priority)) }
    val req = request() ?: return fromCache(FetchStatus.NO_KEY)

    return when (val r = http.get(req)) {
        is HttpResult.Ok -> try {
            val data = parse(r.body)
            cache.put(cacheKey, CachedBody(r.body, now.toEpochMilli()))
            Fetched(data, now, FetchStatus.FRESH)
        } catch (e: ParseException) {
            fromCache(FetchStatus.FAILED, code = r.code)
        }
        is HttpResult.HttpError -> fromCache(FetchStatus.FAILED, code = r.code)
        is HttpResult.NetworkError -> {
            if (permit != null) limiter.refund(permit)
            fromCache(FetchStatus.FAILED)
        }
    }
}

/** 511 StopMonitoring for any agency, behind the cache, the 30 s rule and the rate limiter. */
class TransitRepository(
    private val http: HttpFetcher,
    private val limiter: RateLimiter,
    private val cache: BodyCache,
    private val clock: Clock,
    private val apiKey: suspend () -> String?,
    private val baseUrl: String = "https://api.511.org/transit/",
) {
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
            limiter = limiter,
            priority = Priority.ARRIVALS,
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
) {
    suspend fun departures(station: String): Fetched<BartEtd> {
        val key = apiKey().trim()
        return cachedFetch(
            cache = cache,
            cacheKey = "bart:etd:$station",
            clock = clock,
            http = http,
            request = { HttpRequest("${baseUrl}etd.aspx?cmd=etd&orig=${enc(station)}&key=${enc(key)}&json=y", source = "bart") },
            noKey = key.isEmpty(),
            limiter = null,
            priority = Priority.BACKGROUND,
            parse = BartEtdParser::parse,
        )
    }
}
