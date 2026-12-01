package doorboard.core.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class TimeFormatTest {
    @Test fun `twelve hour clock uses a and p suffixes`() {
        assertEquals("5:12a", TimeFormat.clock(LocalTime.of(5, 12), use24h = false))
        assertEquals("12:05a", TimeFormat.clock(LocalTime.of(0, 5), use24h = false))
        assertEquals("12:00p", TimeFormat.clock(LocalTime.of(12, 0), use24h = false))
        assertEquals("11:58p", TimeFormat.clock(LocalTime.of(23, 58), use24h = false))
    }

    @Test fun `twenty four hour clock is zero padded`() {
        assertEquals("05:12", TimeFormat.clock(LocalTime.of(5, 12), use24h = true))
        assertEquals("23:58", TimeFormat.clock(LocalTime.of(23, 58), use24h = true))
    }

    @Test fun `hour labels`() {
        assertEquals("12a", TimeFormat.hour(LocalTime.of(0, 0), use24h = false))
        assertEquals("9a", TimeFormat.hour(LocalTime.of(9, 0), use24h = false))
        assertEquals("12p", TimeFormat.hour(LocalTime.of(12, 0), use24h = false))
        assertEquals("3p", TimeFormat.hour(LocalTime.of(15, 0), use24h = false))
        assertEquals("15", TimeFormat.hour(LocalTime.of(15, 0), use24h = true))
        assertEquals("00", TimeFormat.hour(LocalTime.of(0, 0), use24h = true))
    }

    @Test fun `hour ranges collapse a shared suffix`() {
        assertEquals("3–6p", TimeFormat.hourRange(LocalTime.of(15, 0), LocalTime.of(18, 0), use24h = false))
        assertEquals("11a–2p", TimeFormat.hourRange(LocalTime.of(11, 0), LocalTime.of(14, 0), use24h = false))
        assertEquals("3p", TimeFormat.hourRange(LocalTime.of(15, 0), LocalTime.of(15, 0), use24h = false))
        assertEquals("15–18", TimeFormat.hourRange(LocalTime.of(15, 0), LocalTime.of(18, 0), use24h = true))
    }
}
