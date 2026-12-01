package doorboard.core.repo

import doorboard.core.alerts.AirQuality
import doorboard.core.alerts.AirQualityParser
import doorboard.core.alerts.NwsAlert
import doorboard.core.alerts.NwsAlertsParser
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.ratelimit.Priority
import doorboard.core.settings.WeatherLocation
import java.time.Clock
import java.time.Duration

/** NWS weather alerts (US only; no key) and Open-Meteo air quality (no key). No 511 quota. */
class EnvironmentRepository(private val http: HttpFetcher, private val cache: BodyCache, private val clock: Clock) {
    private fun nwsKey(l: WeatherLocation) = "nws:${l.latitude},${l.longitude}"
    private fun aqKey(l: WeatherLocation) = "aq:${l.latitude},${l.longitude}"

    suspend fun peekNws(location: WeatherLocation) = peekCache(cache, nwsKey(location), NwsAlertsParser::parse)
    suspend fun peekAirQuality(location: WeatherLocation) = peekCache(cache, aqKey(location), AirQualityParser::parse)

    suspend fun nwsAlerts(location: WeatherLocation): Fetched<List<NwsAlert>> = cachedFetch(
        cache = cache, cacheKey = nwsKey(location), clock = clock, http = http,
        // NWS asks clients to identify themselves; a generic app name, never an email address.
        request = { HttpRequest("https://api.weather.gov/alerts/active?point=${location.latitude},${location.longitude}", "nws", mapOf("User-Agent" to USER_AGENT, "Accept" to "application/geo+json")) },
        noKey = false, limiter = null, priority = Priority.BACKGROUND,
        parse = NwsAlertsParser::parse, freshFor = Duration.ofMinutes(15),
    )

    suspend fun airQuality(location: WeatherLocation): Fetched<AirQuality> = cachedFetch(
        cache = cache, cacheKey = aqKey(location), clock = clock, http = http,
        request = { HttpRequest("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${location.latitude}&longitude=${location.longitude}&current=us_aqi,uv_index&timezone=auto", "airquality") },
        noKey = false, limiter = null, priority = Priority.BACKGROUND,
        parse = AirQualityParser::parse, freshFor = Duration.ofMinutes(60),
    )

    companion object {
        const val USER_AGENT = "DoorBoard (+https://github.com/biostatisticalmachinelearning/doorboard)"
    }
}
