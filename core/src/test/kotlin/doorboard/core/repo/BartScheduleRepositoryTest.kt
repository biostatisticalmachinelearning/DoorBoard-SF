package doorboard.core.repo


import doorboard.core.Fixtures
import doorboard.core.TestClock
import doorboard.core.bart.InMemoryBartScheduleStorage
import doorboard.core.net.HttpResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BartScheduleRepositoryTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val http = FakeHttp { req ->
        HttpResult.Ok(200, if ("cmd=routes" in req.url) Fixtures.read("bart/routes.json") else Fixtures.read("bart/stnsched_embr.json"))
    }

    @Test fun `fetches today's schedule once per service day`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-03T04:00:00Z")) // 8 pm Wed 2 Dec in SF
        val repo = BartScheduleRepository(http, clock, apiKey = { "KEY" }, storage = InMemoryBartScheduleStorage(), zone = zone)
        val s = repo.refreshIfNeeded("EMBR")
        assertNotNull(s)
        assertEquals("2026-12-02", s!!.date)
        assertTrue(http.requests.any { "cmd=stnsched" in it.url && "orig=EMBR" in it.url && "date=12/02/2026" in it.url && "key=KEY" in it.url })
        assertEquals(2, http.requests.size)
        // 12:30 am is still Wednesday's service: nothing new.
        clock.now = Instant.parse("2026-12-03T08:30:00Z")
        repo.refreshIfNeeded("EMBR")
        assertEquals(2, http.requests.size)
        // Thursday afternoon: a new day's schedule.
        clock.now = Instant.parse("2026-12-03T22:00:00Z")
        repo.refreshIfNeeded("EMBR")
        assertEquals(4, http.requests.size)
    }

    @Test fun `without a key nothing is fetched, and another station needs its own schedule`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-03T04:00:00Z"))
        val noKey = BartScheduleRepository(http, clock, apiKey = { "" }, storage = InMemoryBartScheduleStorage(), zone = zone)
        assertNull(noKey.refreshIfNeeded("EMBR"))
        assertTrue(http.requests.isEmpty())
        val storage = InMemoryBartScheduleStorage()
        BartScheduleRepository(http, clock, apiKey = { "K" }, storage = storage, zone = zone).refreshIfNeeded("EMBR")
        assertNull(BartScheduleRepository(http, clock, apiKey = { "K" }, storage = storage, zone = zone).current("MONT"))
    }
}
