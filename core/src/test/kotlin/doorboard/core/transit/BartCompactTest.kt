package doorboard.core.transit

import doorboard.core.model.Arrival
import doorboard.core.model.DepartureGroup
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class BartCompactTest {
    private val now = Instant.parse("2026-12-01T18:30:00Z")
    private fun at(m: Long) = Arrival(now.plusSeconds(m * 60), TimeSource.LIVE)
    private fun line(dest: String, color: String, vararg minutes: Long) =
        LineDepartures("$dest:$color", "", dest, color, minutes.map { at(it) })

    private val yellow = "#ffff33"
    private val blue = "#0099cc"
    private val green = "#339933"

    @Test fun `merges a direction's trains, soonest first, up to six`() {
        val north = DepartureGroup("North", listOf(
            line("Antioch", yellow, 6, 22, 42),
            line("Berryessa", green, 2, 19, 39),
            line("Dublin/Pleasanton", blue, 11, 31),
        ))
        val c = BartCompact.layout(north, now)
        assertEquals(listOf(2L, 6L, 11L, 19L, 22L, 31L), c.departures.map { (it.time.epochSecond - now.epochSecond) / 60 })
        assertEquals(listOf(green, yellow, blue, green, yellow, blue), c.departures.map { it.colorHex })
    }

    @Test fun `legend lists the visible lines in order of first departure`() {
        val north = DepartureGroup("North", listOf(
            line("Antioch", yellow, 6), line("Berryessa", green, 2), line("Dublin/Pleasanton", blue, 50, 60, 70, 80, 90, 95, 99),
        ))
        val c = BartCompact.layout(north, now, max = 2)
        assertEquals(listOf("Berryessa", "Antioch"), c.legend.map { it.destination })
    }

    @Test fun `one colour to two destinations gets a striped pattern, assigned alphabetically`() {
        val north = DepartureGroup("North", listOf(
            line("Pittsburg/Bay Point", yellow, 3), line("Antioch", yellow, 9), line("Dublin/Pleasanton", blue, 5),
        ))
        val c = BartCompact.layout(north, now)
        val pattern = c.legend.associate { it.destination to it.pattern }
        assertEquals(0, pattern["Antioch"])
        assertEquals(1, pattern["Pittsburg/Bay Point"])
        assertEquals(0, pattern["Dublin/Pleasanton"])
        assertEquals(1, c.departures.first().pattern) // the Pittsburg train at 3 min
    }

    @Test fun `three destinations of one colour get three patterns`() {
        val g = DepartureGroup("South", listOf(line("C", yellow, 1), line("A", yellow, 2), line("B", yellow, 3)))
        assertEquals(mapOf("A" to 0, "B" to 1, "C" to 2), BartCompact.layout(g, now).legend.associate { it.destination to it.pattern })
    }

    @Test fun `trains that left over a minute ago are dropped`() {
        val g = DepartureGroup("South", listOf(line("Daly City", blue, -3, 4)))
        assertEquals(1, BartCompact.layout(g, now).departures.size)
    }

    @Test fun `colour comparison ignores case`() {
        val g = DepartureGroup("North", listOf(line("Antioch", "#FFFF33", 3), line("Pittsburg/Bay Point", "#ffff33", 5)))
        assertEquals(setOf(0, 1), BartCompact.layout(g, now).legend.map { it.pattern }.toSet())
    }
}
