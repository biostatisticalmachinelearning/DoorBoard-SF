package doorboard.core.weather

import doorboard.core.model.WeatherIcon

/** WMO weather interpretation codes, as returned by Open-Meteo's `weather_code`. */
object WeatherCodes {
    fun icon(code: Int): WeatherIcon = when (code) {
        0 -> WeatherIcon.CLEAR
        1 -> WeatherIcon.MOSTLY_CLEAR
        2 -> WeatherIcon.PARTLY_CLOUDY
        3 -> WeatherIcon.CLOUDY
        45, 48 -> WeatherIcon.FOG
        51, 53, 55, 56, 57 -> WeatherIcon.DRIZZLE
        61, 63, 66 -> WeatherIcon.RAIN
        65, 67, 82 -> WeatherIcon.HEAVY_RAIN
        80, 81 -> WeatherIcon.SHOWERS
        71, 73, 75, 77, 85, 86 -> WeatherIcon.SNOW
        95, 96, 99 -> WeatherIcon.THUNDERSTORM
        else -> WeatherIcon.CLOUDY
    }

    fun description(code: Int, isDay: Boolean): String = when (icon(code)) {
        WeatherIcon.CLEAR -> if (isDay) "Sunny" else "Clear"
        WeatherIcon.MOSTLY_CLEAR -> if (isDay) "Mostly sunny" else "Mostly clear"
        WeatherIcon.PARTLY_CLOUDY -> "Partly cloudy"
        WeatherIcon.CLOUDY -> "Cloudy"
        WeatherIcon.FOG -> "Fog"
        WeatherIcon.DRIZZLE -> "Drizzle"
        WeatherIcon.RAIN -> "Rain"
        WeatherIcon.HEAVY_RAIN -> "Heavy rain"
        WeatherIcon.SHOWERS -> "Showers"
        WeatherIcon.THUNDERSTORM -> "Thunderstorm"
        WeatherIcon.SNOW -> "Snow"
    }
}
