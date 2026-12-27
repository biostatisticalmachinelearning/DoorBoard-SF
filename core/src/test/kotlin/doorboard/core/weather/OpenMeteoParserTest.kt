package doorboard.core.weather

import doorboard.core.Fixtures
import doorboard.core.model.UnitSystem
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OpenMeteoParserTest {
    private val f = OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast.json"), UnitSystem.IMPERIAL)

    @Test fun `current conditions`() {
        assertEquals(56.7, f.current.temperature, 0.0)
        assertEquals(57.8, f.current.apparentTemperature, 0.0)
        assertEquals(63, f.current.weatherCode)
        assertEquals(1.4, f.current.windSpeed, 0.0)
        assertEquals(6.0, f.current.windGust, 0.0)
        assertFalse(f.current.isDay)
    }

    @Test fun `hourly arrays line up`() {
        assertEquals(48, f.hours.size)
        val h = f.hours.first()
        assertEquals(LocalDateTime.of(2026, 11, 30, 0, 0), h.time)
        assertEquals(57.2, h.temperature, 0.0)
        assertEquals(1, h.precipProbability)
        assertEquals(20.6, h.windGust, 0.0)
        assertEquals(0, h.weatherCode)
    }

    @Test fun `daily sun times and uv`() {
        assertEquals(2, f.days.size)
        val d = f.days.first()
        assertEquals(LocalDate.of(2026, 11, 30), d.date)
        assertEquals(LocalDateTime.of(2026, 11, 30, 7, 5), d.sunrise)
        assertEquals(LocalDateTime.of(2026, 11, 30, 16, 51), d.sunset)
        assertEquals(60.8, d.high, 0.0)
        assertEquals(2.0, d.uvIndexMax!!, 0.0)
    }

    @Test fun `fifteen minute precipitation and timezone`() {
        assertEquals(8, f.quarterHours.size)
        assertEquals(0.028, f.quarterHours.first().precipAmount, 0.0)
        assertEquals("America/Los_Angeles", f.timezone)
        assertEquals(UnitSystem.IMPERIAL, f.units)
    }

    @Test fun `missing optional blocks are tolerated`() {
        val minimal = """{"timezone":"UTC","current":{"time":"2026-12-01T10:00","temperature_2m":10,"apparent_temperature":9,"weather_code":3,"wind_speed_10m":5,"wind_gusts_10m":9,"is_day":1},
            "hourly":{"time":["2026-12-01T10:00"],"temperature_2m":[10],"precipitation_probability":[null],"precipitation":[0],"weather_code":[3],"wind_speed_10m":[5],"wind_gusts_10m":[9],"is_day":[1]}}"""
        val m = OpenMeteoParser.parse(minimal, UnitSystem.METRIC)
        assertEquals(1, m.hours.size)
        assertEquals(0, m.hours.single().precipProbability)
        assertEquals(0, m.days.size)
        assertEquals(0, m.quarterHours.size)
    }

    @Test fun `garbage throws`() {
        assertThrows(ParseException::class.java) { OpenMeteoParser.parse("""{"error":true,"reason":"bad"}""", UnitSystem.IMPERIAL) }
    }

    // A real combined response (models=ncep_nbm_conus,best_match) for central San Francisco: each value
    // comes once per model. NBM's is used where it has one; best match fills its gaps (e.g. UV).
    private val nbm = OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast_nbm.json"), UnitSystem.IMPERIAL)

    @Test fun `with two models, NBM's values are used where it has them`() {
        val fri = nbm.days.first { it.date == java.time.LocalDate.of(2026, 12, 11) }
        assertEquals(0.012, fri.precipSum!!, 1e-9) // best match said 0.0
        assertEquals(51, fri.weatherCode) // drizzle (best match: cloudy)
        assertEquals(13, fri.precipProbabilityMax)
        val noon = nbm.hours.first { it.time == java.time.LocalDateTime.of(2026, 12, 9, 12, 0) }
        assertEquals(57.1, noon.temperature, 1e-9) // best match said 56.1
    }

    @Test fun `with two models, best match fills what NBM lacks`() {
        assertEquals(3.05, nbm.days.first { it.date == java.time.LocalDate.of(2026, 12, 9) }.uvIndexMax!!, 1e-9) // NBM has no UV
        assertEquals(3.0, nbm.hours.first { it.time == java.time.LocalDateTime.of(2026, 12, 9, 12, 0) }.uvIndex!!, 1e-9)
        val late = nbm.hours.first { it.time == java.time.LocalDateTime.of(2026, 12, 13, 23, 0) }
        assertEquals(79199.48 * 0.3048, late.visibilityMeters!!, 0.01) // NBM's visibility ends; feet -> metres
        assertEquals(8, nbm.quarterHours.size)
        assertEquals(192, nbm.hours.size)
    }
}
