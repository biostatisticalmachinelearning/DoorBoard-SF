package doorboard.core.model

import java.time.LocalDate
import java.time.LocalDateTime

/** Icon groups the WMO weather codes collapse into. */
enum class WeatherIcon {
    CLEAR,
    MOSTLY_CLEAR,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    HEAVY_RAIN,
    SHOWERS,
    THUNDERSTORM,
    SNOW,
}

@kotlinx.serialization.Serializable
enum class UnitSystem(val temperature: String, val speed: String, val precipitation: String) {
    IMPERIAL("°F", "mph", "in"),
    METRIC("°C", "km/h", "mm"),
}

data class CurrentWeather(
    val temperature: Double,
    val apparentTemperature: Double,
    val weatherCode: Int,
    val windSpeed: Double,
    val windGust: Double,
    val isDay: Boolean,
    /** When this reading applies (local to the forecast location). */
    val time: LocalDateTime? = null,
    val humidity: Int? = null,
    val dewPoint: Double? = null,
    /** Where the wind comes from, degrees (0 = north). */
    val windDirection: Int? = null,
    /** 0–100. */
    val cloudCover: Int? = null,
    /** Always metres (the API reports feet for imperial requests). */
    val visibilityMeters: Double? = null,
    val pressure: Double? = null,
    val uvIndex: Double? = null,
)

data class HourForecast(
    /** Local wall-clock time at the forecast location. */
    val time: LocalDateTime,
    val temperature: Double,
    /** 0–100. */
    val precipProbability: Int,
    /** In the configured precipitation unit. */
    val precipAmount: Double,
    val weatherCode: Int,
    val windSpeed: Double,
    val windGust: Double,
    val isDay: Boolean,
    val apparentTemperature: Double? = null,
    val windDirection: Int? = null,
    val uvIndex: Double? = null,
    val visibilityMeters: Double? = null,
)

data class DayForecast(
    val date: LocalDate,
    val high: Double,
    val low: Double,
    val sunrise: LocalDateTime,
    val sunset: LocalDateTime,
    val uvIndexMax: Double?,
    val weatherCode: Int? = null,
    val precipSum: Double? = null,
    val precipProbabilityMax: Int? = null,
    val gustMax: Double? = null,
    val windDirectionDominant: Int? = null,
    val daylightSeconds: Double? = null,
)

/** Precipitation in one 15-minute slot, for the "rain starting soon" nowcast. */
data class QuarterHour(
    val time: LocalDateTime,
    val precipAmount: Double,
)

data class Forecast(
    val current: CurrentWeather,
    val hours: List<HourForecast>,
    val days: List<DayForecast>,
    val quarterHours: List<QuarterHour> = emptyList(),
    val units: UnitSystem = UnitSystem.IMPERIAL,
    /** IANA zone of the forecast location; all LocalDateTimes above are in it. */
    val timezone: String = "UTC",
)
