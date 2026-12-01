package doorboard.core.ratelimit

import doorboard.core.TestClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class RateLimiterTest {
    private val t0 = Instant.parse("2026-12-01T16:00:00Z")

    @Test fun `grants arrivals up to 55 per rolling hour`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        repeat(55) { assertNotNull(limiter.tryAcquire(Priority.ARRIVALS)) }
        assertNull(limiter.tryAcquire(Priority.ARRIVALS))
        assertEquals(55, limiter.used())
    }

    @Test fun `background work stops at 45 so it never starves arrivals`() = runTest {
        val limiter = RateLimiter(InMemoryRequestLogStore(), TestClock(t0))
        repeat(45) { assertNotNull(limiter.tryAcquire(Priority.BACKGROUND)) }
        assertNull(limiter.tryAcquire(Priority.BACKGROUND))
        assertNotNull(limiter.tryAcquire(Priority.ARRIVALS))
    }

    @Test fun `entries older than an hour expire`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        repeat(55) { limiter.tryAcquire(Priority.ARRIVALS) }
        clock.now = t0.plus(Duration.ofMinutes(60)).plusSeconds(1)
        assertEquals(0, limiter.used())
        assertNotNull(limiter.tryAcquire(Priority.ARRIVALS))
    }

    @Test fun `reports when the next slot frees up`() = runTest {
        val clock = TestClock(t0)
        val limiter = RateLimiter(InMemoryRequestLogStore(), clock)
        limiter.tryAcquire(Priority.ARRIVALS)            // at t0
        clock.advanceSeconds(600)
        repeat(54) { limiter.tryAcquire(Priority.ARRIVALS) } // at t0+10m
        assertEquals(Duration.ofMinutes(50), limiter.waitFor(Priority.ARRIVALS))
        assertEquals(Duration.ZERO, RateLimiter(InMemoryRequestLogStore(), clock).waitFor(Priority.ARRIVALS))
    }

    @Test fun `a refunded permit gives the slot back`() = runTest {
        val limiter = RateLimiter(InMemoryRequestLogStore(), TestClock(t0))
        val permit = limiter.tryAcquire(Priority.ARRIVALS)!!
        limiter.refund(permit)
        assertEquals(0, limiter.used())
    }

    @Test fun `the log survives a restart through the store`() = runTest {
        val store = InMemoryRequestLogStore()
        val clock = TestClock(t0)
        repeat(10) { RateLimiter(store, clock).tryAcquire(Priority.ARRIVALS) }
        assertEquals(10, RateLimiter(store, clock).used())
    }

    @Test fun `thirty wakes in one hour never exceed 55 requests`() = runTest {
        val clock = TestClock(t0)
        val store = InMemoryRequestLogStore()
        val limiter = RateLimiter(store, clock)
        var granted = 0
        repeat(30) {
            // Each wake: 3 stops refreshed on wake, then once more 60 s later while the screen is on.
            repeat(3) { if (limiter.tryAcquire(Priority.ARRIVALS) != null) granted++ }
            clock.advanceSeconds(60)
            repeat(3) { if (limiter.tryAcquire(Priority.ARRIVALS) != null) granted++ }
            clock.advanceSeconds(60)
        }
        assertTrue("granted $granted", granted <= 55)
        assertTrue(store.times.size <= 55)
    }
}
