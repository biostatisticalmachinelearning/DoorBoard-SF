package doorboard.core.alerts

import doorboard.core.Fixtures
import doorboard.core.model.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WeatherAlertsTest {
    private val now = Instant.parse("2026-12-01T04:00:00Z")

    @Test fun `parses a real NWS alert`() {
        val a = NwsAlertsParser.parse(Fixtures.read("nws/alerts_point.json")).single()
        assertEquals("Beach Hazards Statement", a.event)
        assertEquals("Moderate", a.severity)
        assertEquals(Instant.parse("2026-12-03T05:00:00Z"), a.ends)
        assertTrue(a.description.startsWith("* WHAT...An increased risk for sneaker waves"))
    }

    @Test fun `NWS hard line breaks are joined within paragraphs`() {
        val a = NwsAlertsParser.parse(Fixtures.read("nws/alerts_point.json")).single()
        assertTrue(a.description.contains("sneaker waves and strong rip currents with breaking waves"))
        assertTrue(a.description.contains("\n\n* WHERE"))
    }

    @Test fun `a combined bulletin keeps only each alert's own parts`() {
        val alerts = NwsAlertsParser.parse(Fixtures.read("nws/alerts_combined.json"))
        val flood = alerts.single { it.event == "Coastal Flood Advisory" }.description
        val beach = alerts.single { it.event == "Beach Hazards Statement" }.description
        assertTrue(flood, flood.startsWith("* WHAT...Up to 1.2 ft of inundation"))
        assertTrue(flood, !flood.contains("sneaker waves") && !flood.contains("For the "))
        assertTrue(flood, flood.contains("* WHEN...From 3 AM Tuesday"))
        assertTrue(beach, beach.startsWith("* WHAT...An increased risk for sneaker waves"))
        assertTrue(beach, !beach.contains("inundation") && !beach.contains("For the "))
        assertTrue(beach, beach.contains("* WHEN...Through Wednesday evening"))
        // Sections that apply to both stay in both.
        assertTrue(flood.contains("* WHERE...San Francisco") && beach.contains("* WHERE...San Francisco"))
    }

    @Test fun `text without per-alert parts is unchanged`() {
        val text = "* WHAT...Southwest winds 20 to 30 mph.\n\n* WHERE...San Francisco."
        assertEquals(text, NwsAlertsParser.focusOn(text, "Wind Advisory"))
    }

    private fun alert(event: String, severity: String, ends: String = "2026-12-01T10:00:00Z", status: String = "Actual") =
        NwsAlert("id-$event", event, severity, "Immediate", "$event in effect", "Details.", "Move to high ground.", Instant.parse("2026-12-01T03:00:00Z"), Instant.parse(ends), status)

    @Test fun `severe and extreme alerts are banners, and every alert is behind the weather icon`() {
        val split = NwsAlerts.split(listOf(alert("Tsunami Warning", "Extreme"), alert("Red Flag Warning", "Severe"), alert("Wind Advisory", "Moderate"), alert("Frost Advisory", "Minor")), now)
        assertEquals(listOf("Tsunami Warning", "Red Flag Warning"), split.banners.map { it.title })
        assertTrue(split.banners.all { it.severity == Severity.WARNING })
        // The weather card lists every alert, the serious ones first (they're banners too).
        assertEquals(listOf("Tsunami Warning", "Red Flag Warning", "Wind Advisory", "Frost Advisory"), split.cardItems.map { it.title })
        assertEquals(listOf(Severity.WARNING, Severity.WARNING, Severity.ADVISORY, Severity.ADVISORY), split.cardItems.map { it.severity })
    }

    @Test fun `a banner opens the same full text as the weather card - description then instruction`() {
        val split = NwsAlerts.split(listOf(alert("Tsunami Warning", "Extreme")), now)
        val b = split.banners.single()
        assertEquals("Details.\n\nMove to high ground.", b.detail)
        assertEquals(split.cardItems.single().detail, b.detail)
    }

    @Test fun `expired alerts and test messages are dropped`() {
        val split = NwsAlerts.split(listOf(alert("Tsunami Warning", "Extreme", ends = "2026-12-01T03:30:00Z"), alert("Tornado Warning", "Extreme", status = "Test")), now)
        assertTrue(split.banners.isEmpty() && split.cardItems.isEmpty())
    }

    @Test fun `parses air quality`() {
        val aq = AirQualityParser.parse(Fixtures.read("openmeteo/airquality.json"))
        assertEquals(40, aq.usAqi)
    }

    @Test fun `air quality banner at the threshold, with the EPA category`() {
        assertNull(AirQuality(99, null).banner(100))
        val b = AirQuality(152, null).banner(100)!!
        assertEquals(Severity.ADVISORY, b.severity)
        assertEquals("Air quality: AQI 152, unhealthy", b.title)
        assertEquals("Air quality: AQI 105, unhealthy for sensitive groups", AirQuality(105, null).banner(100)!!.title)
        assertEquals("Air quality: AQI 230, very unhealthy", AirQuality(230, null).banner(100)!!.title)
        assertNull(AirQuality(null, null).banner(100))
    }
}
