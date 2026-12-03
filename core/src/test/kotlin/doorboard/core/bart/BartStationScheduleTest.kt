package doorboard.core.bart

import doorboard.core.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** BART's real schedule for public Embarcadero station on Wed 2 Dec 2026; expected times computed in Python. */
class BartStationScheduleTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val schedule = BartScheduleParser.parse(
        Fixtures.read("bart/stnsched_embr.json"), Fixtures.read("bart/routes.json"), LocalDate.parse("2026-12-02"), zone, Instant.EPOCH,
    )
    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun hm(i: Instant?) = i?.atZone(zone)?.toLocalTime()?.toString()

    @Test fun `reads every train with its platform and line colour`() {
        assertEquals("EMBR", schedule.station)
        assertEquals(502, schedule.trains.size)
        assertEquals(setOf("1", "2"), schedule.trains.map { it.platform }.toSet())
    }

    @Test fun `each destination's last train tonight, told apart by name within a colour`() {
        val now = at("2026-12-02T20:00")
        assertEquals("00:40", hm(schedule.state("1", "#FFFF33", "SF Airport", now)!!.lastTrip))
        assertEquals("01:10", hm(schedule.state("1", "#ffff33", "Millbrae", now)!!.lastTrip))
        assertEquals("00:31", hm(schedule.state("2", "#ffff33", "Antioch", now)!!.lastTrip))
        assertEquals("00:22", hm(schedule.state("2", "#ffff33", "Pittsburg/Bay Point", now)!!.lastTrip))
        assertEquals("00:31", hm(schedule.state("1", "#0099cc", "Daly City", now)!!.lastTrip))
    }

    @Test fun `after a line's last train it has ended for the night`() {
        val red = schedule.state("2", "#ff0000", "Richmond", at("2026-12-02T22:00"))!!
        assertEquals("21:29", hm(red.lastTrip))
        assertTrue(red.inBreak)
        assertFalse(schedule.state("2", "#ff0000", "Richmond", at("2026-12-02T21:00"))!!.inBreak)
    }

    @Test fun `unknown colours or another service day give nothing`() {
        assertNull(schedule.state("1", "#123456", "Nowhere", at("2026-12-02T20:00")))
        assertNull(schedule.state("1", "#ffff33", "Millbrae", at("2026-12-04T20:00")))
    }

    @Test fun `survives a save and load`() {
        assertEquals(schedule, BartStationSchedule.decode(schedule.encode()))
    }
}
