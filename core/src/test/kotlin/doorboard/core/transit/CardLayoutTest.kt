package doorboard.core.transit

import doorboard.core.model.DepartureGroup
import doorboard.core.model.LineDepartures
import doorboard.core.model.TransitCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardLayoutTest {
    private fun line(id: String) = LineDepartures(id, id, "Somewhere", arrivals = emptyList())
    private fun stop(id: String, title: String, subtitle: String?, walk: Int = 2, notice: String? = null) =
        TransitCard(id, title, subtitle, walk, listOf(DepartureGroup(null, listOf(line(id)))), notice = notice)

    @Test fun `adjacent stops with the same title merge into one two-column card`() {
        val merged = CardLayout.mergeSameTitle(listOf(stop("a", "Main & 3rd", "Northbound"), stop("b", "Main & 3rd", "Southbound")))
        assertEquals(1, merged.size)
        val card = merged.single()
        assertEquals("Main & 3rd", card.title)
        assertNull(card.subtitle)
        assertEquals(listOf("Northbound", "Southbound"), card.groups.map { it.title })
        assertEquals(listOf("a", "b"), card.groups.map { it.lines.single().lineId })
        assertEquals("a+b", card.id)
    }

    @Test fun `different titles stay separate`() {
        val cards = listOf(stop("a", "Main & 3rd", "N"), stop("b", "Oak & Main", "Inbound"))
        assertEquals(cards, CardLayout.mergeSameTitle(cards))
    }

    @Test fun `only pairs merge, never three or more`() {
        val cards = listOf(stop("a", "X", "1"), stop("b", "X", "2"), stop("c", "X", "3"))
        val merged = CardLayout.mergeSameTitle(cards)
        assertEquals(listOf("a+b", "c"), merged.map { it.id })
    }

    @Test fun `stops with different walk times stay separate`() {
        val cards = listOf(stop("a", "X", "1", walk = 2), stop("b", "X", "2", walk = 5))
        assertEquals(2, CardLayout.mergeSameTitle(cards).size)
    }

    @Test fun `cards that already have columns are not merged`() {
        val bart = TransitCard("bart", "X", null, 2, listOf(DepartureGroup("North", emptyList()), DepartureGroup("South", emptyList())))
        val cards = listOf(stop("a", "X", "1"), bart)
        assertEquals(cards, CardLayout.mergeSameTitle(cards))
    }

    @Test fun `advisories from both directions are combined, without duplicates`() {
        val shared = doorboard.core.model.Banner(doorboard.core.model.Severity.WARNING, "14 detour", badge = "14")
        val onlyB = doorboard.core.model.Banner(doorboard.core.model.Severity.WARNING, "49 stop moved", badge = "49")
        val merged = CardLayout.mergeSameTitle(listOf(stop("a", "X", "N").copy(alerts = listOf(shared)), stop("b", "X", "S").copy(alerts = listOf(shared, onlyB))))
        assertEquals(listOf(shared, onlyB), merged.single().alerts)
    }

    @Test fun `notices from both stops are kept`() {
        val merged = CardLayout.mergeSameTitle(listOf(stop("a", "X", "N", notice = "Stale"), stop("b", "X", "S", notice = null)))
        assertEquals("Stale", merged.single().notice)
    }
}
