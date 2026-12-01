package doorboard.core.transit

import doorboard.core.model.Arrival
import doorboard.core.model.LineDepartures
import doorboard.core.model.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ArrivalMathTest {
    private val now = Instant.parse("2026-11-30T17:00:00Z")
    private fun at(seconds: Long) = Instant.parse("2026-11-30T17:00:00Z").plusSeconds(seconds)
    private fun live(seconds: Long) = Arrival(at(seconds), TimeSource.LIVE)

    @Test fun `minutes are floored`() {
        assertEquals(0, ArrivalMath.minutesUntil(at(59), now))
        assertEquals(1, ArrivalMath.minutesUntil(at(60), now))
        assertEquals(4, ArrivalMath.minutesUntil(at(299), now))
    }

    @Test fun `past arrivals give negative minutes`() {
        assertEquals(-1, ArrivalMath.minutesUntil(at(-30), now))
    }

    @Test fun `label shows 0 for zero or less, never a wide word`() {
        assertEquals("0", ArrivalMath.label(at(30), now))
        assertEquals("0", ArrivalMath.label(at(-30), now))
        assertEquals("7", ArrivalMath.label(at(7 * 60 + 5), now))
    }

    @Test fun `upcoming drops arrivals more than a minute past, sorts and caps at three`() {
        val arrivals = listOf(live(900), live(-90), live(-30), live(300), live(1500), live(60))
        val result = ArrivalMath.upcoming(arrivals, now)
        assertEquals(listOf(at(-30), at(60), at(300)), result.map { it.time })
    }

    @Test fun `walk time of zero makes everything catchable`() {
        assertTrue(ArrivalMath.isCatchable(live(10), now, walkMinutes = 0))
    }

    @Test fun `arrivals sooner than the walk are not catchable`() {
        assertFalse(ArrivalMath.isCatchable(live(3 * 60), now, walkMinutes = 4))
        assertTrue(ArrivalMath.isCatchable(live(4 * 60), now, walkMinutes = 4))
    }

    private fun line(vararg seconds: Long) =
        LineDepartures("x", "X", "Somewhere", arrivals = seconds.map { live(it) })

    @Test fun `leave chip uses the earliest catchable arrival across lines`() {
        val chip = ArrivalMath.leaveChip(listOf(line(120, 900), line(600)), now, walkMinutes = 3)
        // 120 s is not catchable with a 3 min walk; earliest catchable is 600 s = 10 min → leave in 7.
        assertEquals("Leave in 7 min", chip)
    }

    @Test fun `leave chip says Leave now at one minute or less`() {
        assertEquals("Leave now", ArrivalMath.leaveChip(listOf(line(4 * 60 + 10)), now, walkMinutes = 3))
        assertEquals("Leave now", ArrivalMath.leaveChip(listOf(line(3 * 60)), now, walkMinutes = 3))
    }

    @Test fun `no leave chip when walk is zero or nothing is catchable`() {
        assertNull(ArrivalMath.leaveChip(listOf(line(600)), now, walkMinutes = 0))
        assertNull(ArrivalMath.leaveChip(listOf(line(60)), now, walkMinutes = 5))
        assertNull(ArrivalMath.leaveChip(emptyList(), now, walkMinutes = 5))
    }
}
