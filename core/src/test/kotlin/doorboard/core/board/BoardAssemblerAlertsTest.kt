package doorboard.core.board

import doorboard.core.Fixtures
import doorboard.core.alerts.BartAdvisory
import doorboard.core.alerts.BartAdvisoryParser
import doorboard.core.alerts.TransitAlertsParser
import doorboard.core.model.BartConfig
import doorboard.core.model.Severity
import doorboard.core.model.StopConfig
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.settings.WeatherLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** Service advisories live on their cards (a red ⓘ), not in the banner stack. */
class BoardAssemblerAlertsTest {
    private val now = Instant.ofEpochSecond(1796097301) // when the fixture alerts were current
    private val zone = ZoneId.of("America/Los_Angeles")
    private val alerts = TransitAlertsParser.parse(Fixtures.read("sf511/servicealerts_sf.json"))
    private val advisories = BartAdvisoryParser.parse(Fixtures.read("bart/bsa.json"))
    private val settings = Settings(
        sf511Key = "k",
        stops = listOf(
            StopConfig("hit", "SF", "13706", "Somewhere", lines = listOf("29")),
            StopConfig("quiet", "SF", "99999", "Elsewhere", lines = listOf("99")),
        ),
        bart = BartConfig("EMBR", "Embarcadero"),
        location = WeatherLocation(37.79, -122.40, "Downtown"),
        setupComplete = true,
    )
    private val inputs = BoardInputs(
        emptyMap(), null, 0,
        transitAlerts = mapOf("SF" to Fetched(alerts, now, FetchStatus.FRESH)),
        bartAdvisories = Fetched(advisories, now, FetchStatus.FRESH),
    )
    private val board = BoardAssembler.assemble(settings, inputs, now, zone)
    private fun card(id: String) = board.transit.first { it.id == id }

    @Test fun `an alert for your stop goes on that card, most pertinent first, agency-wide after`() {
        val a = card("hit").alerts
        assertEquals("29", a.first().badge)
        assertEquals(Severity.WARNING, a.first().severity)
        assertEquals("For weather-related service impacts, visit: SFMTA.com/Weather", a.last().title)
    }

    @Test fun `a stop with no pertinent alert shows no icon, even with agency-wide notices`() {
        assertTrue(card("quiet").alerts.isEmpty())
    }

    @Test fun `BART advisories go on the BART card`() {
        val a = card("bart-EMBR").alerts
        assertEquals(advisories.size, a.size)
        assertTrue(a.all { it.title.isNotBlank() })
    }

    @Test fun `transit advisories are no longer banners`() {
        assertTrue(board.banners.none { it.badge == "29" || it.title.contains("BART") })
    }

    @Test fun `the transit alerts switch removes every icon`() {
        val off = BoardAssembler.assemble(settings.copy(transitAlerts = false), inputs, now, zone)
        assertTrue(off.transit.all { it.alerts.isEmpty() })
    }

    @Test fun `BART emergencies and your-station advisories are listed first`() {
        val list = listOf(
            BartAdvisory("1", "BART", "DELAY", "Nightly delays."),
            BartAdvisory("2", "EMBR", "DELAY", "Escalator out at your station."),
        )
        val b = BoardAssembler.assemble(settings, inputs.copy(bartAdvisories = Fetched(list, now, FetchStatus.FRESH)), now, zone)
        assertEquals("Escalator out at your station.", b.transit.first { it.id == "bart-EMBR" }.alerts.first().title)
    }
}
