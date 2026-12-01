package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AlertsRepositoryTest {
    private val t0 = Instant.parse("2026-12-01T04:00:00Z")

    @Test fun `511 alerts per agency, background priority, cached 15 minutes`() = runTest {
        val clock = TestClock(t0)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("sf511/servicealerts_sf.json")) }
        val repo = AlertsRepository(http, limiter, InMemoryBodyCache(), clock, sf511Key = { "k" }, bartKey = { "p" })
        val r = repo.transitAlerts("SF")
        assertEquals(15, r.data!!.size)
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.511.org/transit/servicealerts?") && url.contains("agency=SF") && url.contains("format=json") && url.contains("api_key=k"))
        assertEquals(null, limiter.pausedFor())
        clock.advanceSeconds(14 * 60)
        assertEquals(FetchStatus.CACHED_RECENT, repo.transitAlerts("SF").status)
        clock.advanceSeconds(2 * 60)
        repo.transitAlerts("SF")
        assertEquals(2, http.requests.size)
    }

    @Test fun `bart advisories need no 511 quota`() = runTest {
        val clock = TestClock(t0)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("bart/bsa.json")) }
        val repo = AlertsRepository(http, limiter, InMemoryBodyCache(), clock, sf511Key = { "k" }, bartKey = { "PUB" })
        assertEquals(1, repo.bartAdvisories().data!!.size)
        assertTrue(http.requests.single().url.contains("bsa.aspx?cmd=bsa") && http.requests.single().url.contains("key=PUB"))
        assertTrue(limiter.snapshot().recentRemaining.isEmpty())
    }
}
