package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BartRepositoryTest {
    private val t0 = Instant.parse("2026-12-01T03:57:00Z")

    @Test fun `fetches departures with the configured key and throttles to 30 s`() = runTest {
        val clock = TestClock(t0)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("bart/etd_embr.json")) }
        val repo = BartRepository(http, InMemoryBodyCache(), clock, apiKey = { "PUBLIC-KEY" })
        val r = repo.departures("EMBR")
        assertEquals(FetchStatus.FRESH, r.status)
        assertEquals("Embarcadero", r.data!!.stationName)
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.bart.gov/api/etd.aspx?") && url.contains("orig=EMBR") && url.contains("key=PUBLIC-KEY") && url.contains("json=y"))
        assertEquals("bart", http.requests.single().source)
        clock.advanceSeconds(10)
        assertEquals(FetchStatus.CACHED_RECENT, repo.departures("EMBR").status)
        assertEquals(1, http.requests.size)
    }
}
