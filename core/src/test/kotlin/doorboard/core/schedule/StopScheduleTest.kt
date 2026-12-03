package doorboard.core.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A cut of Muni's real GTFS timetable at a public downtown stop (Market St & 4th St, 15643); the
 * expected times were computed independently in Python from the same file.
 */
class StopScheduleTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val stop = "15643"
    private val fetched = Instant.parse("2026-12-02T00:00:00Z")
    private val schedule = javaClass.getResourceAsStream("/fixtures/gtfs/sf_market_4th.zip")!!.use {
        GtfsScheduleParser.parse(it, agency = "SF", stopCodes = setOf(stop), fetchedAt = fetched)
    }
    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun local(i: Instant?) = i?.atZone(zone)?.toLocalDateTime()?.truncatedTo(java.time.temporal.ChronoUnit.MINUTES)?.toString()

    @Test fun `reads the feed's dates and the stop's lines`() {
        assertEquals(20261205, schedule.feedStart)
        assertEquals(20270129, schedule.feedEnd)
        assertTrue(schedule.covers(LocalDate.parse("2026-12-07")))
        assertFalse(schedule.covers(LocalDate.parse("2026-12-02")))
        assertEquals(setOf("9", "9R", "F", "KLM", "FBUS", "KBUS", "LOWL", "NBUS", "NOWL"), schedule.lines(stop))
    }

    @Test fun `the last bus is the one before the next hour without service`() {
        val f = schedule.state(stop, "F", at("2026-12-07T20:00"), zone)!!
        assertEquals("2026-12-07T22:18", local(f.lastTrip))
        assertEquals("2026-12-08T06:18", local(f.resumesAt))
        assertFalse(f.inBreak)
        val nine = schedule.state(stop, "9", at("2026-12-07T20:00"), zone)!!
        assertEquals("2026-12-08T00:39", local(nine.lastTrip)) // after midnight
        assertEquals("2026-12-08T05:44", local(nine.resumesAt))
    }

    @Test fun `owl lines end in the morning and resume after midnight`() {
        val evening = schedule.state(stop, "NOWL", at("2026-12-07T20:00"), zone)!!
        assertTrue(evening.inBreak)
        assertEquals("2026-12-07T05:54", local(evening.lastTrip))
        assertEquals("2026-12-08T00:54", local(evening.resumesAt))
        val night = schedule.state(stop, "NOWL", at("2026-12-08T02:00"), zone)!!
        assertFalse(night.inBreak)
        assertEquals("2026-12-08T05:54", local(night.lastTrip))
        assertEquals("2026-12-09T00:54", local(night.resumesAt))
    }

    @Test fun `during a break the line is not running, with the next trip`() {
        val nine = schedule.state(stop, "9", at("2026-12-07T12:00"), zone)!!
        assertTrue(nine.inBreak) // on weekdays the 9 skips this stop from 07:34 to 18:53
        assertEquals("2026-12-07T07:34", local(nine.lastTrip))
        assertEquals("2026-12-07T18:53", local(nine.resumesAt))
        val late = schedule.state(stop, "F", at("2026-12-07T23:30"), zone)!!
        assertTrue(late.inBreak)
        assertEquals("2026-12-08T06:18", local(late.resumesAt))
    }

    @Test fun `a slightly late last bus still matches its scheduled trip`() {
        val f = schedule.state(stop, "F", at("2026-12-07T22:25"), zone)!!
        assertFalse(f.inBreak)
        assertEquals("2026-12-07T22:18", local(f.lastTrip))
    }

    @Test fun `weekend service differs and lines that do not run are known`() {
        val sat = schedule.state(stop, "9", at("2026-12-05T20:00"), zone)!!
        assertEquals("2026-12-06T00:28", local(sat.lastTrip))
        val r = schedule.state(stop, "9R", at("2026-12-05T12:00"), zone)!!
        assertTrue(r.inBreak) // no 9R on Saturday
        assertEquals("2026-12-07T07:51", local(r.resumesAt))
    }

    @Test fun `nothing is claimed for dates the feed does not cover or unknown lines`() {
        assertNull(schedule.state(stop, "F", at("2026-12-02T20:00"), zone))
        assertNull(schedule.state(stop, "38", at("2026-12-07T20:00"), zone))
        assertNull(schedule.state("99999", "F", at("2026-12-07T20:00"), zone))
    }

    @Test fun `survives a save and load`() {
        assertEquals(schedule, StopSchedule.decode(schedule.encode()))
        assertNull(StopSchedule.decode("nope"))
    }

    @Test fun `a line with buses every 70 minutes is not mistaken for one that has stopped`() {
        // Synthetic: every day, 06:00 to 21:50 every 70 min.
        val trips = (0 until 14).map { (6 * 3600 + it * 70 * 60) shl 12 }
        val sparse = StopSchedule("X", 20260101, 20271231, "t", 0, listOf("1"), listOf(ScheduleService("1111111", 20260101, 20271231)), mapOf("1|S" to trips))
        val noon = sparse.state("1", "S", at("2026-12-07T12:00"), zone)!!
        assertFalse(noon.inBreak)
        assertEquals("2026-12-07T21:10", local(noon.lastTrip))
        assertEquals("2026-12-08T06:00", local(noon.resumesAt))
    }
}
