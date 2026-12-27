package doorboard.core.repo

import doorboard.core.model.Forecast
import doorboard.core.model.UnitSystem
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.settings.WeatherLocation
import doorboard.core.weather.OpenMeteoParser
import java.time.Clock
import java.time.Duration

/** Open-Meteo forecast (no key, free for non-commercial use). Cached 30 minutes. */
class WeatherRepository(
    private val http: HttpFetcher,
    private val cache: BodyCache,
    private val clock: Clock,
    private val baseUrl: String = "https://api.open-meteo.com/v1/forecast",
) {
    private fun key(l: WeatherLocation, u: UnitSystem) = "weather:${l.latitude},${l.longitude}:$u"

    suspend fun peek(location: WeatherLocation, units: UnitSystem): Fetched<Forecast>? =
        peekCache(cache, key(location, units)) { OpenMeteoParser.parse(it, units) }

    suspend fun forecast(location: WeatherLocation, units: UnitSystem): Fetched<Forecast> = cachedFetch(
        cache = cache,
        cacheKey = key(location, units),
        clock = clock,
        http = http,
        request = { HttpRequest(url(location, units), "weather") },
        noKey = false,
        throttle = null,
        parse = { OpenMeteoParser.parse(it, units) },
        freshFor = FRESH_FOR,
    )

    private fun url(l: WeatherLocation, u: UnitSystem): String {
        val imperial = u == UnitSystem.IMPERIAL
        return baseUrl +
            "?latitude=${l.latitude}&longitude=${l.longitude}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_gusts_10m,is_day," +
            "relative_humidity_2m,dew_point_2m,wind_direction_10m,cloud_cover,visibility,pressure_msl,uv_index" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,wind_gusts_10m,is_day," +
            "apparent_temperature,wind_direction_10m,uv_index,visibility" +
            "&minutely_15=precipitation&forecast_minutely_15=8" +
            "&daily=sunrise,sunset,temperature_2m_max,temperature_2m_min,uv_index_max," +
            "weather_code,precipitation_sum,precipitation_probability_max,wind_gusts_10m_max,wind_direction_10m_dominant,daylight_duration" +
            "&temperature_unit=${if (imperial) "fahrenheit" else "celsius"}" +
            "&wind_speed_unit=${if (imperial) "mph" else "kmh"}" +
            "&precipitation_unit=${if (imperial) "inch" else "mm"}" +
            // 7 days for the expanded card, and yesterday for the change in daylight.
            "&timezone=auto&forecast_days=7&past_days=1" +
            // NOAA's National Blend of Models first (US), best match to fill its gaps and everywhere else.
            "&models=ncep_nbm_conus,best_match"
    }

    companion object {
        val FRESH_FOR: Duration = Duration.ofMinutes(30)
    }
}
