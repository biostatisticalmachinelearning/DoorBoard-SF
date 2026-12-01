package doorboard.core.display

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class BrightnessTest {
    private val day = LocalDateTime.of(2026, 12, 1, 0, 0).toLocalDate()
    private val sunrise = day.atTime(7, 5)
    private val sunset = day.atTime(16, 51)
    private fun at(h: Int, m: Int = 0) = day.atTime(LocalTime.of(h, m))

    @Test fun `bright in the middle of the day`() {
        assertEquals(0.9f, Brightness.level(at(12), sunrise, sunset, dayPercent = 90, nightPercent = 60), 0f)
    }

    @Test fun `dim in the morning until two hours after sunrise`() {
        assertEquals(0.6f, Brightness.level(at(7, 30), sunrise, sunset, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(9, 4), sunrise, sunset, 90, 60), 0f)
        assertEquals(0.9f, Brightness.level(at(9, 5), sunrise, sunset, 90, 60), 0f)
    }

    @Test fun `dim from sunset and through the night`() {
        assertEquals(0.9f, Brightness.level(at(16, 50), sunrise, sunset, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(16, 51), sunrise, sunset, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(23), sunrise, sunset, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(2), sunrise, sunset, 90, 60), 0f)
    }

    @Test fun `without sun times, fixed hours 9a to 5p are bright`() {
        assertEquals(0.9f, Brightness.level(at(10), null, null, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(8), null, null, 90, 60), 0f)
        assertEquals(0.6f, Brightness.level(at(18), null, null, 90, 60), 0f)
    }

    @Test fun `levels are clamped to a usable range`() {
        assertEquals(1.0f, Brightness.level(at(12), sunrise, sunset, 150, 60), 0f)
        assertEquals(0.05f, Brightness.level(at(23), sunrise, sunset, 90, 0), 0f)
    }
}
