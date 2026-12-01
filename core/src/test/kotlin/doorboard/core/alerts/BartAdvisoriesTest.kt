package doorboard.core.alerts

import doorboard.core.Fixtures
import doorboard.core.model.BartConfig
import doorboard.core.model.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BartAdvisoriesTest {
    private val parsed = BartAdvisoryParser.parse(Fixtures.read("bart/bsa.json"))
    private val station = BartConfig("EMBR", "Embarcadero")

    @Test fun `parses the advisory`() {
        val a = parsed.single()
        assertEquals("560", a.id)
        assertEquals("BART", a.station)
        assertEquals("DELAY", a.type)
        assertTrue(a.description.startsWith("Expect 30-minute delays"))
    }

    @Test fun `a system-wide delay is an amber banner`() {
        val b = BartAdvisories.banners(parsed, station).single()
        assertEquals(Severity.ADVISORY, b.severity)
        assertTrue(b.title.startsWith("BART: Expect 30-minute delays"))
    }

    @Test fun `an emergency, or one naming your station, is red`() {
        val fire = BartAdvisory("1", "BART", "EMERGENCY", "Major delays systemwide due to a fire on the tracks near Civic Center.")
        assertEquals(Severity.WARNING, BartAdvisories.banners(listOf(fire), station).single().severity)
        val local = BartAdvisory("2", "EMBR", "DELAY", "Escalator work at Embarcadero.")
        assertEquals(Severity.WARNING, BartAdvisories.banners(listOf(local), station).single().severity)
    }

    @Test fun `no delays reported means nothing to show`() {
        val calm = """{"root":{"date":"12/01/2026","time":"09:00:00 AM PST","bsa":[{"station":"","description":{"#cdata-section":"No delays reported."}}],"message":""}}"""
        assertTrue(BartAdvisories.banners(BartAdvisoryParser.parse(calm), station).isEmpty())
    }

    @Test fun `no BART station configured means no BART banners`() {
        assertTrue(BartAdvisories.banners(parsed, null).isEmpty())
    }
}
