package doorboard.core.transit

import doorboard.core.Fixtures
import doorboard.core.bart.BartEtdParser
import doorboard.core.model.BartConfig
import doorboard.core.model.StopConfig
import doorboard.core.model.TimeSource
import doorboard.core.sf511.StopMonitoringParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CardBuildersTest {
    private val now = Instant.parse("2026-12-01T03:55:00Z")
    private val predictions = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json"))

    private fun stop(lines: List<String>) = StopConfig(
        id = "s1", agency = "SF", stopCode = "15643", title = "Market & 4th", subtitle = "Inbound", lines = lines, walkMinutes = 2,
    )

    @Test fun `groups by line in configured order with up to three arrivals`() {
        val card = StopCardBuilder.build(stop(listOf("F", "9")), predictions, fetchedAt = now, now = now)
        assertEquals("Market & 4th", card.title)
        assertEquals("Inbound", card.subtitle)
        assertEquals(2, card.walkMinutes)
        val lines = card.groups.single().lines
        assertEquals(listOf("F", "9"), lines.map { it.lineId })
        assertEquals("Fisherman's Wharf", lines[0].destination)
        assertEquals(3, lines[1].arrivals.size)
        assertTrue(lines.flatMap { it.arrivals }.all { it.source == TimeSource.LIVE })
    }

    @Test fun `cards keep every upcoming arrival so they can be expanded`() {
        val many = (1..6).map { i ->
            doorboard.core.sf511.StopPrediction("9", "SAN BRUNO", "IB", "Ferry Plaza", now.plusSeconds(i * 600L), TimeSource.LIVE, "Market St & 4th St")
        }
        val card = StopCardBuilder.build(stop(listOf("9")), many, fetchedAt = now, now = now)
        assertEquals(6, card.groups.single().lines.single().arrivals.size)
        val bart = BartCardBuilder.build(BartConfig("EMBR", "Embarcadero"), etd, fetchedAt = now, now = now)
        assertEquals(etd.estimates.size, bart.groups.flatMap { it.lines }.sumOf { it.arrivals.size })
    }

    @Test fun `an empty line filter shows every line, ordered by first arrival`() {
        val card = StopCardBuilder.build(stop(emptyList()), predictions, fetchedAt = now, now = now)
        assertEquals(listOf("9", "F", "FBUS"), card.groups.single().lines.map { it.lineId })
    }

    @Test fun `a configured line with nothing predicted still gets a row`() {
        val card = StopCardBuilder.build(stop(listOf("9", "38R")), predictions, fetchedAt = now, now = now)
        val missing = card.groups.single().lines.last()
        assertEquals("38R", missing.lineId)
        assertTrue(missing.arrivals.isEmpty())
    }

    @Test fun `no data yet shows a notice`() {
        val card = StopCardBuilder.build(stop(emptyList()), emptyList(), fetchedAt = null, now = now)
        assertEquals("No departures predicted", card.notice)
    }

    @Test fun `stale flag passes through`() {
        assertTrue(StopCardBuilder.build(stop(emptyList()), predictions, now, now, isStale = true).isStale)
    }

    private val etd = BartEtdParser.parse(Fixtures.read("bart/etd_embr.json"))

    @Test fun `BART card has North and South columns with colour per destination`() {
        val card = BartCardBuilder.build(BartConfig("EMBR", "Embarcadero", walkMinutes = 4), etd, fetchedAt = now, now = now)
        assertEquals("Embarcadero BART", card.title)
        assertEquals(listOf("North", "South"), card.groups.map { it.title })
        val south = card.groups[1].lines
        // Sorted by first departure: Daly City (Leaving) first.
        assertEquals("Daly City", south.first().destination)
        assertEquals("#0099cc", south.first().colorHex)
        assertEquals(now, south.first().arrivals.first().time)
        assertTrue(card.groups.flatMap { it.lines }.flatMap { it.arrivals }.all { it.source == TimeSource.LIVE })
        assertNull(card.notice)
    }

    @Test fun `trains of different lines to the same destination get separate rows`() {
        // SFO/Millbrae at Embarcadero: one Red train, then two Yellow trains.
        val south = BartCardBuilder.build(BartConfig("EMBR", "Embarcadero"), etd, now, now).groups[1].lines
        val millbrae = south.filter { it.destination == "SFO/Millbrae" }
        assertEquals(2, millbrae.size)
        val red = millbrae.single { it.colorHex == "#ff0000" }
        val yellow = millbrae.single { it.colorHex == "#ffff33" }
        assertEquals(listOf(now.plusSeconds(11 * 60)), red.arrivals.map { it.time })
        assertEquals(listOf(now.plusSeconds(24 * 60), now.plusSeconds(44 * 60)), yellow.arrivals.map { it.time })
        assertTrue(red.lineId != yellow.lineId)
    }

    @Test fun `BART with no trains says so`() {
        val empty = etd.copy(estimates = emptyList())
        assertEquals("No trains predicted", BartCardBuilder.build(BartConfig("EMBR", "Embarcadero"), empty, now, now).notice)
    }
}
