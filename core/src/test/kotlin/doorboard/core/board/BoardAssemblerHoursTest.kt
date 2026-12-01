package doorboard.core.board

import doorboard.core.model.StopConfig
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.settings.WeatherLocation
import doorboard.core.sf511.StopPrediction
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursLearner
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class BoardAssemblerHoursTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 11, 30, h, m).atZone(zone).toInstant()

    @Test fun `a line seen going empty after its last evening bus shows no more tonight`() {
        val key = ServiceHours.key("SF", "40001", "12")
        val hours = ServiceHours()
            .let { ServiceHoursLearner.observe(it, key, listOf(at(22, 11)), at(22, 6), zone) }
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
}
