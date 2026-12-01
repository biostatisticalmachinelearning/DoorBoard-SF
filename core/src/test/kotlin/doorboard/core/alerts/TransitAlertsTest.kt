package doorboard.core.alerts

import doorboard.core.Fixtures
import doorboard.core.model.Severity
import doorboard.core.model.StopConfig
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TransitAlertsTest {
    private val alerts = TransitAlertsParser.parse(Fixtures.read("sf511/servicealerts_sf.json"))
    /** The feed's own timestamp, when every fixture alert was current. */
    private val now = Instant.ofEpochSecond(1796097301)

    private fun stop(code: String, lines: List<String> = emptyList(), agency: String = "SF") =
        StopConfig(id = "s-$code", agency = agency, stopCode = code, title = "Stop $code", lines = lines)

    @Test fun `parses every alert with entities and periods`() {
        assertEquals(15, alerts.size)
        val first = alerts.first()
        assertEquals("1206827926", first.id)
        assertTrue(first.header.startsWith("Inbound Powell-Hyde Cable Car"))
        assertTrue(first.description.startsWith("SF Muni reports"))
        // An empty RouteId means "no route".
        assertEquals(listOf(InformedEntity("SF", null, null), InformedEntity("SF", null, "16927")), first.entities)
        assertEquals(Instant.ofEpochSecond(1796094180), first.periods.single().start)
        assertEquals(InformedEntity("SF", "29", "13706"), alerts[1].entities.single())
    }

    @Test fun `garbage throws`() {
        assertThrows(ParseException::class.java) { TransitAlertsParser.parse("<html/>") }
    }

    @Test fun `an alert naming your stop is a red banner with the route badge`() {
        val b = AlertMatcher.banners(alerts, listOf(stop("13706", listOf("29"))), now).single()
        assertEquals(Severity.WARNING, b.severity)
        assertEquals("29", b.badge)
        assertEquals("29 STOP TEMP. MOVED Board at Bowley and Lincoln", b.title)
    }

    @Test fun `a stop listed under a route alert matches even when you track all lines`() {
        val b = AlertMatcher.banners(alerts, listOf(stop("16063")), now).single()
        assertEquals("PH", b.badge)
        assertTrue(b.title.startsWith("Use bus shuttles"))
    }

    private fun routeAlert(route: String, agency: String = "SF") = TransitAlert(
        id = "r", header = "14 Mission detour via 11th St", description = "Detour between Market and Howard.",
        periods = emptyList(), entities = listOf(InformedEntity(agency, route, null)),
    )

    @Test fun `a route-wide alert matches stops that list that line`() {
        assertEquals(1, AlertMatcher.banners(listOf(routeAlert("14")), listOf(stop("1", listOf("14", "49"))), now).size)
        assertTrue(AlertMatcher.banners(listOf(routeAlert("14")), listOf(stop("1", listOf("49"))), now).isEmpty())
        assertTrue(AlertMatcher.banners(listOf(routeAlert("14", agency = "AC")), listOf(stop("1", listOf("14"))), now).isEmpty())
    }

    @Test fun `route-wide alerts are skipped for stops showing all lines (we don't know which lines)`() {
        assertTrue(AlertMatcher.banners(listOf(routeAlert("14")), listOf(stop("1")), now).isEmpty())
    }

    @Test fun `agency-wide notices never match`() {
        val wide = alerts.single { it.id == "SF_16957" }
        assertTrue(AlertMatcher.banners(listOf(wide), listOf(stop("1", listOf("14"))), now).isEmpty())
    }

    @Test fun `only active alerts show`() {
        val a = alerts.single { it.id == "SF_16902" }
        val stop = listOf(stop("13706"))
        assertTrue(AlertMatcher.banners(listOf(a), stop, a.periods.single().end!!.plusSeconds(1)).isEmpty())
        assertTrue(AlertMatcher.banners(listOf(a), stop, a.periods.single().start!!.minusSeconds(1)).isEmpty())
    }

    @Test fun `one alert affecting two of your stops shows once`() {
        val shuttle = alerts.single { it.id == "SF_16956" }
        val stops = listOf(stop("16063"), stop("16068"))
        assertEquals(1, AlertMatcher.banners(listOf(shuttle), stops, now).size)
    }

    @Test fun `quiet stop, no banners`() {
        assertTrue(AlertMatcher.banners(alerts, listOf(stop("99999", listOf("14"))), now).isEmpty())
        assertNull(AlertMatcher.banners(alerts, emptyList(), now).firstOrNull())
    }
}
