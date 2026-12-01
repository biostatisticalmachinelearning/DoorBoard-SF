package doorboard.core.repo

import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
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
        val repo = TransitRepository(http, Sf511Throttle(InMemoryThrottleStore(), clock), InMemoryBodyCache(), clock, apiKey = { key })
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

    @Test fun `511's remaining count from each response is fed to the throttle`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        val repo = TransitRepository(FakeHttp { HttpResult.Ok(200, body, rateLimitRemaining = 17) }, throttle, InMemoryBodyCache(), clock, apiKey = { "k" })
        repo.stop("SF", "15643")
        assertEquals(listOf(17), throttle.snapshot().recentRemaining)
        assertEquals(java.time.Duration.ofMinutes(3), throttle.refreshInterval())
    }

    @Test fun `a 429 keeps the cache, pauses 511 and says when it will try again`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        var refuse = false
        val http = FakeHttp { if (refuse) HttpResult.HttpError(429, rateLimitRemaining = 0) else HttpResult.Ok(200, body, 40) }
        val repo = TransitRepository(http, throttle, InMemoryBodyCache(), clock, apiKey = { "k" })
        repo.stop("SF", "15643")
        refuse = true
        clock.advanceSeconds(60)
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.QUOTA_LIMITED, r.status)
        assertEquals(7, r.data!!.size)
        assertEquals(java.time.Duration.ofMinutes(5), r.retryIn)
        // While paused, nothing is sent.
        clock.advanceSeconds(60)
        assertEquals(FetchStatus.QUOTA_LIMITED, repo.stop("SF", "15643").status)
        assertEquals(2, http.requests.size)
    }

    @Test fun `network failure keeps the cache and leaves the throttle alone`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        var fail = false
        val http = FakeHttp { if (fail) HttpResult.NetworkError("offline") else HttpResult.Ok(200, body) }
        val repo = TransitRepository(http, throttle, InMemoryBodyCache(), clock, apiKey = { "k" })
        repo.stop("SF", "15643")
        fail = true
        clock.advanceSeconds(60)
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(7, r.data!!.size)
        assertEquals(null, throttle.pausedFor())
    }

    @Test fun `other HTTP errors keep the cache and don't pause`() = runTest {
        val clock = TestClock(t0)
        val throttle = Sf511Throttle(InMemoryThrottleStore(), clock)
        val repo = TransitRepository(FakeHttp { HttpResult.HttpError(500) }, throttle, InMemoryBodyCache(), clock, apiKey = { "k" })
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertEquals(500, r.httpCode)
        assertEquals(null, throttle.pausedFor())
    }

    @Test fun `a garbled body is a failure, not a crash`() = runTest {
        val (repo, _, _) = setup(respond = { HttpResult.Ok(200, "<html>oops</html>") })
        val r = repo.stop("SF", "15643")
        assertEquals(FetchStatus.FAILED, r.status)
        assertFalse(r.data != null)
    }
}
