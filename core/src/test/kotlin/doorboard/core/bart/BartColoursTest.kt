package doorboard.core.bart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BartColoursTest {
    private fun est(dest: String, abbr: String, dir: String, min: Int, hex: String?) =
        BartEstimate(dest, abbr, dir, min, hex, platform = null, cars = 10)

    @Test fun `a white train takes the colour of other trains to the same destination and direction`() {
        val resolved = BartColours.resolve(
            listOf(
                est("Richmond", "RICH", "North", 7, "#ffffff"),
                est("Richmond", "RICH", "North", 11, "#ff0000"),
                est("Richmond", "RICH", "North", 28, "#ff0000"),
                est("Pittsburg/Bay Point", "PITT", "North", 5, "#FFFFFF"),
                est("Pittsburg/Bay Point", "PITT", "North", 20, "#ffff33"),
            ),
        )
        assertEquals(listOf("#ff0000", "#ff0000", "#ff0000", "#ffff33", "#ffff33"), resolved.map { it.hexColor })
    }

    @Test fun `with nothing to copy from, a white train has no colour (drawn grey), not white`() {
        val resolved = BartColours.resolve(listOf(est("Richmond", "RICH", "North", 7, "#ffffff"), est("Richmond", "RICH", "South", 9, "#ff0000")))
        assertNull(resolved[0].hexColor)
        assertEquals("#ff0000", resolved[1].hexColor) // other direction is not used
    }

    @Test fun `the most common colour wins when a destination has two lines`() {
        val resolved = BartColours.resolve(
            listOf(
                est("SFO/Millbrae", "MLBR", "South", 3, "#ffffff"),
                est("SFO/Millbrae", "MLBR", "South", 5, "#ff0000"),
                est("SFO/Millbrae", "MLBR", "South", 9, "#ffff33"),
                est("SFO/Millbrae", "MLBR", "South", 25, "#ff0000"),
            ),
        )
        assertEquals("#ff0000", resolved[0].hexColor)
    }

    @Test fun `the recorded history wins, even when the white train is the only one listed`() {
        val resolved = BartColours.resolve(listOf(est("Richmond", "RICH", "North", 7, "#ffffff"))) { dir, abbr ->
            if (dir == "North" && abbr == "RICH") "#ff0000" else null
        }
        assertEquals("#ff0000", resolved.single().hexColor)
    }

    @Test fun `ordinary colours are untouched`() {
        val trains = listOf(est("Antioch", "ANTC", "North", 13, "#ffff33"), est("Daly City", "DALY", "South", 2, "#339933"))
        assertEquals(trains, BartColours.resolve(trains))
    }
}
