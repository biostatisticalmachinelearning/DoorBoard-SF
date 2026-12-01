package doorboard.core.weather

import doorboard.core.Fixtures
import doorboard.core.model.UnitSystem
import doorboard.core.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class WeatherPanelBuilderTest {
    private val forecast = OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast.json"), UnitSystem.IMPERIAL)
    private val now: Instant = LocalDateTime.of(2026, 11, 30, 19, 50).atZone(ZoneId.of("America/Los_Angeles")).toInstant()

    @Test fun `strip starts at the current hour at the forecast location`() {
        val p = WeatherPanelBuilder.build(forecast, Settings(hoursShown = 8), now)
        assertNotNull(p)
        assertEquals(8, p!!.hours.size)
        assertEquals(LocalDateTime.of(2026, 11, 30, 19, 0), p.hours.first().time)
        assertEquals(60.8, p.high, 0.0)
        assertEquals(54.6, p.low, 0.0)
        assertEquals("Rain", p.conditionText)
        assertEquals(LocalDateTime.of(2026, 11, 30, 16, 51), p.sunset)
    }

    @Test fun `thresholds come from settings`() {
        val p = WeatherPanelBuilder.build(forecast, Settings(windyGust = 30.0), now)!!
        assertEquals(30.0, p.windyGustThreshold, 0.0)
    }

    @Test fun `an old current reading is replaced by the forecast for this hour`() {
        // The fixture's current reading is from 19:45; wake the next morning at 08:10.
        val morning = LocalDateTime.of(2026, 12, 1, 8, 10).atZone(ZoneId.of("America/Los_Angeles")).toInstant()
        val p = WeatherPanelBuilder.build(forecast, Settings(), morning)!!
        val hour8 = forecast.hours.first { it.time == LocalDateTime.of(2026, 12, 1, 8, 0) }
        assertEquals(hour8.temperature, p.current.temperature, 0.0)
        assertEquals(hour8.weatherCode, p.current.weatherCode)
        assertEquals(LocalDateTime.of(2026, 12, 1, 8, 0), p.hours.first().time)
    }

    @Test fun `a recent current reading is kept`() {
        val p = WeatherPanelBuilder.build(forecast, Settings(), now)!!
        assertEquals(56.7, p.current.temperature, 0.0)
    }
}
