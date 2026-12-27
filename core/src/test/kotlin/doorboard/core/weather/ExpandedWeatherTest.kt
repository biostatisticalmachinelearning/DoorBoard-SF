package doorboard.core.weather

import doorboard.core.Fixtures
import doorboard.core.alerts.AirQuality
import doorboard.core.model.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A real Open-Meteo forecast for central San Francisco (public coordinates), fetched 5 Dec 2026 00:45. */
class ExpandedWeatherTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val forecast = OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast_full.json"), UnitSystem.IMPERIAL)
    private val now = LocalDateTime.of(2026, 12, 5, 0, 50).atZone(zone).toInstant()
    private val x = ExpandedWeatherBuilder.build(forecast, now, windyGust = 25.0, airQuality = AirQuality(usAqi = 42, uvIndex = 0.0))!!

    @Test fun `parses the extra fields and stores visibility in metres whatever the units`() {
        val c = forecast.current
        assertEquals(68, c.humidity)
        assertEquals(321, c.windDirection)
        assertEquals(70209.976 * 0.3048, c.visibilityMeters!!, 0.01) // the imperial response is in feet
        val h = forecast.hours.first { it.time == LocalDateTime.of(2026, 12, 5, 0, 0) }
        assertEquals(43.3, h.apparentTemperature!!, 0.001)
        assertEquals(321, h.windDirection)
        val d = forecast.days.first { it.date == LocalDate.of(2026, 12, 6) }
        assertEquals(10, d.precipProbabilityMax)
        assertEquals(10, d.windDirectionDominant)
    }

    @Test fun `now in detail, with the wind in words`() {
        assertEquals(68, x.now.humidity)
        assertEquals("NW", x.now.wind.compass) // 321°
        assertEquals("ocean air", x.now.wind.note)
        assertFalse(x.now.fog)
        assertEquals(42, x.now.aqi)
    }

    @Test fun `24 hours from this hour and 7 days from today`() {
        assertEquals(24, x.hours.size)
        assertEquals(LocalDateTime.of(2026, 12, 5, 0, 0), x.hours.first().time)
        assertEquals(43.3, x.hours.first().feelsLike, 0.001)
        assertEquals(7, x.days.size)
        assertEquals(LocalDate.of(2026, 12, 5), x.days.first().date)
        assertEquals(58.0, x.days.first().high, 0.001)
        assertEquals("N", x.days[1].windFrom) // 10°
        assertEquals(listOf(false, false, false, false, false, false, false), x.days.map { it.windy }) // gusts all under 25
    }

    @Test fun `sun times and how much daylight changed since yesterday`() {
        val sun = x.sun!!
        assertEquals(LocalDateTime.of(2026, 12, 5, 7, 10), sun.sunrise)
        assertEquals(LocalDateTime.of(2026, 12, 5, 16, 50), sun.sunset)
        assertEquals(Duration.ofSeconds(34816), sun.daylight)
        assertEquals(-57, sun.changeFromYesterday!!.seconds) // about a minute shorter
    }

    @Test fun `rain over the next 12 hours, with the compact card sentence, hourly chances and the total`() {
        assertEquals(12, x.rainHours.size)
        assertEquals(LocalDateTime.of(2026, 12, 5, 0, 0), x.rainHours.first().time)
        assertEquals(WeatherSummary.precip(forecast.hours, LocalDateTime.of(2026, 12, 5, 0, 50)), x.rainSummary)
        assertEquals(x.rainHours.sumOf { it.precipAmount }, x.rainTotal, 1e-9)
        assertNull(x.nowcast) // no rain starting or stopping in the next two hours
    }

    @Test fun `fog when visibility drops under a mile, and offshore wind is named`() {
        val foggy = forecast.copy(current = forecast.current.copy(visibilityMeters = 600.0, windDirection = 60))
        val f = ExpandedWeatherBuilder.build(foggy, now, windyGust = 25.0, airQuality = null)!!
        assertTrue(f.now.fog)
        assertEquals("ENE", f.now.wind.compass)
        assertEquals("offshore: dry", f.now.wind.note)
        assertNull(f.now.aqi)
    }

    @Test fun `compass points`() {
        assertEquals(listOf("N", "NNE", "E", "S", "W", "NW", "N"), listOf(0, 22, 90, 180, 270, 315, 355).map(ExpandedWeatherBuilder::compass))
    }
}
