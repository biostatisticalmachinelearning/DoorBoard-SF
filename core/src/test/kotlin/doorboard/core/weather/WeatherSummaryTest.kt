package doorboard.core.weather

import doorboard.core.model.DayForecast
import doorboard.core.model.HourForecast
import doorboard.core.model.QuarterHour
import doorboard.core.model.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WeatherSummaryTest {
    private val start = LocalDateTime.of(2026, 12, 1, 9, 0)

    /** Twelve hours from 9a with the given rain chances (and optional codes/wind). */
    private fun hours(rain: List<Int>, codes: List<Int> = List(rain.size) { 3 }, wind: List<Int> = List(rain.size) { 8 }, gust: List<Int> = List(rain.size) { 12 }) =
        rain.indices.map { i ->
            HourForecast(start.plusHours(i.toLong()), 55.0, rain[i], if (rain[i] >= 50) 0.03 else 0.0, codes[i], wind[i].toDouble(), gust[i].toDouble(), true)
        }

    private val dry = List(12) { 5 }

    @Test fun `no rain`() = assertEquals("No rain expected", WeatherSummary.precip(hours(dry), start))

    @Test fun `one block of likely rain, end is exclusive`() {
        val r = dry.toMutableList().apply { this[6] = 60; this[7] = 70; this[8] = 55 } // 3p, 4p, 5p
        assertEquals("Rain likely 3–6p", WeatherSummary.precip(hours(r), start))
    }

    @Test fun `two separate blocks`() {
        val r = dry.toMutableList().apply { this[1] = 60; this[2] = 60; this[8] = 80 } // 10–11a, 5p
        assertEquals("Rain likely 10a–12p and 5–6p", WeatherSummary.precip(hours(r), start))
    }

    @Test fun `rain starting in the current hour`() {
        val r = dry.toMutableList().apply { this[0] = 80; this[1] = 70 }
        assertEquals("Rain likely until 11a", WeatherSummary.precip(hours(r), start))
    }

    @Test fun `only a chance of rain`() {
        val r = dry.toMutableList().apply { this[4] = 25; this[5] = 40 }
        assertEquals("Chance of rain 1–3p", WeatherSummary.precip(hours(r), start))
    }

    @Test fun `thunder is mentioned`() {
        val r = dry.toMutableList().apply { this[3] = 60 }
        val c = List(12) { 3 }.toMutableList().apply { this[3] = 95 }
        assertEquals("Rain likely 12–1p, thunder possible", WeatherSummary.precip(hours(r, c), start))
    }

    @Test fun `snow says snow`() {
        val r = dry.toMutableList().apply { this[2] = 70 }
        val c = List(12) { 3 }.toMutableList().apply { this[2] = 73 }
        assertEquals("Snow likely 11a–12p", WeatherSummary.precip(hours(r, c), start))
    }

    @Test fun `wind range and gusts over the threshold`() {
        val w = listOf(6, 7, 9, 12, 15, 18, 22, 20, 16, 12, 9, 7)
        val g = listOf(10, 12, 15, 18, 24, 29, 34, 30, 24, 18, 14, 11)
        assertEquals("Wind 6–22 mph, gusts to 34 around 3p", WeatherSummary.wind(hours(dry, wind = w, gust = g), UnitSystem.IMPERIAL, 25.0))
    }

    @Test fun `gentle wind without gust note`() {
        assertEquals("Wind 8 mph", WeatherSummary.wind(hours(dry), UnitSystem.IMPERIAL, 25.0))
        assertEquals("Wind 8 km/h", WeatherSummary.wind(hours(dry), UnitSystem.METRIC, 40.0))
        assertEquals("Calm", WeatherSummary.wind(hours(dry, wind = List(12) { 1 }), UnitSystem.IMPERIAL, 25.0))
    }

    @Test fun `rain jacket at the threshold or with measurable rain`() {
        assertFalse(WeatherSummary.rainJacket(hours(dry), 30, UnitSystem.IMPERIAL))
        assertTrue(WeatherSummary.rainJacket(hours(dry.toMutableList().apply { this[11] = 30 }), 30, UnitSystem.IMPERIAL))
        val wetButLowChance = hours(dry).toMutableList().apply { this[2] = this[2].copy(precipAmount = 0.02) }
        assertTrue(WeatherSummary.rainJacket(wetButLowChance, 30, UnitSystem.IMPERIAL))
    }

    private fun quarters(vararg precip: Double) = precip.mapIndexed { i, p -> QuarterHour(LocalDateTime.of(2026, 12, 1, 9, 0).plusMinutes(15L * i), p) }

    @Test fun `nowcast rain starting soon`() {
        val q = quarters(0.0, 0.0, 0.02, 0.03)
        assertEquals("Rain starting in ~25 min", WeatherSummary.nowcast(q, LocalDateTime.of(2026, 12, 1, 9, 5), UnitSystem.IMPERIAL))
    }

    @Test fun `nowcast rain about to start`() {
        val q = quarters(0.0, 0.02)
        assertEquals("Rain starting any minute", WeatherSummary.nowcast(q, LocalDateTime.of(2026, 12, 1, 9, 12), UnitSystem.IMPERIAL))
    }

    @Test fun `nowcast rain stopping`() {
        val q = quarters(0.03, 0.02, 0.0, 0.0)
        assertEquals("Rain stopping in ~25 min", WeatherSummary.nowcast(q, LocalDateTime.of(2026, 12, 1, 9, 5), UnitSystem.IMPERIAL))
    }

    @Test fun `no nowcast when dry or raining throughout`() {
        assertNull(WeatherSummary.nowcast(quarters(0.0, 0.0, 0.0), LocalDateTime.of(2026, 12, 1, 9, 5), UnitSystem.IMPERIAL))
        assertNull(WeatherSummary.nowcast(quarters(0.02, 0.02, 0.02), LocalDateTime.of(2026, 12, 1, 9, 5), UnitSystem.IMPERIAL))
    }

    private val day = DayForecast(LocalDate.of(2026, 12, 1), 62.0, 51.0, LocalDateTime.of(2026, 12, 1, 7, 6), LocalDateTime.of(2026, 12, 1, 16, 51), 6.4)

    @Test fun `uv chip only at or over the threshold and before sunset`() {
        assertEquals(6, WeatherSummary.uv(day, 6, LocalDateTime.of(2026, 12, 1, 10, 0)))
        assertNull(WeatherSummary.uv(day, 7, LocalDateTime.of(2026, 12, 1, 10, 0)))
        assertNull(WeatherSummary.uv(day, 6, LocalDateTime.of(2026, 12, 1, 17, 0)))
        assertNull(WeatherSummary.uv(null, 6, LocalDateTime.of(2026, 12, 1, 10, 0)))
        // Not in the middle of the night, before sunrise.
        assertNull(WeatherSummary.uv(day, 6, LocalDateTime.of(2026, 12, 1, 0, 23)))
    }
}
