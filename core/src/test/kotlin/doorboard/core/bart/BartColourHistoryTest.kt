package doorboard.core.bart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class BartColourHistoryTest {
    private val t0 = Instant.parse("2026-12-01T20:00:00Z")
    private fun est(abbr: String, dir: String, min: Int, hex: String?) = BartEstimate(abbr, abbr, dir, min, hex, platform = null, cars = 10)
    private fun etd(vararg e: BartEstimate) = BartEtd("Embarcadero", "EMBR", e.toList())

    @Test fun `the same train seen on several refreshes is recorded once`() {
        var h = BartColourHistory()
        // A red train 10, 9, 8 minutes away on three refreshes a minute apart (and a minute late once).
        h = h.observe("EMBR", etd(est("RICH", "North", 10, "#ff0000")), t0)
        h = h.observe("EMBR", etd(est("RICH", "North", 9, "#ff0000")), t0.plusSeconds(60))
        h = h.observe("EMBR", etd(est("RICH", "North", 9, "#ff0000")), t0.plusSeconds(120))
        assertEquals(1, h.trains("EMBR", "North", "RICH").size)
        // The next red train, 15 minutes later, is a new one.
        h = h.observe("EMBR", etd(est("RICH", "North", 23, "#ff0000")), t0.plusSeconds(120))
        assertEquals(2, h.trains("EMBR", "North", "RICH").size)
    }

    @Test fun `keeps the last 12 trains per destination and never records white ones`() {
        var h = BartColourHistory()
        repeat(15) { i -> h = h.observe("EMBR", etd(est("PITT", "North", 0, if (i < 3) "#ff0000" else "#ffff33")), t0.plusSeconds(i * 900L)) }
        h = h.observe("EMBR", etd(est("PITT", "North", 5, "#ffffff")), t0.plusSeconds(20_000))
        val trains = h.trains("EMBR", "North", "PITT")
        assertEquals(12, trains.size)
        assertEquals(setOf("#ffff33"), trains.map { it.hex }.toSet()) // the 3 oldest (red) dropped out
        assertEquals("#ffff33", h.usualColour("EMBR", "North", "PITT"))
    }

    @Test fun `usual colour is the most common, ties going to the most recent, unknown is null`() {
        var h = BartColourHistory()
        listOf("#ff0000", "#ffff33", "#ff0000", "#ffff33").forEachIndexed { i, c ->
            h = h.observe("EMBR", etd(est("MLBR", "South", 0, c)), t0.plusSeconds(i * 900L))
        }
        assertEquals("#ffff33", h.usualColour("EMBR", "South", "MLBR"))
        h = h.observe("EMBR", etd(est("MLBR", "South", 0, "#ff0000")), t0.plusSeconds(5 * 900L))
        assertEquals("#ff0000", h.usualColour("EMBR", "South", "MLBR"))
        assertNull(h.usualColour("EMBR", "North", "MLBR"))
        assertNull(h.usualColour("MONT", "South", "MLBR")) // per station
    }

    @Test fun `survives a save and load`() {
        val h = BartColourHistory().observe("EMBR", etd(est("RICH", "North", 3, "#ff0000")), t0)
        assertEquals(h, BartColourHistory.decode(h.encode()))
        assertEquals(BartColourHistory(), BartColourHistory.decode("not json"))
    }
}
