package doorboard.core.board

import doorboard.core.Fixtures
import doorboard.core.alerts.AirQuality
import doorboard.core.alerts.NwsAlert
import doorboard.core.model.Severity
import doorboard.core.model.UnitSystem
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.settings.WeatherLocation
import doorboard.core.weather.OpenMeteoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BoardAssemblerWeatherAlertsTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = Instant.parse("2026-12-01T04:00:00Z")
    private val forecast = OpenMeteoParser.parse(Fixtures.read("openmeteo/forecast.json"), UnitSystem.IMPERIAL)
    private val settings = Settings(location = WeatherLocation(37.79, -122.40, "Downtown"), setupComplete = true)
    private fun nws(event: String, severity: String) =
        NwsAlert(event, event, severity, "Immediate", event, "Details.", "Act now.", now.minusSeconds(600), now.plusSeconds(3600), "Actual")
    private fun inputs(alerts: List<NwsAlert>, aqi: Int? = 40) = BoardInputs(
        emptyMap(), null, 0,
        weather = Fetched(forecast, now, FetchStatus.FRESH),
        nwsAlerts = Fetched(alerts, now, FetchStatus.FRESH),
        airQuality = Fetched(AirQuality(aqi, null), now, FetchStatus.FRESH),
    )

    @Test fun `an extreme NWS alert is a red banner`() {
        val b = BoardAssembler.assemble(settings, inputs(listOf(nws("Tsunami Warning", "Extreme"))), now, zone)
        assertEquals("Tsunami Warning", b.banners.single { it.severity == Severity.WARNING }.title)
    }

    @Test fun `a moderate NWS alert goes behind the weather icon, before the nowcast`() {
        val b = BoardAssembler.assemble(settings, inputs(listOf(nws("Wind Advisory", "Moderate"))), now, zone)
        assertTrue(b.banners.isEmpty())
        assertEquals("Wind Advisory", b.weather!!.alerts.first().title)
    }

    @Test fun `the weather alerts switch turns NWS off`() {
        val b = BoardAssembler.assemble(settings.copy(weatherAlerts = false), inputs(listOf(nws("Tsunami Warning", "Extreme"), nws("Wind Advisory", "Moderate"))), now, zone)
        assertTrue(b.banners.isEmpty())
        assertTrue(b.weather!!.alerts.none { it.title == "Wind Advisory" })
    }

    @Test fun `bad air is an amber banner at the threshold`() {
        val b = BoardAssembler.assemble(settings, inputs(emptyList(), aqi = 120), now, zone)
        assertEquals(Severity.ADVISORY, b.banners.single().severity)
        assertTrue(b.banners.single().title.startsWith("Air quality: AQI 120"))
        assertTrue(BoardAssembler.assemble(settings, inputs(emptyList(), aqi = 40), now, zone).banners.isEmpty())
    }
}
