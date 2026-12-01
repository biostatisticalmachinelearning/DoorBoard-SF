package doorboard.core.demo

import doorboard.core.model.Severity
import doorboard.core.model.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class DemoBoardTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = LocalDateTime.of(2026, 11, 30, 8, 7, 30).atZone(zone).toInstant()
    private val board = DemoBoard.build(now, zone)

    private val allArrivals get() = board.transit.flatMap { c -> c.groups.flatMap { g -> g.lines.flatMap { it.arrivals } } }

    @Test fun `is flagged as demo`() = assertTrue(board.isDemo)

    @Test fun `shows both live and scheduled times`() {
        val sources = allArrivals.map { it.source }.toSet()
        assertEquals(setOf(TimeSource.LIVE, TimeSource.SCHEDULED), sources)
    }

    @Test fun `showcases last trip and ended service`() {
        assertTrue(allArrivals.any { it.isLastOfDay })
        val ended = board.transit.flatMap { it.groups }.flatMap { it.lines }.single { it.ended }
        assertTrue(ended.resumesAt != null)
    }

    @Test fun `includes a two-column BART card`() {
        assertTrue(board.transit.any { card -> card.groups.size == 2 && card.groups.all { it.title != null } })
    }

    @Test fun `no arrival is in the past`() {
        assertFalse(allArrivals.any { it.time.isBefore(now.minusSeconds(60)) })
    }

    @Test fun `shows the current design - alerts behind icons, no banners`() {
        assertTrue(board.banners.isEmpty())
        val cardAlerts = board.transit.flatMap { it.alerts }
        assertTrue(cardAlerts.any { it.severity == Severity.WARNING && it.badge != null })
        assertTrue(board.transit.first { it.id == "demo-bart" }.alerts.any { it.severity == Severity.ADVISORY })
        assertEquals(setOf(Severity.ADVISORY, Severity.INFO), board.weather!!.alerts.map { it.severity }.toSet())
    }

    @Test fun `weather has twelve hours starting at the current hour`() {
        assertNotNull(board.weather)
        val weather = board.weather!!
        assertEquals(12, weather.hours.size)
        assertEquals(LocalDateTime.of(2026, 11, 30, 8, 0), weather.hours.first().time)
        assertTrue(weather.hours.any { it.windGust >= weather.windyGustThreshold })
    }

    @Test fun `is deterministic`() = assertEquals(board, DemoBoard.build(now, zone))

    @Test fun `stays valid late at night`() {
        val late = LocalDateTime.of(2026, 11, 30, 23, 55).atZone(zone).toInstant()
        val b = DemoBoard.build(late, zone)
        assertEquals(12, b.weather!!.hours.size)
        assertTrue(b.transit.isNotEmpty())
    }
}
