package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.model.UnitSystem
import doorboard.core.net.HttpResult
import doorboard.core.settings.WeatherLocation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WeatherRepositoryTest {
    private val loc = WeatherLocation(37.79, -122.40, "Downtown")

    @Test fun `builds the open-meteo URL, caches for 30 minutes`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-01T03:45:00Z"))
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("openmeteo/forecast.json")) }
        val repo = WeatherRepository(http, InMemoryBodyCache(), clock)
        val r = repo.forecast(loc, UnitSystem.IMPERIAL)
        assertEquals(FetchStatus.FRESH, r.status)
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?latitude=37.79&longitude=-122.4"))
        assertTrue(url.contains("temperature_unit=fahrenheit") && url.contains("wind_speed_unit=mph") && url.contains("precipitation_unit=inch"))
        assertTrue(url.contains("minutely_15=precipitation") && url.contains("timezone=auto"))
        assertTrue(url.contains("models=ncep_nbm_conus,best_match")) // NBM first, best match to fill its gaps
        assertEquals("weather", http.requests.single().source)
        clock.advanceSeconds(29 * 60)
        assertEquals(FetchStatus.CACHED_RECENT, repo.forecast(loc, UnitSystem.IMPERIAL).status)
        assertEquals(1, http.requests.size)
        clock.advanceSeconds(2 * 60)
        repo.forecast(loc, UnitSystem.IMPERIAL)
        assertEquals(2, http.requests.size)
    }

    @Test fun `metric units and a separate cache entry`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-01T03:45:00Z"))
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("openmeteo/forecast.json")) }
        val repo = WeatherRepository(http, InMemoryBodyCache(), clock)
        repo.forecast(loc, UnitSystem.IMPERIAL)
        repo.forecast(loc, UnitSystem.METRIC)
        assertEquals(2, http.requests.size)
        assertTrue(http.requests.last().url.contains("temperature_unit=celsius") && http.requests.last().url.contains("wind_speed_unit=kmh"))
    }
}
