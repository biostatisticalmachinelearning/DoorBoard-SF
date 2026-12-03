package doorboard.core.sf511

import doorboard.core.Fixtures
import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TripUpdatesTest {
    private val body = Fixtures.read("sf511/tripupdates_trimmed.json")
    private val feedTime = Instant.ofEpochSecond(1796152781)

    @Test fun `extracts only the requested stops`() {
        val times = TripUpdatesParser.parseForStops(body, setOf("15643"))
        assertTrue(times.isNotEmpty())
        assertTrue(times.all { it.stopId == "15643" })
        assertEquals(setOf("9R", "F"), times.map { it.routeId }.toSet())
        assertTrue(times.count { it.routeId == "F" } >= 8)
    }

    @Test fun `a non-zero delay marks a time as live`() {
        val times = TripUpdatesParser.parseForStops(body, setOf("15643"))
        // Counted from the fixture: 19 stop times with a non-zero delay, 0 without.
        assertEquals(19, times.count { it.live })
        assertEquals(0, times.count { !it.live })
    }

    @Test fun `unknown stops give nothing`() = assertTrue(TripUpdatesParser.parseForStops(body, setOf("00000")).isEmpty())

    @Test fun `garbage throws`() {
        assertThrows(ParseException::class.java) { TripUpdatesParser.parseForStops("nope", setOf("1")) }
    }

    private fun at(m: Long) = feedTime.plusSeconds(m * 60)

    @Test fun `merge adds the extra times, keeping the stop endpoint's own times and tags`() {
        val line = LineDepartures("F", "F", "Fisherman's Wharf", arrivals = listOf(
            Arrival(at(5), TimeSource.LIVE), Arrival(at(15), TimeSource.LIVE), Arrival(at(28), TimeSource.LIVE, isLastOfDay = false),
        ))
        val extra = listOf(
            TripStopTime("F", "15643", at(5).plusSeconds(40), live = false),   // same trip as the 5-minute live one
            TripStopTime("F", "15643", at(40), live = false),
            TripStopTime("F", "15643", at(52), live = true),
            TripStopTime("9R", "15643", at(9), live = true),                   // another line
            TripStopTime("F", "15643", at(-5), live = true),                   // already gone
        )
        val merged = MoreTimes.merge(line, extra, now = feedTime)
        assertEquals(listOf(at(5), at(15), at(28), at(40), at(52)), merged.map { it.time })
        assertEquals(listOf(TimeSource.LIVE, TimeSource.LIVE, TimeSource.LIVE, TimeSource.SCHEDULED, TimeSource.LIVE), merged.map { it.source })
    }

    @Test fun `extra times stop at 90 minutes`() {
        val line = LineDepartures("F", "F", "Wharf", arrivals = listOf(Arrival(at(5), TimeSource.LIVE)))
        val extra = listOf(TripStopTime("F", "15643", at(89), true), TripStopTime("F", "15643", at(90), true), TripStopTime("F", "15643", at(91), true))
        assertEquals(listOf(at(5), at(89), at(90)), MoreTimes.merge(line, extra, feedTime).map { it.time })
    }

    @Test fun `with no extra times the line is unchanged`() {
        val line = LineDepartures("F", "F", "Wharf", arrivals = listOf(Arrival(at(5), TimeSource.LIVE)))
        assertEquals(line.arrivals, MoreTimes.merge(line, emptyList(), feedTime))
    }

    @Test fun `a LAST tag is dropped when a later time for the line is known`() {
        val now = java.time.Instant.parse("2026-12-03T01:00:00Z")
        val own = listOf(
            doorboard.core.model.Arrival(now.plusSeconds(16 * 60), doorboard.core.model.TimeSource.LIVE),
            doorboard.core.model.Arrival(now.plusSeconds(43 * 60), doorboard.core.model.TimeSource.LIVE, isLastOfDay = true),
        )
        val line = doorboard.core.model.LineDepartures(lineId = "12", lineName = "12", destination = "Jackson + Van Ness", arrivals = own)
        val merged = MoreTimes.merge(line, listOf(TripStopTime("12", "40001", now.plusSeconds(63 * 60), live = true)), now)
        assertEquals(3, merged.size)
        assertTrue(merged.none { it.isLastOfDay })
        // With nothing later, the tag stays.
        assertTrue(MoreTimes.merge(line, emptyList(), now).last().isLastOfDay)
    }

    @Test fun `reports how far ahead the feed's lines typically reach`() {
        val view = TripUpdatesParser.parse(Fixtures.read("sf511/tripupdates_trimmed.json"), setOf("15643"))
        assertEquals(Instant.ofEpochSecond(1796160324), view.reach) // lower median of each line's furthest time
        assertEquals(TripUpdatesParser.parseForStops(Fixtures.read("sf511/tripupdates_trimmed.json"), setOf("15643")), view.times)
    }
}
