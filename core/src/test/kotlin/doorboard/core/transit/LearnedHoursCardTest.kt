package doorboard.core.transit

import doorboard.core.model.StopConfig
import doorboard.core.model.TimeSource
import doorboard.core.sf511.StopPrediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class LearnedHoursCardTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = LocalDateTime.of(2026, 12, 1, 21, 58).atZone(zone).toInstant()
    private val stop = StopConfig("s", "SF", "1", "Somewhere", lines = listOf("12"))
    private fun pred(h: Int, m: Int) = StopPrediction("12", "PACIFIC", "IB", "Downtown", LocalDateTime.of(2026, 12, 1, h, m).atZone(zone).toInstant(), TimeSource.LIVE, null)
    private fun hours(last: LocalTime? = LocalTime.of(22, 11), ended: Boolean = false, notStarted: Boolean = false, next: LocalTime? = LocalTime.of(6, 2)) =
        LineHours(last, LocalTime.of(6, 2), next, ended, notStarted)

    private fun line(preds: List<StopPrediction>, h: LineHours?, at: java.time.Instant = now) =
        StopCardBuilder.build(stop, preds, at, at, hours = { h }, zone = zone).groups.single().lines.single()

    @Test fun `the final predicted arrival near the learned last trip is tagged LAST`() {
        val l = line(listOf(pred(22, 13)), hours())
        assertTrue(l.arrivals.single().isLastOfDay)
    }

    @Test fun `an arrival far from the learned last trip is not tagged`() {
        val l = line(listOf(pred(22, 0)), hours(last = LocalTime.of(23, 30)))
        assertFalse(l.arrivals.single().isLastOfDay)
    }

    @Test fun `an arrival followed by another is not the last`() {
        val l = line(listOf(pred(22, 5), pred(22, 13)), hours())
        assertEquals(listOf(false, true), l.arrivals.map { it.isLastOfDay })
    }

    @Test fun `after service ends, the line says so with tomorrow's first trip`() {
        val later = LocalDateTime.of(2026, 12, 1, 22, 30).atZone(zone).toInstant()
        val l = line(emptyList(), hours(ended = true), later)
        assertTrue(l.ended)
        assertEquals(LocalDateTime.of(2026, 12, 2, 6, 2).atZone(zone).toInstant(), l.resumesAt)
    }

    @Test fun `before the first trip, the line shows when it starts`() {
        val early = LocalDateTime.of(2026, 12, 2, 5, 10).atZone(zone).toInstant()
        val l = line(emptyList(), hours(notStarted = true), early)
        assertTrue(l.notStarted)
        assertEquals(LocalDateTime.of(2026, 12, 2, 6, 2).atZone(zone).toInstant(), l.resumesAt)
    }

    @Test fun `nothing learned keeps the old behaviour`() {
        val l = line(emptyList(), null)
        assertFalse(l.ended)
        assertEquals(null, l.resumesAt)
    }
}
