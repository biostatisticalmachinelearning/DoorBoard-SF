package doorboard.core.transit

import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class LastServiceTest {
    private val now = Instant.parse("2026-12-01T06:30:00Z") // 10:30 pm Pacific
    private fun inMin(m: Long) = Arrival(now.plusSeconds(m * 60), TimeSource.LIVE)
    private fun line(vararg minutes: Long) = LineDepartures("12", "12", "Nob Hill", arrivals = minutes.map { inMin(it) })

    @Test fun `regular service is untouched`() {
        val l = line(5, 25, 45)
        assertEquals(l, LastService.apply(l, now))
    }

    @Test fun `an arrival followed by a long gap is the last trip, later ones are dropped`() {
        val result = LastService.apply(line(5, 25, 7 * 60), now)
        assertEquals(listOf(false, true), result.arrivals.map { it.isLastOfDay })
        assertEquals(2, result.arrivals.size)
        assertNull(result.resumesAt)
    }

    @Test fun `when the next trip is far away, service has ended until then`() {
        val result = LastService.apply(line(6 * 60 + 42, 7 * 60), now)
        assertTrue(result.arrivals.isEmpty())
        assertEquals(now.plusSeconds((6 * 60 + 42) * 60L), result.resumesAt)
    }

    @Test fun `exactly at the gap threshold counts as a gap`() {
        val result = LastService.apply(line(10, 10 + LastService.GAP_MINUTES), now)
        assertTrue(result.arrivals.first().isLastOfDay)
    }

    @Test fun `with only one arrival and nothing after it we cannot know it is the last`() {
        val result = LastService.apply(line(10), now)
        assertFalse(result.arrivals.single().isLastOfDay)
    }

    @Test fun `an arrival that just left is ignored when judging the gap`() {
        // A bus 30 s ago, the next tomorrow morning: service has ended.
        val l = LineDepartures("12", "12", "Nob Hill", arrivals = listOf(Arrival(now.minusSeconds(30), TimeSource.LIVE), inMin(400)))
        val result = LastService.apply(l, now)
        assertEquals(now.plusSeconds(400 * 60L), result.resumesAt)
    }

    @Test fun `on a line with long intervals, a 100-minute gap is just the next bus`() {
        // Buses every 45 min, then 100 min: under three typical intervals, so not the end of service.
        val r = LastService.apply(line(5, 50, 95, 195), now)
        assertTrue(r.arrivals.none { it.isLastOfDay })
        assertEquals(4, r.arrivals.size)
    }
}
