package doorboard.core.ratelimit

import doorboard.core.TestClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class Sf511ThrottleTest {
    private val t0 = Instant.parse("2026-12-01T16:00:00Z")
    private fun throttle(clock: TestClock = TestClock(t0), store: ThrottleStore = InMemoryThrottleStore()) = Sf511Throttle(store, clock)

    @Test fun `refreshes every minute when 511 has plenty left`() = runTest {
        val t = throttle()
        assertEquals(Duration.ofMinutes(1), t.refreshInterval())
        repeat(5) { t.onResponse(200, 45) }
        assertEquals(Duration.ofMinutes(1), t.refreshInterval())
    }

    @Test fun `slows down by the lowest of the last five counts`() = runTest {
        val t = throttle()
        t.onResponse(200, 29); assertEquals(Duration.ofMinutes(2), t.refreshInterval())
        t.onResponse(200, 19); assertEquals(Duration.ofMinutes(3), t.refreshInterval())
        t.onResponse(200, 9); assertEquals(Duration.ofMinutes(5), t.refreshInterval())
        t.onResponse(200, 50) // one busy server is enough: the 9 is still among the last five
        assertEquals(Duration.ofMinutes(5), t.refreshInterval())
    }

    @Test fun `speeds back up once high counts push the low ones out`() = runTest {
        val t = throttle()
        t.onResponse(200, 9)
        repeat(5) { t.onResponse(200, 50) }
        assertEquals(Duration.ofMinutes(1), t.refreshInterval())
        assertEquals(listOf(50, 50, 50, 50, 50), t.snapshot().recentRemaining)
    }

    @Test fun `thresholds are strictly lower than 30, 20 and 10`() = runTest {
        val t = throttle()
        t.onResponse(200, 30); assertEquals(Duration.ofMinutes(1), t.refreshInterval())
        val u = throttle(); u.onResponse(200, 20); assertEquals(Duration.ofMinutes(2), u.refreshInterval())
        val v = throttle(); v.onResponse(200, 10); assertEquals(Duration.ofMinutes(3), v.refreshInterval())
    }

    @Test fun `a 429 pauses five minutes, then allows one try`() = runTest {
        val clock = TestClock(t0)
        val t = throttle(clock)
        t.onResponse(429, 0)
        assertEquals(Duration.ofMinutes(5), t.pausedFor())
        clock.advanceSeconds(299); assertEquals(Duration.ofSeconds(1), t.pausedFor())
        clock.advanceSeconds(1); assertNull(t.pausedFor())
    }

    @Test fun `two 429s in a row pause ten minutes`() = runTest {
        val clock = TestClock(t0)
        val t = throttle(clock)
        t.onResponse(429, 0)
        clock.advanceSeconds(300)
        t.onResponse(429, 0)
        assertEquals(Duration.ofMinutes(10), t.pausedFor())
    }

    @Test fun `a success in between resets the strikes`() = runTest {
        val clock = TestClock(t0)
        val t = throttle(clock)
        t.onResponse(429, 0)
        clock.advanceSeconds(300)
        t.onResponse(200, 4)
        t.onResponse(429, 0)
        assertEquals(Duration.ofMinutes(5), t.pausedFor())
    }

    @Test fun `responses without the header don't change the counts`() = runTest {
        val t = throttle()
        t.onResponse(200, 25)
        t.onResponse(200, null)
        assertEquals(listOf(25), t.snapshot().recentRemaining)
    }

    @Test fun `state survives a restart`() = runTest {
        val clock = TestClock(t0)
        val store = InMemoryThrottleStore()
        throttle(clock, store).apply { onResponse(200, 15); onResponse(429, 0) }
        val again = throttle(clock, store)
        assertEquals(Duration.ofMinutes(5), again.pausedFor())
        assertEquals(Duration.ofMinutes(3), again.refreshInterval())
    }
}
