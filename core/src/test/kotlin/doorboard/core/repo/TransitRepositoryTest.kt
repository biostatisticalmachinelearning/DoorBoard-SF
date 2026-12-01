package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryRequestLogStore
import doorboard.core.ratelimit.Priority
import doorboard.core.ratelimit.RateLimiter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FakeHttp(var respond: (HttpRequest) -> HttpResult) : HttpFetcher {
    val requests = mutableListOf<HttpRequest>()
    override suspend fun get(request: HttpRequest): HttpResult {
        requests += request
        return respond(request)
    }
}

class TransitRepositoryTest {
    private val t0 = Instant.parse("2026-12-01T03:55:00Z")
    private val body = Fixtures.read("sf511/stopmonitoring_market_4th.json")

    private fun setup(key: String? = "test-key", respond: (HttpRequest) -> HttpResult = { HttpResult.Ok(200, body) }): Triple<TransitRepository, FakeHttp, TestClock> {
        val clock = TestClock(t0)
        val http = FakeHttp(respond)
        val repo = TransitRepository(http, RateLimiter(InMemoryRequestLogStore(), clock), InMemoryBodyCache(), clock, apiKey = { key })
        return Triple(repo, http, clock)
    }

    @Test fun `fetches, parses and builds the 511 URL`() = runTest {
        val (repo, http, _) = setup()
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FRESH, r.status)
        assertEquals(7, r.data!!.size)
        assertEquals(t0, r.fetchedAt)
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.511.org/transit/StopMonitoring?"))
        assertTrue(url.contains("agency=SF") && url.contains("stopcode=15643") && url.contains("format=json") && url.contains("api_key=test-key"))
        assertEquals("511", http.requests.single().source)
    }

    @Test fun `never requests the same stop twice within 30 seconds`() = runTest {
        val (repo, http, clock) = setup()
        repo.stop("SF", "15643")
        clock.advanceSeconds(29)
        val again = repo.stop("SF", "15643")
        assertEquals(FetchStatus.CACHED_RECENT, again.status)
        assertEquals(1, http.requests.size)
        clock.advanceSeconds(2)
        repo.stop("SF", "15643")
        assertEquals(2, http.requests.size)
    }

    @Test fun `without a key nothing is fetched`() = runTest {
        val (repo, http, _) = setup(key = "")
        assertEquals(FetchStatus.NO_KEY, repo.stop("SF", "15643").status)
        assertTrue(http.requests.isEmpty())
    }

    @Test fun `quota exhausted returns the cache and says when the next update is`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        val http = FakeHttp { HttpResult.Ok(200, body) }
        val repo = TransitRepository(http, limiter, InMemoryBodyCache(), clock, apiKey = { "k" })
        repo.stop("SF", "15643")
        repeat(54) { limiter.tryAcquire(Priority.ARRIVALS) }
        clock.advanceSeconds(60)
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.QUOTA_LIMITED, r.status)
        assertEquals(7, r.data!!.size)
        assertEquals(t0, r.fetchedAt)
        assertTrue(r.retryIn!!.toMinutes() in 58..59)
    }

    @Test fun `network failure keeps the cache, marks failure and refunds the quota`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        var fail = false
        val http = FakeHttp { if (fail) HttpResult.NetworkError("offline") else HttpResult.Ok(200, body) }
        val repo = TransitRepository(http, limiter, InMemoryBodyCache(), clock, apiKey = { "k" })
        repo.stop("SF", "15643")
        fail = true
        clock.advanceSeconds(60)
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(7, r.data!!.size)
        assertEquals(1, limiter.used()) // the offline attempt never reached 511
    }

    @Test fun `HTTP errors count against the quota and keep the cache`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        val http = FakeHttp { HttpResult.HttpError(500) }
        val repo = TransitRepository(http, limiter, InMemoryBodyCache(), clock, apiKey = { "k" })
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(500, r.httpCode)
        assertEquals(1, limiter.used())
    }

    @Test fun `a garbled body is a failure, not a crash`() = runTest {
        val (repo, _, _) = setup(respond = { HttpResult.Ok(200, "<html>oops</html>") })
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertFalse(r.data != null)
    }
}
