package doorboard.core.board

import doorboard.core.model.StopConfig
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.settings.WeatherLocation
import doorboard.core.sf511.StopPrediction
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursLearner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class BoardAssemblerHoursTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 11, 30, h, m).atZone(zone).toInstant()

    @Test fun `after the last bus the deep feed confirmed, an empty line shows no more tonight`() {
        val key = ServiceHours.key("SF", "40001", "12")
        val hours = ServiceHours()
            // 21:30: the deep feed shows the 12 at 21:41 and 22:11, then nothing although it reaches 23:50.
            .let { ServiceHoursLearner.observeDeep(it, key, listOf(at(21, 41), at(22, 11)), at(23, 50), at(21, 30), zone) }
            .let { ServiceHoursLearner.observe(it, key, emptyList(), at(22, 20), zone) }
        val settings = Settings(
            sf511Key = "k",
            stops = listOf(StopConfig("s", "SF", "40001", "Oak St", lines = listOf("12"))),
            location = WeatherLocation(37.79, -122.40, "SF"),
            setupComplete = true,
        )
        val inputs = BoardInputs(mapOf("s" to Fetched(emptyList<StopPrediction>(), at(22, 20), FetchStatus.FRESH)), null, 0, serviceHours = hours)
        val line = BoardAssembler.assemble(settings, inputs, at(22, 20), zone).transit.single().groups.single().lines.single()
        assertTrue(line.ended)
    }

    /** Muni's real timetable at a public stop (Market St & 4th St); F's last trip on Mon 7 Dec is 22:18. */
    private val schedule = javaClass.getResourceAsStream("/fixtures/gtfs/sf_market_4th.zip")!!.use {
        doorboard.core.schedule.GtfsScheduleParser.parse(it, "SF", setOf("15643"), java.time.Instant.parse("2026-12-02T00:00:00Z"))
    }
    private val marketSettings = Settings(
        sf511Key = "k",
        stops = listOf(StopConfig("m", "SF", "15643", "Market St & 4th St", lines = listOf("F"))),
        location = WeatherLocation(37.79, -122.40, "SF"),
        setupComplete = true,
    )
    private fun dec7(h: Int, m: Int) = LocalDateTime.of(2026, 12, 7, h, m).atZone(zone).toInstant()
    private fun prediction(at: java.time.Instant) =
        StopPrediction("F", "MARKET & WHARVES", "OB", "Castro", at, doorboard.core.model.TimeSource.LIVE, "Market St & 4th St")

    @Test fun `the timetable's last trip is tagged LAST`() {
        val inputs = BoardInputs(mapOf("m" to Fetched(listOf(prediction(dec7(22, 19))), dec7(22, 5), FetchStatus.FRESH)), null, 0, schedules = mapOf("SF" to listOf(schedule)))
        val line = BoardAssembler.assemble(marketSettings, inputs, dec7(22, 5), zone).transit.single().groups.single().lines.single()
        assertTrue(line.arrivals.single().isLastOfDay)
    }

    @Test fun `after the timetable's last trip, an empty line shows when it resumes`() {
        val inputs = BoardInputs(mapOf("m" to Fetched(emptyList<StopPrediction>(), dec7(23, 0), FetchStatus.FRESH)), null, 0, schedules = mapOf("SF" to listOf(schedule)))
        val line = BoardAssembler.assemble(marketSettings, inputs, dec7(23, 0), zone).transit.single().groups.single().lines.single()
        assertTrue(line.ended)
        assertEquals(LocalDateTime.of(2026, 12, 8, 6, 18).atZone(zone).toInstant(), line.resumesAt)
    }

    // ---- BART: today's schedule tags each destination's last train

    private val embr = doorboard.core.bart.BartScheduleParser.parse(
        doorboard.core.Fixtures.read("bart/stnsched_embr.json"), doorboard.core.Fixtures.read("bart/routes.json"),
        java.time.LocalDate.parse("2026-12-02"), zone, java.time.Instant.EPOCH,
    )
    private val bartSettings = Settings(bartKey = "k", bart = doorboard.core.model.BartConfig("EMBR", "Embarcadero"), location = WeatherLocation(37.79, -122.40, "SF"), setupComplete = true)

    @Test fun `BART's last Antioch train tonight is tagged LAST, the Pittsburg one is not`() {
        val now = LocalDateTime.of(2026, 12, 2, 23, 50).atZone(zone).toInstant()
        val etd = doorboard.core.bart.BartEtd(
            "Embarcadero", "EMBR",
            listOf(
                doorboard.core.bart.BartEstimate("Antioch", "ANTC", "North", 21, "#ffff33", "2", 10),
                doorboard.core.bart.BartEstimate("Antioch", "ANTC", "North", 41, "#ffff33", "2", 10), // 00:31, the last
                doorboard.core.bart.BartEstimate("Pittsburg/Bay Point", "PITT", "North", 12, "#ffff33", "2", 10), // 00:02; last is 00:22
            ),
        )
        val inputs = BoardInputs(emptyMap(), Fetched(etd, now, FetchStatus.FRESH), 0, bartSchedule = embr)
        val lines = BoardAssembler.assemble(bartSettings, inputs, now, zone).transit.single().groups.flatMap { it.lines }
        val antioch = lines.single { it.destination == "Antioch" }
        assertEquals(listOf(false, true), antioch.arrivals.map { it.isLastOfDay })
        assertTrue(lines.single { it.destination == "Pittsburg/Bay Point" }.arrivals.none { it.isLastOfDay })
    }
}
