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

class TripUpdatesRepositoryTest {
    private val t0 = Instant.parse("2026-12-01T19:00:00Z")

    @Test fun `fetches the agency feed once a minute and filters to the stops asked for`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("sf511/tripupdates_trimmed.json"), rateLimitRemaining = 40) }
        val repo = TripUpdatesRepository(http, throttle, clock, apiKey = { "k" })
        val r = repo.forStops("SF", setOf("15643"))
        assertEquals(FetchStatus.FRESH, r.status)
        assertTrue(r.data!!.isNotEmpty())
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.511.org/transit/tripupdates?") && url.contains("agency=SF") && url.contains("format=json"))
        assertEquals(listOf(40), throttle.snapshot().recentRemaining)
        clock.advanceSeconds(30)
        assertEquals(FetchStatus.CACHED_RECENT, repo.forStops("SF", setOf("15643")).status)
        assertEquals(1, http.requests.size)
    }

    @Test fun `respects a 511 pause`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        throttle.onResponse(429, 0)
        val http = FakeHttp { error("must not request while paused") }
        val r = TripUpdatesRepository(http, throttle, clock, apiKey = { "k" }).forStops("SF", setOf("15643"))
        assertEquals(FetchStatus.QUOTA_LIMITED, r.status)
    }

    @Test fun `one fetch serves every stop for a minute`() = runTest {
        val clock = TestClock(t0)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("sf511/tripupdates_trimmed.json")) }
        val repo = TripUpdatesRepository(http, Sf511Throttle(InMemoryThrottleStore(), clock), clock, apiKey = { "k" })
        repo.forStops("SF", setOf("15643"))
        clock.advanceSeconds(40)
        assertEquals(FetchStatus.CACHED_RECENT, repo.forStops("SF", setOf("99999")).status)
        assertEquals(1, http.requests.size)
        clock.advanceSeconds(25)
        repo.forStops("SF", setOf("15643"))
        assertEquals(2, http.requests.size)
    }

    @Test fun `peek returns a feed up to five minutes old without a request`() = runTest {
        val clock = TestClock(t0)
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("sf511/tripupdates_trimmed.json")) }
        val repo = TripUpdatesRepository(http, Sf511Throttle(InMemoryThrottleStore(), clock), clock, apiKey = { "k" })
        assertEquals(null, repo.peek("SF", setOf("15643")))
        repo.forStops("SF", setOf("15643"))
        clock.advanceSeconds(4 * 60 + 50)
        val p = repo.peek("SF", setOf("15643"))!!
        assertTrue(p.data!!.isNotEmpty())
        assertEquals(t0, p.fetchedAt)
        clock.advanceSeconds(20)
        assertEquals(null, repo.peek("SF", setOf("15643")))
        assertEquals(1, http.requests.size)
    }
}
