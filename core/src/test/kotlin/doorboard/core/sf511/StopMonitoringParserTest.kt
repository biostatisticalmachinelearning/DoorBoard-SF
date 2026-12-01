package doorboard.core.sf511

import doorboard.core.Fixtures
import doorboard.core.model.TimeSource
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class StopMonitoringParserTest {
    @Test fun `parses a real Muni response`() {
        val p = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json"))
        assertEquals(7, p.size)
        val first = p.first()
        assertEquals("9", first.lineRef)
        assertEquals("SAN BRUNO", first.routeName)
        assertEquals("IB", first.directionRef)
        assertEquals("Ferry Plaza", first.destination)
        assertEquals(Instant.parse("2026-12-01T04:01:42Z"), first.arrival)
        assertEquals(TimeSource.LIVE, first.source)
        assertEquals("Market St & 4th St", first.stopName)
    }

    @Test fun `badge uses LineRef, not the route name`() {
        val lines = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json")).map { it.lineRef }.toSet()
        assertEquals(setOf("9", "F", "FBUS"), lines)
    }

    @Test fun `normalises backtick apostrophes in destinations`() {
        val f = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json")).first { it.lineRef == "F" }
        assertEquals("Fisherman's Wharf", f.destination)
    }

    @Test fun `handles BOM, delivery as an array and a scheduled-only trip`() {
        val p = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_variant_bom_array_scheduled.json"))
        assertEquals(7, p.size)
        val scheduled = p.first()
        assertEquals(TimeSource.SCHEDULED, scheduled.source)
        // Falls back to AimedArrivalTime when ExpectedArrivalTime is null.
        assertEquals(Instant.parse("2026-12-01T04:05:00Z"), scheduled.arrival)
        assertTrue(p.drop(1).all { it.source == TimeSource.LIVE })
    }

    @Test fun `parses Metro lines`() {
        val p = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_embarcadero_metro.json"))
        assertEquals(15, p.size)
        assertEquals(setOf("J", "K", "L", "M", "N"), p.map { it.lineRef }.toSet())
    }

    @Test fun `empty stop gives an empty list`() {
        assertEquals(emptyList<StopPrediction>(), StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_empty.json")))
    }

    @Test fun `garbage throws a parse exception`() {
        assertThrows(ParseException::class.java) { StopMonitoringParser.parse("<html>Service Unavailable</html>") }
        assertThrows(ParseException::class.java) { StopMonitoringParser.parse("{\"unexpected\":true}") }
    }
}
