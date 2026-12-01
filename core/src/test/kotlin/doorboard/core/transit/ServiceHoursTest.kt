package doorboard.core.transit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class ServiceHoursTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val key = "SF:40001:12"
    // Mon 30 Nov 2026 is a weekday; Sat 5 Dec, Sun 6 Dec.
    private fun t(date: String, time: String): Instant = LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)).atZone(zone).toInstant()

    private fun ServiceHours.see(date: String, time: String, vararg arrivals: String): ServiceHours {
        val now = t(date, time)
        val list = arrivals.map { a ->
            val (d, hm) = if (" " in a) a.split(" ").let { it[0] to it[1] } else date to a
            t(d, hm)
        }
        return ServiceHoursLearner.observe(this, key, list, now, zone)
    }

    // ---- service day

    @Test fun `the service day runs from 3 am to 3 am`() {
        val late = ServiceDay.of(t("2026-12-01", "00:30"), zone)
        assertEquals(LocalDate.parse("2026-11-30"), late.date)
        assertEquals(DayType.WEEKDAY, late.dayType)
        assertEquals(21 * 60 + 30, late.minute) // 21.5 h after 3 am
        assertEquals(DayType.SATURDAY, ServiceDay.of(t("2026-12-05", "12:00"), zone).dayType)
        assertEquals(DayType.SUNDAY, ServiceDay.of(t("2026-12-07", "02:00"), zone).dayType) // still Sunday's service
    }

    // ---- tonight, before anything is learned

    @Test fun `seeing a line go empty after its last bus in the evening means no more tonight`() {
        val h = ServiceHours().see("2026-11-30", "22:06", "22:11").see("2026-11-30", "22:20")
        val s = ServiceHoursLearner.status(h, key, t("2026-11-30", "22:20"), zone)
        assertTrue(s.ended)
    }

    @Test fun `a midday gap is not the end of service`() {
        val h = ServiceHours().see("2026-11-30", "11:50", "12:00").see("2026-11-30", "13:00")
        assertFalse(ServiceHoursLearner.status(h, key, t("2026-11-30", "13:00"), zone).ended)
    }

    // ---- learning

    /** Monday: line empty at 5:30, first bus seen 6:02; last seen 22:11, then empty. */
    private fun monday(): ServiceHours = ServiceHours()
        .see("2026-11-30", "05:30")
        .see("2026-11-30", "05:58", "06:02", "06:22")
        .see("2026-11-30", "22:06", "22:11")
        .see("2026-11-30", "22:30")

    /** Tuesday morning: the day rolls over and Monday's times are learned. */
    private fun learnedWeekday(): ServiceHours = monday().see("2026-12-01", "07:00", "07:05")

    @Test fun `learns the last and first trip for the day type`() {
        val s = ServiceHoursLearner.status(learnedWeekday(), key, t("2026-12-01", "07:00"), zone)
        assertEquals(LocalTime.of(22, 11), s.lastTrip)
        assertEquals(LocalTime.of(6, 2), s.firstTrip)
    }

    @Test fun `after the learned last trip, an empty line has ended, with tomorrow's first trip`() {
        val h = learnedWeekday().see("2026-12-01", "22:25")
        val s = ServiceHoursLearner.status(h, key, t("2026-12-01", "22:25"), zone)
        assertTrue(s.ended)
        assertEquals(LocalTime.of(6, 2), s.nextFirstTrip)
    }

    @Test fun `before the first trip in the morning, the line has not started`() {
        val h = learnedWeekday().see("2026-12-02", "05:10")
        val s = ServiceHoursLearner.status(h, key, t("2026-12-02", "05:10"), zone)
        assertTrue(s.notStarted)
        assertFalse(s.ended)
        assertEquals(LocalTime.of(6, 2), s.nextFirstTrip)
    }

    @Test fun `weekday times are not used on Saturday`() {
        val s = ServiceHoursLearner.status(learnedWeekday(), key, t("2026-12-05", "22:30"), zone)
        assertNull(s.lastTrip)
        assertFalse(s.ended)
    }

    @Test fun `a last trip after midnight belongs to the evening before`() {
        val h = ServiceHours()
            .see("2026-11-30", "23:50", "2026-12-01 00:35")
            .see("2026-12-01", "00:50")
            .see("2026-12-01", "08:00", "08:05")
        assertEquals(LocalTime.of(0, 35), ServiceHoursLearner.status(h, key, t("2026-12-01", "08:00"), zone).lastTrip)
    }

    @Test fun `without seeing the line go empty, the latest arrival is not trusted as the last trip`() {
        val h = ServiceHours().see("2026-11-30", "19:00", "19:10", "19:30").see("2026-12-01", "08:00", "08:05")
        assertNull(ServiceHoursLearner.status(h, key, t("2026-12-01", "08:00"), zone).lastTrip)
    }

    @Test fun `keeps the latest last trip and earliest first trip of recent days`() {
        val h = monday()
            // Tuesday: a later last bus was seen (22:40), and an earlier first bus (05:52).
            .see("2026-12-01", "05:30")
            .see("2026-12-01", "05:50", "05:52")
            .see("2026-12-01", "22:35", "22:40")
            .see("2026-12-01", "22:55")
            .see("2026-12-02", "09:00", "09:04")
        val s = ServiceHoursLearner.status(h, key, t("2026-12-02", "09:00"), zone)
        assertEquals(LocalTime.of(22, 40), s.lastTrip)
        assertEquals(LocalTime.of(5, 52), s.firstTrip)
    }

    @Test fun `times older than 30 days are forgotten`() {
        val s = ServiceHoursLearner.status(learnedWeekday(), key, t("2027-01-15", "10:00"), zone)
        assertNull(s.lastTrip)
        assertNull(s.firstTrip)
    }

    @Test fun `round-trips through JSON`() {
        val h = learnedWeekday()
        assertEquals(h, ServiceHours.decode(h.encode()))
        assertEquals(ServiceHours(), ServiceHours.decode("garbage"))
    }
}
