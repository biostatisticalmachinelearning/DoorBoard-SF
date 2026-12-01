package doorboard.core.repo

import doorboard.core.alerts.BartAdvisory
import doorboard.core.alerts.BartAdvisoryParser
import doorboard.core.alerts.TransitAlert
import doorboard.core.alerts.TransitAlertsParser
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.ratelimit.Sf511Throttle
import java.time.Clock
import java.time.Duration

/**
 * Service alerts: 511 per agency (paced by the 511 throttle) and BART advisories (no 511 quota). Both cached 15 minutes.
 */
class AlertsRepository(
    private val http: HttpFetcher,
    private val throttle: Sf511Throttle,
    private val cache: BodyCache,
    private val clock: Clock,
    private val sf511Key: suspend () -> String,
    private val bartKey: suspend () -> String,
) {
    suspend fun peekTransit(agency: String): Fetched<List<TransitAlert>>? = peekCache(cache, "511:alerts:$agency", TransitAlertsParser::parse)
    suspend fun peekBart(): Fetched<List<BartAdvisory>>? = peekCache(cache, "bart:bsa", BartAdvisoryParser::parse)

    suspend fun transitAlerts(agency: String): Fetched<List<TransitAlert>> {
        val key = sf511Key().trim()
        return cachedFetch(
            cache = cache,
            cacheKey = "511:alerts:$agency",
            clock = clock,
            http = http,
            request = { HttpRequest("https://api.511.org/transit/servicealerts?api_key=${enc(key)}&agency=${enc(agency)}&format=json", "511") },
            noKey = key.isEmpty(),
            throttle = throttle,
            parse = TransitAlertsParser::parse,
            freshFor = FRESH_FOR,
        )
    }

    suspend fun bartAdvisories(): Fetched<List<BartAdvisory>> {
        val key = bartKey().trim()
        return cachedFetch(
            cache = cache,
            cacheKey = "bart:bsa",
            clock = clock,
            http = http,
            request = { HttpRequest("https://api.bart.gov/api/bsa.aspx?cmd=bsa&key=${enc(key)}&json=y", "bart") },
            noKey = key.isEmpty(),
            throttle = null,
            parse = BartAdvisoryParser::parse,
            freshFor = FRESH_FOR,
        )
    }

    companion object {
        val FRESH_FOR: Duration = Duration.ofMinutes(15)
    }
}
