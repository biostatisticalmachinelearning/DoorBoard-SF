package doorboard.core.weather

import doorboard.core.alerts.AirQuality
import doorboard.core.model.Forecast
import doorboard.core.model.UnitSystem
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class WindInfo(
    val speed: Double,
    val gust: Double,
    /** Where it comes from, degrees. */
    val fromDegrees: Int?,
    /** "NW" etc. */
    val compass: String?,
    /** "ocean air" (west: cool, foggy) or "offshore: dry" (north/east), from the Bay Area's geography. */
    val note: String?,
)

data class NowDetails(
    val feelsLike: Double,
    val humidity: Int?,
    val dewPoint: Double?,
    val wind: WindInfo,
    val cloudCover: Int?,
    val visibilityMeters: Double?,
    /** Visibility under a mile. */
    val fog: Boolean,
    val uvIndex: Double?,
    val aqi: Int?,
)

data class HourDetail(
    val time: LocalDateTime,
    val weatherCode: Int,
    val isDay: Boolean,
    val temperature: Double,
    val feelsLike: Double,
    val precipProbability: Int,
    val precipAmount: Double,
    val wind: WindInfo,
    val uvIndex: Double?,
)

data class DayDetail(
    val date: LocalDate,
    val weatherCode: Int,
    val high: Double,
    val low: Double,
    val precipProbability: Int?,
    val precipSum: Double?,
    val gustMax: Double?,
    val windFrom: String?,
    val windy: Boolean,
)

data class SunInfo(val sunrise: LocalDateTime, val sunset: LocalDateTime, val daylight: Duration?, val changeFromYesterday: Duration?)

/** Everything the expanded weather card shows. */
data class ExpandedWeather(
    val units: UnitSystem,
    val now: NowDetails,
    /** The next 12 hours, for the rain chart. */
    val rainHours: List<HourDetail>,
    /** e.g. "Chance of rain 6–9p" or "No rain expected" (the compact card's sentence). */
    val rainSummary: String,
    /** Expected rain over those 12 hours, in the forecast's unit. */
    val rainTotal: Double,
    /** "Rain starting in ~20 min" from 15-minute data, when rain starts or stops within two hours. */
    val nowcast: String?,
    val hours: List<HourDetail>,
    val days: List<DayDetail>,
    val sun: SunInfo?,
)

object ExpandedWeatherBuilder {
    private const val FOG_METERS = 1609.0 // a mile
    private val POINTS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    fun compass(degrees: Int): String = POINTS[((degrees % 360 + 360) % 360 / 22.5).roundToInt() % 16]

    /** In the Bay Area, westerly wind is cool, often foggy ocean air; north to east wind is dry offshore air. */
    fun note(degrees: Int): String? {
        val d = (degrees % 360 + 360) % 360
        return when {
            d in 200..330 -> "ocean air"
            d <= 110 || d >= 345 -> "offshore: dry"
            else -> null
        }
    }

    private fun wind(speed: Double, gust: Double, dir: Int?) = WindInfo(speed, gust, dir, dir?.let(::compass), dir?.let(::note))

    fun build(forecast: Forecast, now: Instant, windyGust: Double, airQuality: AirQuality?): ExpandedWeather? {
        val zone = runCatching { ZoneId.of(forecast.timezone) }.getOrDefault(ZoneId.systemDefault())
        val local = now.atZone(zone).toLocalDateTime()
        val thisHour = local.truncatedTo(ChronoUnit.HOURS)
        val upcoming = forecast.hours.filter { !it.time.isBefore(thisHour) }
        val h0 = upcoming.firstOrNull() ?: return null
        // Same rule as the compact card: a current reading over 90 minutes old gives way to this hour's forecast.
        val c = forecast.current.takeIf { r -> r.time != null && Duration.between(r.time, local).toMinutes() in -60..90 }
        val vis = c?.visibilityMeters ?: h0.visibilityMeters
        val now0 = NowDetails(
            feelsLike = c?.apparentTemperature ?: h0.apparentTemperature ?: h0.temperature,
            humidity = c?.humidity,
            dewPoint = c?.dewPoint,
            wind = if (c != null) wind(c.windSpeed, c.windGust, c.windDirection) else wind(h0.windSpeed, h0.windGust, h0.windDirection),
            cloudCover = c?.cloudCover,
            visibilityMeters = vis,
            fog = vis != null && vis < FOG_METERS,
            uvIndex = c?.uvIndex ?: h0.uvIndex,
            aqi = airQuality?.usAqi,
        )
        val today = local.toLocalDate()
        val days = forecast.days.filter { !it.date.isBefore(today) }.take(7).map { d ->
            DayDetail(d.date, d.weatherCode ?: 3, d.high, d.low, d.precipProbabilityMax, d.precipSum, d.gustMax, d.windDirectionDominant?.let(::compass), windy = (d.gustMax ?: 0.0) >= windyGust)
        }
        val todayD = forecast.days.firstOrNull { it.date == today }
        val yesterday = forecast.days.firstOrNull { it.date == today.minusDays(1) }
        val sun = todayD?.let { d ->
            val light = d.daylightSeconds?.let { Duration.ofSeconds(it.toLong()) }
            val change = if (d.daylightSeconds != null && yesterday?.daylightSeconds != null) Duration.ofSeconds((d.daylightSeconds - yesterday.daylightSeconds).roundToInt().toLong()) else null
            SunInfo(d.sunrise, d.sunset, light, change)
        }
        val hourDetails = upcoming.take(24).map { h ->
            HourDetail(h.time, h.weatherCode, h.isDay, h.temperature, h.apparentTemperature ?: h.temperature, h.precipProbability, h.precipAmount, wind(h.windSpeed, h.windGust, h.windDirection), h.uvIndex)
        }
        val rainHours = hourDetails.take(12)
        return ExpandedWeather(
            units = forecast.units,
            now = now0,
            rainHours = rainHours,
            rainSummary = WeatherSummary.precip(forecast.hours, local),
            rainTotal = rainHours.sumOf { it.precipAmount },
            nowcast = WeatherSummary.nowcast(forecast.quarterHours, local, forecast.units),
            hours = hourDetails,
            days = days,
            sun = sun,
        )
    }
}
