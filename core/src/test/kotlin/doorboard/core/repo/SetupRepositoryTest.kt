package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.geo.LocationQuery
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SetupRepositoryTest {
    private val t0 = Instant.parse("2026-12-01T04:00:00Z")

    private fun repo(respond: (String) -> HttpResult): Triple<SetupRepository, FakeHttp, Pair<TestClock, Sf511Throttle>> {
        val clock = TestClock(t0)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val http = FakeHttp { respond(it.url) }
        val cache = InMemoryBodyCache()
        val transit = TransitRepository(http, limiter, cache, clock, apiKey = { "k" })
        return Triple(SetupRepository(http, limiter, cache, clock, transit), http, clock to limiter)
    }

    @Test fun `agencies come from 511 operators, cached for 30 days, and report 511's remaining count`() = runTest {
        val (setup, http, cl) = repo { HttpResult.Ok(200, Fixtures.read("sf511/operators.json"), rateLimitRemaining = 42) }
        val first = setup.operators("my-key")
        assertEquals(FetchStatus.FRESH, first.status)
        assertTrue(first.data!!.any { it.id == "SF" })
        assertTrue(http.requests.single().url.contains("api_key=my-key"))
        assertEquals(listOf(42), cl.second.snapshot().recentRemaining)
        cl.first.advanceSeconds(29L * 24 * 3600)
        assertEquals(FetchStatus.CACHED_RECENT, setup.operators("my-key").status)
        assertEquals(1, http.requests.size)
    }

    @Test fun `a rejected key is reported as HTTP 401`() = runTest {
        val (setup, _, _) = repo { HttpResult.HttpError(401) }
        val r = setup.operators("bad")
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(401, r.httpCode)
    }

    @Test fun `stop lookup lists the lines`() = runTest {
        val (setup, http, _) = repo { HttpResult.Ok(200, Fixtures.read("sf511/stopmonitoring_market_4th.json")) }
        val r = setup.lookupStop("SF", "15643")
        assertEquals("Market St & 4th St", r.data!!.stopName)
        assertEquals(3, r.data!!.lines.size)
        assertTrue(http.requests.single().url.contains("stopcode=15643"))
    }

    @Test fun `bart stations are cached`() = runTest {
        val (setup, http, _) = repo { HttpResult.Ok(200, Fixtures.read("bart/stns.json")) }
        setup.bartStations("PUB")
        setup.bartStations("PUB")
        assertEquals(1, http.requests.size)
        assertTrue(http.requests.single().url.contains("cmd=stns"))
    }

    @Test fun `street addresses use the census geocoder`() = runTest {
        val (setup, http, _) = repo { HttpResult.Ok(200, Fixtures.read("census/geocode_city_hall.json")) }
        val r = setup.geocode(LocationQuery.Address("1 Dr Carlton B Goodlett Pl, San Francisco"))
        assertTrue(http.requests.single().url.startsWith("https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?"))
        assertEquals("geocode", http.requests.single().source)
        assertEquals(37.778536095745, r.data!!.single().latitude, 1e-9)
    }

    @Test fun `places use open-meteo search`() = runTest {
        val (setup, http, _) = repo { HttpResult.Ok(200, Fixtures.read("openmeteo/geocode_zip.json")) }
        val r = setup.geocode(LocationQuery.Place("94102"))
        assertTrue(http.requests.single().url.startsWith("https://geocoding-api.open-meteo.com/v1/search?name=94102"))
        assertTrue(r.data!!.isNotEmpty())
    }

    @Test fun `coordinates need no request`() = runTest {
        val (setup, http, _) = repo { error("no request expected") }
        val r = setup.geocode(LocationQuery.Coordinates(37.7793, -122.4193))
        assertTrue(http.requests.isEmpty())
        assertEquals(37.7793, r.data!!.single().latitude, 0.0)
    }
}
