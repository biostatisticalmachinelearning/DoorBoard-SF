package doorboard.core.board

import doorboard.core.Fixtures
import doorboard.core.bart.BartEtdParser
import doorboard.core.model.BartConfig
import doorboard.core.model.Severity
import doorboard.core.model.StopConfig
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.sf511.StopMonitoringParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class BoardAssemblerTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = Instant.parse("2026-12-01T03:56:00Z")
    private val preds = StopMonitoringParser.parse(Fixtures.read("sf511/stopmonitoring_market_4th.json"))
    private val etd = BartEtdParser.parse(Fixtures.read("bart/etd_embr.json"))
    private val settings = Settings(
        sf511Key = "k",
        stops = listOf(
            StopConfig("a", "SF", "15643", "Market & 4th", "Inbound", listOf("9", "F"), 2),
            StopConfig("b", "SF", "99999", "Elsewhere", "", emptyList(), 0),
        ),
        bart = BartConfig("EMBR", "Embarcadero", 4),
        setupComplete = true,
    )

    private fun fresh(at: Instant = now) = Fetched(preds, at, FetchStatus.FRESH)

    @Test fun `cards follow the configured order, BART last`() {
        val b = BoardAssembler.assemble(located, BoardInputs(mapOf("a" to fresh(), "b" to fresh()), Fetched(etd, now, FetchStatus.FRESH), 7), now, zone)
        assertEquals(listOf("a", "b", "bart-EMBR"), b.transit.map { it.id })
        assertFalse(b.isDemo)
        assertEquals(7, b.footer.quotaUsed)
        assertTrue(b.banners.isEmpty())
    }

    @Test fun `stops not loaded yet say Loading`() {
        val b = BoardAssembler.assemble(settings, BoardInputs(emptyMap(), null, 0), now, zone)
        assertEquals("Loading…", b.transit.first().notice)
        assertEquals("Loading…", b.transit.last().notice)
        assertNull(b.footer.updatedAt)
    }

    @Test fun `data older than three minutes is stale and turns the footer red`() {
        val old = now.minus(Duration.ofMinutes(4))
        val b = BoardAssembler.assemble(settings, BoardInputs(mapOf("a" to fresh(old), "b" to fresh()), null, 0), now, zone)
        assertTrue(b.transit.first().isStale)
        assertFalse(b.transit[1].isStale)
        assertTrue(b.footer.isStale)
        assertEquals(old, b.footer.updatedAt)
    }

    @Test fun `missing key is a notice behind each 511 card's icon, not a banner`() {
        val b = BoardAssembler.assemble(located, BoardInputs(mapOf("a" to Fetched(null, null, FetchStatus.NO_KEY)), null, 0), now, zone)
        assertTrue(b.banners.isEmpty())
        val notice = b.transit.first { it.id == "a" }.alerts.single()
        assertEquals(Severity.INFO, notice.severity)
        assertTrue(notice.title.contains("511 key"))
    }

    @Test fun `rejected key is a notice behind the card's icon`() {
        val b = BoardAssembler.assemble(located, BoardInputs(mapOf("a" to Fetched(null, null, FetchStatus.FAILED, httpCode = 401)), null, 0), now, zone)
        assertTrue(b.banners.isEmpty())
        assertTrue(b.transit.first { it.id == "a" }.alerts.single().title.contains("rejected"))
    }

    @Test fun `quota limited puts a notice behind the card's icon, not a banner`() {
        val r = Fetched(preds, now.minusSeconds(120), FetchStatus.QUOTA_LIMITED, retryIn = Duration.ofMinutes(7))
        val b = BoardAssembler.assemble(located, BoardInputs(mapOf("a" to r, "b" to r), Fetched(etd, now, FetchStatus.FRESH), 55), now, zone)
        assertTrue(b.banners.none { it.title.contains("update") })
        val notice = b.transit.first { it.id == "a" }.alerts.single()
        assertEquals(Severity.INFO, notice.severity)
        assertEquals("Next update in 7 min", notice.title)
        // Same text on every limited card, so a merged corner card shows it once.
        assertEquals(notice, b.transit.first { it.id == "b" }.alerts.single())
        // BART has no 511 limit.
        assertTrue(b.transit.first { it.id == "bart-EMBR" }.alerts.none { it.severity == Severity.INFO })
    }

    @Test fun `the quota notice comes before service advisories on a card`() {
        val r = Fetched(preds, now.minusSeconds(120), FetchStatus.QUOTA_LIMITED, retryIn = Duration.ofMinutes(3))
        val b = BoardAssembler.assemble(located, BoardInputs(mapOf("a" to r), null, 55), now, zone)
        assertEquals(Severity.INFO, b.transit.first { it.id == "a" }.alerts.first().severity)
    }

    @Test fun `pinned note appears as an info banner`() {
        val b = BoardAssembler.assemble(located.copy(pinnedNote = "  Return library books "), BoardInputs(emptyMap(), null, 0), now, zone)
        assertEquals("Return library books", b.banners.single().title)
    }

    private val forecast = doorboard.core.weather.OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast.json"), doorboard.core.model.UnitSystem.IMPERIAL)
    private val located = settings.copy(location = doorboard.core.settings.WeatherLocation(37.79, -122.40, "Downtown"))

    @Test fun `the rain nowcast goes behind the weather card's icon, not a banner`() {
        val b = BoardAssembler.assemble(located, BoardInputs(emptyMap(), null, 0, weather = Fetched(forecast, now, FetchStatus.FRESH)), now, zone)
        assertTrue(b.banners.isEmpty())
        // The fixture has rain in the current quarter-hour and none after.
        assertEquals("Rain stopping in ~5 min", b.weather!!.alerts.single().title)
    }

    @Test fun `no location asks for one`() {
        val b = BoardAssembler.assemble(settings, BoardInputs(emptyMap(), null, 0), now, zone)
        assertTrue(b.banners.any { it.title.contains("weather location") })
        assertNull(b.weather)
    }

    @Test fun `the compact BART setting reaches the BART card only`() {
        val b = BoardAssembler.assemble(located.copy(compactBart = true), BoardInputs(emptyMap(), Fetched(etd, now, FetchStatus.FRESH), 0), now, zone)
        assertTrue(b.transit.single { it.id.startsWith("bart") }.compactBart)
        assertTrue(b.transit.filterNot { it.id.startsWith("bart") }.none { it.compactBart })
    }

    @Test fun `no BART configured means no BART card`() {
        val b = BoardAssembler.assemble(settings.copy(bart = null), BoardInputs(emptyMap(), null, 0), now, zone)
        assertTrue(b.transit.none { it.id.startsWith("bart") })
    }
}
