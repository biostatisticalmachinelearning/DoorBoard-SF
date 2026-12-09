package doorboard.core.weather

import doorboard.core.format.TimeFormat
import doorboard.core.model.CurrentWeather
import doorboard.core.model.DayForecast
import doorboard.core.model.Forecast
import doorboard.core.model.HourForecast
import doorboard.core.model.QuarterHour
import doorboard.core.model.UnitSystem
import doorboard.core.model.WeatherIcon
import doorboard.core.model.WeatherPanel
import doorboard.core.net.ParseException
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import doorboard.core.settings.Settings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Parses an Open-Meteo `/v1/forecast` response. Each hourly variable is an array aligned with `time`. */
object OpenMeteoParser {
    fun parse(body: String, units: UnitSystem): Forecast {
        val root = parseTree(body) as? JsonObject ?: throw ParseException("not an object")
        val cur = root.obj("current") ?: throw ParseException("no current block")
        val hourly = root.obj("hourly") ?: throw ParseException("no hourly block")

        // Visibility comes in feet for imperial requests; keep metres.
        val visScale = { block: String -> if (root.obj(block)?.str("visibility") == "ft") 0.3048 else 1.0 }
        val curVis = visScale("current_units")
        val hourVis = visScale("hourly_units")
        val current = CurrentWeather(
            temperature = cur.num("temperature_2m") ?: throw ParseException("no current temperature"),
            apparentTemperature = cur.num("apparent_temperature") ?: cur.num("temperature_2m")!!,
            weatherCode = cur.num("weather_code")?.toInt() ?: 3,
            windSpeed = cur.num("wind_speed_10m") ?: 0.0,
            windGust = cur.num("wind_gusts_10m") ?: 0.0,
            isDay = (cur.num("is_day") ?: 1.0) >= 1.0,
            time = cur.str("time")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            humidity = cur.num("relative_humidity_2m")?.roundToInt(),
            dewPoint = cur.num("dew_point_2m"),
            windDirection = cur.num("wind_direction_10m")?.roundToInt(),
            cloudCover = cur.num("cloud_cover")?.roundToInt(),
            visibilityMeters = cur.num("visibility")?.let { it * curVis },
            pressure = cur.num("pressure_msl"),
            uvIndex = cur.num("uv_index"),
        )

        val times = hourly.strings("time")
        val temp = hourly.numbers("temperature_2m")
        val prob = hourly.numbers("precipitation_probability")
        val amount = hourly.numbers("precipitation")
        val code = hourly.numbers("weather_code")
        val wind = hourly.numbers("wind_speed_10m")
        val gust = hourly.numbers("wind_gusts_10m")
        val day = hourly.numbers("is_day")
        val feels = hourly.numbers("apparent_temperature")
        val dir = hourly.numbers("wind_direction_10m")
        val uv = hourly.numbers("uv_index")
        val vis = hourly.numbers("visibility")
        val hours = times.mapIndexedNotNull { i, t ->
            val time = t?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapIndexedNotNull null
            HourForecast(
                time = time,
                temperature = temp.getOrNull(i) ?: return@mapIndexedNotNull null,
                precipProbability = prob.getOrNull(i)?.roundToInt() ?: 0,
                precipAmount = amount.getOrNull(i) ?: 0.0,
                weatherCode = code.getOrNull(i)?.toInt() ?: 3,
                windSpeed = wind.getOrNull(i) ?: 0.0,
                windGust = gust.getOrNull(i) ?: 0.0,
                isDay = (day.getOrNull(i) ?: 1.0) >= 1.0,
                apparentTemperature = feels.getOrNull(i),
                windDirection = dir.getOrNull(i)?.roundToInt(),
                uvIndex = uv.getOrNull(i),
                visibilityMeters = vis.getOrNull(i)?.let { it * hourVis },
            )
        }

        val daily = root.obj("daily")
        val days = daily?.strings("time")?.mapIndexedNotNull { i, d ->
            val date = d?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapIndexedNotNull null
            DayForecast(
                date = date,
                high = daily.numbers("temperature_2m_max").getOrNull(i) ?: return@mapIndexedNotNull null,
                low = daily.numbers("temperature_2m_min").getOrNull(i) ?: return@mapIndexedNotNull null,
                sunrise = daily.strings("sunrise").getOrNull(i)?.let(LocalDateTime::parse) ?: date.atTime(7, 0),
                sunset = daily.strings("sunset").getOrNull(i)?.let(LocalDateTime::parse) ?: date.atTime(17, 0),
                uvIndexMax = daily.numbers("uv_index_max").getOrNull(i),
                weatherCode = daily.numbers("weather_code").getOrNull(i)?.toInt(),
                precipSum = daily.numbers("precipitation_sum").getOrNull(i),
                precipProbabilityMax = daily.numbers("precipitation_probability_max").getOrNull(i)?.roundToInt(),
                gustMax = daily.numbers("wind_gusts_10m_max").getOrNull(i),
                windDirectionDominant = daily.numbers("wind_direction_10m_dominant").getOrNull(i)?.roundToInt(),
                daylightSeconds = daily.numbers("daylight_duration").getOrNull(i),
            )
        }.orEmpty()

        val minutely = root.obj("minutely_15")
        val quarters = minutely?.strings("time")?.mapIndexedNotNull { i, t ->
            val time = t?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapIndexedNotNull null
            QuarterHour(time, minutely.numbers("precipitation").getOrNull(i) ?: 0.0)
        }.orEmpty()

        return Forecast(current, hours, days, quarters, units, root.str("timezone") ?: "UTC")
    }

    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
    private fun JsonObject.numbers(key: String): List<Double?> = array(key).map { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.doubleOrNull }
    private fun JsonObject.strings(key: String): List<String?> = array(key).map { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }
}

/** Turns forecast numbers into the short sentences and chips on the board. */
object WeatherSummary {
    private const val LIKELY = 50
    private const val CHANCE = 20
    private const val WINDOW_HOURS = 12L

    private fun window(hours: List<HourForecast>, now: LocalDateTime): List<HourForecast> {
        val first = now.truncatedTo(ChronoUnit.HOURS)
        return hours.filter { !it.time.isBefore(first) }.take(WINDOW_HOURS.toInt())
    }

    /** "Rain likely 3–6p", "Chance of rain 1–3p", "Rain likely until 11a", "No rain expected". */
    fun precip(hours: List<HourForecast>, now: LocalDateTime, use24h: Boolean = false): String {
        val w = window(hours, now)
        val (threshold, prefix) = if (w.any { it.precipProbability >= LIKELY }) LIKELY to "likely" else CHANCE to "chance"
        val blocks = blocks(w) { it.precipProbability >= threshold }
        if (blocks.isEmpty()) return "No rain expected"

        val wet = blocks.flatten()
        val word = if (wet.count { WeatherCodes.icon(it.weatherCode) == WeatherIcon.SNOW } * 2 > wet.size) "snow" else "rain"
        val currentHour = now.truncatedTo(ChronoUnit.HOURS)
        val ranges = blocks.take(2).map { b ->
            val end = b.last().time.plusHours(1).toLocalTime()
            if (b.first().time == currentHour) "until ${TimeFormat.hour(end, use24h)}"
            else TimeFormat.hourRange(b.first().time.toLocalTime(), end, use24h)
        }
        val when_ = ranges.joinToString(" and ") + if (blocks.size > 2) " and later" else ""
        val head = if (prefix == "likely") "${word.replaceFirstChar { it.uppercase() }} likely" else "Chance of $word"
        val thunder = if (w.any { WeatherCodes.icon(it.weatherCode) == WeatherIcon.THUNDERSTORM }) ", thunder possible" else ""
        return "$head $when_$thunder"
    }

    private fun blocks(hours: List<HourForecast>, wet: (HourForecast) -> Boolean): List<List<HourForecast>> {
        val result = mutableListOf<MutableList<HourForecast>>()
        var previous: HourForecast? = null
        for (h in hours) {
            if (wet(h)) {
                if (previous != null && wet(previous) && result.isNotEmpty()) result.last() += h else result += mutableListOf(h)
            }
            previous = h
        }
        return result
    }

    /** "Wind 6–22 mph, gusts to 34 around 3p" (gusts only when over the windy threshold). */
    fun wind(hours: List<HourForecast>, units: UnitSystem, gustThreshold: Double, use24h: Boolean = false): String {
        val w = hours.take(WINDOW_HOURS.toInt())
        if (w.isEmpty()) return ""
        val lo = w.minOf { it.windSpeed }.roundToInt()
        val hi = w.maxOf { it.windSpeed }.roundToInt()
        if (hi < 3) return "Calm"
        val range = if (lo == hi) "$hi" else "$lo–$hi"
        val peak = w.maxBy { it.windGust }
        val gusts = if (peak.windGust >= gustThreshold) ", gusts to ${peak.windGust.roundToInt()} around ${TimeFormat.hour(peak.time.toLocalTime(), use24h)}" else ""
        return "Wind $range ${units.speed}$gusts"
    }

    /** "Bring a rain jacket" when any hour in the next 12 reaches the threshold or has measurable rain. */
    fun rainJacket(hours: List<HourForecast>, thresholdPercent: Int, units: UnitSystem): Boolean {
        val measurable = if (units == UnitSystem.IMPERIAL) 0.01 else 0.25
        return hours.take(WINDOW_HOURS.toInt()).any { it.precipProbability >= thresholdPercent || it.precipAmount >= measurable }
    }

    /** "Rain starting in ~20 min" / "Rain stopping in ~25 min" from 15-minute data, within two hours. */
    fun nowcast(quarters: List<QuarterHour>, now: LocalDateTime, units: UnitSystem): String? {
        val wetAt = if (units == UnitSystem.IMPERIAL) 0.005 else 0.1
        val slotStart = now.truncatedTo(ChronoUnit.HOURS).plusMinutes((now.minute / 15) * 15L)
        val upcoming = quarters.filter { !it.time.isBefore(slotStart) && it.time.isBefore(slotStart.plusHours(2)) }.sortedBy { it.time }
        val current = upcoming.firstOrNull() ?: return null
        val rainingNow = current.precipAmount >= wetAt
        val change = upcoming.drop(1).firstOrNull { (it.precipAmount >= wetAt) != rainingNow } ?: return null
        val minutes = Duration.between(now, change.time).toMinutes()
        return if (rainingNow) {
            "Rain stopping in ~${roundTo5(minutes)} min"
        } else {
            if (minutes <= 5) "Rain starting any minute" else "Rain starting in ~${roundTo5(minutes)} min"
        }
    }

    private fun roundTo5(minutes: Long): Long = ((minutes + 2) / 5 * 5).coerceAtLeast(5)

    /** Today's max UV when at or over [threshold] and the sun is up. */
    fun uv(day: DayForecast?, threshold: Int, now: LocalDateTime): Int? {
        val max = day?.uvIndexMax ?: return null
        if (now.isBefore(day.sunrise) || !now.isBefore(day.sunset)) return null
        return max.roundToInt().takeIf { it >= threshold }
    }
}

object WeatherPanelBuilder {
    /** A "current" reading older than this (e.g. a cached forecast from last night) isn't shown as now. */
    private const val STALE_CURRENT_MINUTES = 90L

    /** The forecast's current reading if recent, else the forecast for this hour. */
    private fun currentFor(forecast: Forecast, thisHour: HourForecast, local: LocalDateTime): CurrentWeather {
        val readAt = forecast.current.time
        val recent = readAt != null && Duration.between(readAt, local).toMinutes() in -60..STALE_CURRENT_MINUTES
        if (recent) return forecast.current
        return CurrentWeather(
            temperature = thisHour.temperature,
            apparentTemperature = thisHour.temperature,
            weatherCode = thisHour.weatherCode,
            windSpeed = thisHour.windSpeed,
            windGust = thisHour.windGust,
            isDay = thisHour.isDay,
            time = thisHour.time,
        )
    }

    /** Builds the weather section for [now], using the forecast location's own time zone. */
    fun build(forecast: Forecast, settings: Settings, now: Instant): WeatherPanel? {
        val zone = runCatching { ZoneId.of(forecast.timezone) }.getOrDefault(ZoneId.systemDefault())
        val local = now.atZone(zone).toLocalDateTime()
        val first = local.truncatedTo(ChronoUnit.HOURS)
        val hours = forecast.hours.filter { !it.time.isBefore(first) }
        if (hours.isEmpty()) return null
        val today = forecast.days.firstOrNull { it.date == local.toLocalDate() }
        val window = hours.take(12)
        val current = currentFor(forecast, hours.first(), local)
        return WeatherPanel(
            units = forecast.units,
            current = current,
            conditionText = WeatherCodes.description(current.weatherCode, current.isDay),
            high = today?.high ?: window.maxOf { it.temperature },
            low = today?.low ?: window.minOf { it.temperature },
            precipSummary = WeatherSummary.precip(forecast.hours, local),
            windSummary = WeatherSummary.wind(window, forecast.units, settings.windyGust),
            showRainJacket = WeatherSummary.rainJacket(window, settings.rainJacketPercent, forecast.units),
            uvAlert = WeatherSummary.uv(today, settings.uvThreshold, local),
            hours = hours.take(settings.hoursShown),
            sunrise = today?.sunrise,
            sunset = today?.sunset,
            windyGustThreshold = settings.windyGust,
        )
    }
}
