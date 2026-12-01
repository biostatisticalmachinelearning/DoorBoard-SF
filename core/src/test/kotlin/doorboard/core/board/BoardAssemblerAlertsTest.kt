package doorboard.core.board

import doorboard.core.Fixtures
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

class BoardAssemblerAlertsTest {
    private val now = Instant.ofEpochSecond(1796097301) // when the fixture alerts were current
    private val zone = ZoneId.of("America/Los_Angeles")
    private val alerts = TransitAlertsParser.parse(Fixtures.read("sf511/servicealerts_sf.json"))
    private val advisories = BartAdvisoryParser.parse(Fixtures.read("bart/bsa.json"))
    private val settings = Settings(
        sf511Key = "k",
        stops = listOf(StopConfig("s", "SF", "13706", "Somewhere", lines = listOf("29"))),
        bart = BartConfig("EMBR", "Embarcadero"),
        location = WeatherLocation(37.79, -122.40, "Downtown"),
        setupComplete = true,
    )
    private val inputs = BoardInputs(
        emptyMap(), null, 0,
        transitAlerts = mapOf("SF" to Fetched(alerts, now, FetchStatus.FRESH)),
        bartAdvisories = Fetched(advisories, now, FetchStatus.FRESH),
    )

    @Test fun `alerts for your stops and BART become banners`() {
        val banners = BoardAssembler.assemble(settings, inputs, now, zone).banners
        val red = banners.first { it.severity == Severity.WARNING }
        assertEquals("29", red.badge)
        assertTrue(banners.any { it.title.startsWith("BART") })
    }

    @Test fun `the transit alerts switch turns them all off`() {
        val banners = BoardAssembler.assemble(settings.copy(transitAlerts = false), inputs, now, zone).banners
        assertTrue(banners.none { it.badge == "29" || it.title.startsWith("BART") })
    }

    @Test fun `without a BART station there are no BART advisories`() {
        val banners = BoardAssembler.assemble(settings.copy(bart = null), inputs, now, zone).banners
        assertTrue(banners.none { it.title.startsWith("BART") })
    }
}
