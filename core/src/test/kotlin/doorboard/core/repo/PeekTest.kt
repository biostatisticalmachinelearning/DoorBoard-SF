package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** On wake, the board shows cached data within a frame: peeking must never touch the network. */
class PeekTest {
    @Test fun `peek returns cached data without a request`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-01T03:55:00Z"))
        val http = FakeHttp { HttpResult.Ok(200, Fixtures.read("sf511/stopmonitoring_market_4th.json")) }
        val cache = InMemoryBodyCache()
        val repo = TransitRepository(http, Sf511Throttle(InMemoryThrottleStore(), clock), cache, clock, apiKey = { "k" })
        assertNull(repo.peek("SF", "15643"))
        repo.stop("SF", "15643")
        clock.advanceSeconds(600)
        val peeked = repo.peek("SF", "15643")!!
        assertEquals(7, peeked.data!!.size)
        assertEquals(1, http.requests.size)

        val bart = BartRepository(FakeHttp { HttpResult.Ok(200, Fixtures.read("bart/etd_embr.json")) }, cache, clock, apiKey = { "p" })
        assertNull(bart.peek("EMBR"))
    }
}
