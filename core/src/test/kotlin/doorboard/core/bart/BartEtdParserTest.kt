package doorboard.core.bart

import doorboard.core.Fixtures
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BartEtdParserTest {
    private val etd = BartEtdParser.parse(Fixtures.read("bart/etd_embr.json"))

    @Test fun `reads the station`() {
        assertEquals("Embarcadero", etd.stationName)
        assertEquals("EMBR", etd.stationAbbr)
    }

    @Test fun `flattens every estimate`() = assertEquals(16, etd.estimates.size)

    @Test fun `Leaving becomes zero minutes`() {
        val daly = etd.estimates.filter { it.destination == "Daly City" }
        assertEquals(listOf(0, 20, 35), daly.map { it.minutes })
    }

    @Test fun `keeps direction and per-train colour`() {
        val millbrae = etd.estimates.filter { it.abbreviation == "MLBR" }
        assertEquals(setOf("South"), millbrae.map { it.direction }.toSet())
        assertEquals(listOf("#ff0000", "#ffff33", "#ffff33"), millbrae.map { it.hexColor })
    }

    @Test fun `drops cancelled trains`() {
        val cancelled = Fixtures.read("bart/etd_embr.json").replaceFirst("\"cancelflag\":\"0\"", "\"cancelflag\":\"1\"")
        assertEquals(15, BartEtdParser.parse(cancelled).estimates.size)
    }

    @Test fun `no trains (station closed) gives no estimates`() {
        val closed = """{"root":{"date":"12/01/2026","time":"02:10:00 AM PST","station":[{"name":"Embarcadero","abbr":"EMBR"}],"message":""}}"""
        assertEquals(0, BartEtdParser.parse(closed).estimates.size)
    }

    @Test fun `garbage throws`() {
        assertThrows(ParseException::class.java) { BartEtdParser.parse("not json") }
    }
}
