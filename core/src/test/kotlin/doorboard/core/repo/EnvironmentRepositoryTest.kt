package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpResult
import doorboard.core.settings.WeatherLocation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EnvironmentRepositoryTest {
    private val loc = WeatherLocation(37.79, -122.40, "Downtown")

    @Test fun `NWS alerts by point, with a generic user agent and no email`() = runTest {
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("nws/alerts_point.json")) }
        val repo = EnvironmentRepository(http, InMemoryBodyCache(), TestClock(Instant.parse("2026-12-01T04:00:00Z")))
        val r = repo.nwsAlerts(loc)
        assertEquals(1, r.data!!.size)
        val req = http.requests.single()
        assertEquals("https://api.weather.gov/alerts/active?point=37.79,-122.4", req.url)
        assertEquals("nws", req.source)
        val ua = req.headers["User-Agent"]!!
        assertTrue(ua.startsWith("DoorBoard"))
        assertFalse(ua.contains("@"))
    }

    @Test fun `air quality from open-meteo, cached for an hour`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-01T04:00:00Z"))
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("openmeteo/airquality.json")) }
        val repo = EnvironmentRepository(http, InMemoryBodyCache(), clock)
        assertEquals(40, repo.airQuality(loc).data!!.usAqi)
        assertTrue(http.requests.single().url.startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=37.79&longitude=-122.4"))
        clock.advanceSeconds(59 * 60)
        repo.airQuality(loc)
        assertEquals(1, http.requests.size)
    }

    @Test fun `outside the US, NWS answers 404 and nothing breaks`() = runTest {
        val repo = EnvironmentRepository(FakeHttp { HttpResult.HttpError(404) }, InMemoryBodyCache(), TestClock(Instant.parse("2026-12-01T04:00:00Z")))
        val r = repo.nwsAlerts(loc)
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(null, r.data)
    }
}
