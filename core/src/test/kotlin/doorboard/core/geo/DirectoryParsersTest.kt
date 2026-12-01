package doorboard.core.geo

import doorboard.core.Fixtures
import doorboard.core.sf511.StopMonitoringParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryParsersTest {
    @Test fun `operators keep monitored public agencies, sorted by name`() {
        val ops = OperatorsParser.parse(Fixtures.read("sf511/operators.json"))
        val ids = ops.map { it.id }
        assertTrue("SF" in ids && "AC" in ids && "BA" in ids)
        assertFalse(ids.any { it.startsWith("5") })
        assertFalse("RG" in ids)
        assertEquals(ops.sortedBy { it.name.lowercase() }, ops)
        assertEquals("AC Transit", ops.first { it.id == "AC" }.name)
    }

    @Test fun `bart stations`() {
        val stations = BartStationsParser.parse(Fixtures.read("bart/stns.json"))
        assertTrue(stations.size >= 48)
        assertEquals("Embarcadero", stations.first { it.abbr == "EMBR" }.name)
    }

    @Test fun `lines at a stop come from a live prediction call`() {
        val lookup = StopLookup.from(StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json")))
        assertEquals("Market St & 4th St", lookup.stopName)
        assertEquals(listOf("9", "F", "FBUS"), lookup.lines.map { it.lineRef })
        assertEquals("Fisherman's Wharf", lookup.lines.first { it.lineRef == "F" }.destination)
        assertEquals("SAN BRUNO", lookup.lines.first { it.lineRef == "9" }.routeName)
    }
}
