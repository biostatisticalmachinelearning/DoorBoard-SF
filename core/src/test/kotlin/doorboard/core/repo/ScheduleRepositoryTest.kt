package doorboard.core.repo

import doorboard.core.TestClock
import doorboard.core.net.HttpRequest
import doorboard.core.net.StreamFetcher
import doorboard.core.net.StreamResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.schedule.InMemoryScheduleStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId

class ScheduleRepositoryTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val zipBytes = javaClass.getResourceAsStream("/fixtures/gtfs/sf_market_4th.zip")!!.readBytes()

    private class FakeStream(private val bytes: () -> ByteArray, private val code: Int = 200) : StreamFetcher {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun <T> stream(request: HttpRequest, read: (InputStream) -> T): StreamResult<T> {
            requests += request
            return if (code == 200) StreamResult.Ok(code, read(bytes().inputStream()), rateLimitRemaining = 55) else StreamResult.HttpError(code, null)
        }
    }

    private fun repo(clock: TestClock, http: StreamFetcher, storage: InMemoryScheduleStorage = InMemoryScheduleStorage(), key: String = "k") =
        ScheduleRepository(http, Sf511Throttle(InMemoryThrottleStore(), clock), clock, apiKey = { key }, storage = storage, zone = zone)

    @Test fun `downloads the agency's timetable once and keeps the user's stops`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val http = FakeStream({ zipBytes })
        val r = repo(clock, http)
        val s = r.refreshIfNeeded("SF", setOf("15643"))
        assertNotNull(s.firstOrNull())
        val url = http.requests.single().url
        assertTrue(url.startsWith("https://api.511.org/transit/datafeeds?") && url.contains("operator_id=SF") && url.contains("api_key=k"))
        assertEquals("511-schedule", http.requests.single().source)
        // Next refresh within a week: nothing downloaded.
        clock.advanceSeconds(3 * 86400L)
        r.refreshIfNeeded("SF", setOf("15643"))
        assertEquals(1, http.requests.size)
        assertNotNull(r.forDate("SF", java.time.LocalDate.parse("2026-12-10")))
    }

    @Test fun `downloads again when stops change, after a week, or when the timetable has ended`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val http = FakeStream({ zipBytes })
        val r = repo(clock, http)
        r.refreshIfNeeded("SF", setOf("15643"))
        r.refreshIfNeeded("SF", setOf("15643", "13230"))
        assertEquals(2, http.requests.size)
        clock.advanceSeconds(8 * 86400L)
        r.refreshIfNeeded("SF", setOf("15643", "13230"))
        assertEquals(3, http.requests.size)
    }

    @Test fun `an upcoming timetable is kept next to the current one until it starts`() = runTest {
        // 2 Dec: the downloaded feed only starts on 5 Dec.
        val clock = TestClock(Instant.parse("2026-12-02T20:00:00Z"))
        val r = repo(clock, FakeStream({ zipBytes }))
        r.refreshIfNeeded("SF", setOf("15643"))
        assertNull(r.forDate("SF", java.time.LocalDate.parse("2026-12-02")))
        assertNotNull(r.forDate("SF", java.time.LocalDate.parse("2026-12-05")))
    }

    @Test fun `without a key or with a failing server, nothing changes`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val noKey = FakeStream({ zipBytes })
        assertTrue(repo(clock, noKey, key = "").refreshIfNeeded("SF", setOf("15643")).isEmpty())
        assertTrue(noKey.requests.isEmpty())
        assertTrue(repo(clock, FakeStream({ zipBytes }, code = 500)).refreshIfNeeded("SF", setOf("15643")).isEmpty())
    }

    @Test fun `a timetable that disagrees with what ran is downloaded again after a day, not a week`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val http = FakeStream({ zipBytes })
        val r = repo(clock, http)
        r.refreshIfNeeded("SF", setOf("15643"))
        clock.advanceSeconds(3600)
        r.refreshIfNeeded("SF", setOf("15643"), suspect = true)
        assertEquals(1, http.requests.size) // checked under a day ago
        clock.advanceSeconds(86400)
        r.refreshIfNeeded("SF", setOf("15643"), suspect = true)
        assertEquals(2, http.requests.size)
        assertEquals(clock.instant().toEpochMilli(), r.all("SF").single().fetchedAtMillis) // same version, check time updated
    }

    @Test fun `an expired timetable is never used, even when a new one can't be downloaded`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val storage = InMemoryScheduleStorage()
        repo(clock, FakeStream({ zipBytes }), storage).refreshIfNeeded("SF", setOf("15643"))
        clock.now = Instant.parse("2027-02-01T20:00:00Z") // the feed ended on 29 Jan
        val later = repo(clock, FakeStream({ zipBytes }, code = 500), storage)
        assertTrue(later.refreshIfNeeded("SF", setOf("15643")).isEmpty())
        assertNull(later.forDate("SF", java.time.LocalDate.parse("2027-02-01")))
    }

    @Test fun `check now downloads straight away`() = runTest {
        val clock = TestClock(Instant.parse("2026-12-07T20:00:00Z"))
        val http = FakeStream({ zipBytes })
        val r = repo(clock, http)
        r.refreshIfNeeded("SF", setOf("15643"))
        r.refreshIfNeeded("SF", setOf("15643"), force = true)
        assertEquals(2, http.requests.size)
    }
}
