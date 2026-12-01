package doorboard.core.weather

import doorboard.core.model.WeatherIcon
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherCodesTest {
    @Test fun `maps every WMO group`() {
        val expected = mapOf(
            0 to WeatherIcon.CLEAR,
            1 to WeatherIcon.MOSTLY_CLEAR,
            2 to WeatherIcon.PARTLY_CLOUDY,
            3 to WeatherIcon.CLOUDY,
            45 to WeatherIcon.FOG, 48 to WeatherIcon.FOG,
            51 to WeatherIcon.DRIZZLE, 53 to WeatherIcon.DRIZZLE, 55 to WeatherIcon.DRIZZLE,
            56 to WeatherIcon.DRIZZLE, 57 to WeatherIcon.DRIZZLE,
            61 to WeatherIcon.RAIN, 63 to WeatherIcon.RAIN, 66 to WeatherIcon.RAIN,
            65 to WeatherIcon.HEAVY_RAIN, 67 to WeatherIcon.HEAVY_RAIN,
            71 to WeatherIcon.SNOW, 73 to WeatherIcon.SNOW, 75 to WeatherIcon.SNOW, 77 to WeatherIcon.SNOW,
            80 to WeatherIcon.SHOWERS, 81 to WeatherIcon.SHOWERS, 82 to WeatherIcon.HEAVY_RAIN,
            85 to WeatherIcon.SNOW, 86 to WeatherIcon.SNOW,
            95 to WeatherIcon.THUNDERSTORM, 96 to WeatherIcon.THUNDERSTORM, 99 to WeatherIcon.THUNDERSTORM,
        )
        expected.forEach { (code, icon) -> assertEquals("code $code", icon, WeatherCodes.icon(code)) }
    }

    @Test fun `unknown codes fall back to cloudy`() {
        assertEquals(WeatherIcon.CLOUDY, WeatherCodes.icon(42))
        assertEquals(WeatherIcon.CLOUDY, WeatherCodes.icon(-1))
    }

    @Test fun `condition text`() {
        assertEquals("Clear", WeatherCodes.description(0, isDay = false))
        assertEquals("Sunny", WeatherCodes.description(0, isDay = true))
        assertEquals("Partly cloudy", WeatherCodes.description(2, isDay = true))
        assertEquals("Fog", WeatherCodes.description(45, isDay = true))
        assertEquals("Thunderstorm", WeatherCodes.description(95, isDay = true))
    }
}
