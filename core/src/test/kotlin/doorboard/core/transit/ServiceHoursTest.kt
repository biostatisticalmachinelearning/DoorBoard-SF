package doorboard.core.transit

import doorboard.core.schedule.ScheduledState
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
    private fun times(date: String, vararg hm: String) = hm.map { a ->
        val (d, x) = if (" " in a) a.split(" ").let { it[0] to it[1] } else date to a
        t(d, x)
    }

    /** What the board's stop request returned (up to 3 times). */
    private fun ServiceHours.see(date: String, time: String, vararg arrivals: String) =
        ServiceHoursLearner.observe(this, key, times(date, *arrivals), t(date, time), zone)

    /** What the deep trip-updates feed showed for the line, reaching [reach]. */
    private fun ServiceHours.deep(date: String, time: String, reach: String, vararg arrivals: String) =
        ServiceHoursLearner.observeDeep(this, key, times(date, *arrivals), times(date, reach).single(), t(date, time), zone)

    private fun ServiceHours.status(date: String, time: String, scheduled: ScheduledState? = null) =
        ServiceHoursLearner.status(this, key, t(date, time), zone, scheduled)

    /**
     * The service night of [date] on which the deep feed, about 70 min before the last bus, shows the
     * 12's final buses (every 30 min, the last at [last]) and reaches 2.5 h past it.
     */
    private fun ServiceHours.night(date: String, last: String): ServiceHours {
        val day = LocalDate.parse(date)
        val lastAt = LocalDateTime.of(day, LocalTime.parse(last)).let { if (it.toLocalTime().isBefore(LocalTime.of(3, 0))) it.plusDays(1) else it }
        val fmt = { x: LocalDateTime -> "${x.toLocalDate()} ${x.toLocalTime()}" }
        val obs = lastAt.minusMinutes(70)
        val buses = listOf(90L, 60L, 30L, 0L).map { fmt(lastAt.minusMinutes(it)) }
        return deep(obs.toLocalDate().toString(), obs.toLocalTime().toString(), fmt(lastAt.plusMinutes(150)), *buses.toTypedArray())
    }

    // ---- service day

    @Test fun `the service day runs from 3 am to 3 am`() {
        val late = ServiceDay.of(t("2026-12-01", "00:30"), zone)
        assertEquals(LocalDate.parse("2026-11-30"), late.date)
        assertEquals(DayType.WEEKDAY, late.dayType)
        assertEquals(21 * 60 + 30, late.minute)
        assertEquals(DayType.SATURDAY, ServiceDay.of(t("2026-12-05", "12:00"), zone).dayType)
        assertEquals(DayType.SUNDAY, ServiceDay.of(t("2026-12-07", "02:00"), zone).dayType)
    }

    // ---- evidence from the deep feed

    @Test fun `the deep feed confirms tonight's last bus when nothing follows it for well over two headways`() {
        val h = ServiceHours().night("2026-11-30", "00:40")
        val s = h.status("2026-11-30", "23:45")
        assertEquals(LocalTime.of(0, 40), s.lastTrip)
        assertFalse(s.ended)
        assertTrue(h.status("2026-12-01", "00:50").ended)
    }

    @Test fun `a feed that does not yet reach far beyond the latest bus confirms nothing`() {
        // 17:00, buses every 20 min up to the feed's reach (19:00): that's just the end of the feed.
        val h = ServiceHours().deep("2026-11-30", "17:00", "19:00", "18:00", "18:20", "18:40", "18:55")
        assertNull(h.status("2026-11-30", "17:01").lastTrip)
        assertFalse(h.status("2026-11-30", "19:30").ended)
    }

    @Test fun `a feed that does not list the line at all confirms nothing`() {
        val h = ServiceHours().see("2026-11-30", "12:50", "12:58").deep("2026-11-30", "13:00", "15:30")
        assertNull(h.status("2026-11-30", "13:01").lastTrip)
    }

    @Test fun `the timetable can only ask to wait for a bus beyond the feed's reach`() {
        // 22:50: buses until 23:40, feed reaches 02:10. Timetable says 03:30 (out of reach): wait.
        val beyond = ScheduledState(t("2026-12-01", "02:50"), t("2026-12-01", "05:40"), inBreak = false, version = "v1")
        val buses = times("2026-11-30", "23:10", "23:40")
        val waiting = ServiceHoursLearner.observeDeep(ServiceHours(), key, buses, t("2026-12-01", "02:10"), t("2026-11-30", "22:50"), zone, beyond)
        assertNull(waiting.status("2026-11-30", "22:51").lastTrip?.takeIf { it == LocalTime.of(23, 40) })
        // Timetable says 00:42, which the feed can see, and there's no such bus: the feed wins.
        val visible = beyond.copy(lastTrip = t("2026-12-01", "00:42"))
        val confirmed = ServiceHoursLearner.observeDeep(ServiceHours(), key, buses, t("2026-12-01", "02:10"), t("2026-11-30", "22:50"), zone, visible)
        assertEquals(LocalTime.of(23, 40), confirmed.status("2026-11-30", "22:51").lastTrip)
    }

    @Test fun `a later bus clears tonight's confirmed last bus`() {
        val h = ServiceHours().night("2026-11-30", "00:40").see("2026-11-30", "23:50", "2026-12-01 01:05")
        assertNull(h.status("2026-11-30", "23:50").lastTrip)
    }

    @Test fun `extra times only add buses and never mark a line empty`() {
        val h = ServiceHours().night("2026-11-30", "00:40")
        val later = ServiceHoursLearner.observe(h, key, times("2026-11-30", "2026-12-01 01:10"), t("2026-11-30", "23:55"), zone, arrivalsOnly = true)
        assertNull(later.status("2026-11-30", "23:55").lastTrip)
        assertEquals(h, ServiceHoursLearner.observe(h, key, emptyList(), t("2026-11-30", "23:55"), zone, arrivalsOnly = true))
    }

    // ---- trends over many days

    @Test fun `the learned last trip is the median of confirmed nights of the same kind`() {
        val h = ServiceHours()
            .night("2026-11-30", "00:40")
            .night("2026-12-01", "00:42")
            .night("2026-12-02", "23:10") // one odd night
            .night("2026-12-03", "00:38")
            .see("2026-12-04", "09:00", "09:05") // Friday morning: Thursday night is rolled up too
        assertEquals(LocalTime.of(0, 38), h.status("2026-12-04", "09:00").lastTrip)
    }

    @Test fun `one night is not a trend`() {
        val h = ServiceHours().night("2026-11-30", "00:40").see("2026-12-01", "09:00", "09:05")
        assertNull(h.status("2026-12-01", "09:00").lastTrip)
    }

    @Test fun `weekday nights say nothing about Saturday`() {
        val h = ServiceHours().night("2026-11-30", "00:40").night("2026-12-01", "00:40").see("2026-12-05", "09:00", "09:05")
        assertNull(h.status("2026-12-05", "22:00").lastTrip)
    }

    @Test fun `after the learned last trip, an empty line has ended`() {
        val h = ServiceHours().night("2026-11-30", "00:40").night("2026-12-01", "00:40")
            .see("2026-12-02", "09:00", "09:05")
        assertTrue(h.status("2026-12-03", "00:50").ended)
        assertFalse(h.status("2026-12-02", "23:00").ended)
    }

    @Test fun `a bus seen later than the learned last trip cancels it for today`() {
        val h = ServiceHours().night("2026-11-30", "00:40").night("2026-12-01", "00:40")
            .see("2026-12-02", "23:50", "2026-12-03 01:05")
        assertNull(h.status("2026-12-02", "23:50").lastTrip)
        assertFalse(h.status("2026-12-03", "00:50").ended)
    }

    @Test fun `learns the first trip from mornings that started after an empty line`() {
        val h = ServiceHours()
            .see("2026-11-30", "05:30").see("2026-11-30", "05:58", "06:02")
            .see("2026-12-01", "05:30").see("2026-12-01", "05:58", "06:04")
            .see("2026-12-02", "05:10")
        val s = h.status("2026-12-02", "05:10")
        assertEquals(LocalTime.of(6, 2), s.firstTrip) // median of 06:02 and 06:04, rounded down
        assertTrue(s.notStarted)
    }

    @Test fun `forgets nights older than 60 days`() {
        val h = ServiceHours().night("2026-11-30", "00:40").night("2026-12-01", "00:40").see("2026-12-02", "09:00", "09:05")
        assertNull(h.status("2027-02-15", "09:00").lastTrip)
    }

    // ---- the timetable comes first

    @Test fun `the timetable's last trip and next first trip are used when known`() {
        val sched = ScheduledState(lastTrip = t("2026-12-08", "00:39"), resumesAt = t("2026-12-08", "05:44"), inBreak = false)
        val s = ServiceHours().status("2026-12-07", "20:00", sched)
        assertEquals(LocalTime.of(0, 39), s.lastTrip)
        assertEquals(LocalTime.of(5, 44), s.nextFirstTrip)
        assertFalse(s.ended)
    }

    @Test fun `in a timetable break the line is not running, with the time it resumes`() {
        val sched = ScheduledState(lastTrip = t("2026-12-07", "07:34"), resumesAt = t("2026-12-07", "18:53"), inBreak = true)
        val s = ServiceHours().status("2026-12-07", "12:00", sched)
        assertTrue(s.ended)
        assertEquals(LocalTime.of(18, 53), s.nextFirstTrip)
    }

    @Test fun `a bus seen after the timetable's last trip cancels it for today`() {
        val sched = ScheduledState(lastTrip = t("2026-12-07", "22:18"), resumesAt = t("2026-12-08", "06:18"), inBreak = false)
        val h = ServiceHours().see("2026-12-07", "22:10", "22:18", "22:40")
        assertNull(h.status("2026-12-07", "22:10", sched).lastTrip)
    }

    @Test fun `the deep feed's confirmation overrides a disagreeing timetable`() {
        val sched = ScheduledState(lastTrip = t("2026-12-01", "00:10"), resumesAt = t("2026-12-01", "05:44"), inBreak = false)
        val h = ServiceHours().night("2026-11-30", "00:40")
        assertEquals(LocalTime.of(0, 40), h.status("2026-11-30", "23:45", sched).lastTrip)
    }

    // ---- does the timetable agree with what actually ran?

    /** A night where the deep feed confirmed [last] while the timetable (version [v]) said [scheduledLast]. */
    private fun ServiceHours.checkedNight(date: String, last: String, scheduledLast: String, v: String = "v1"): ServiceHours {
        val day = LocalDate.parse(date)
        val at = { hm: String -> LocalDateTime.of(day, LocalTime.parse(hm)).let { if (it.toLocalTime().isBefore(LocalTime.of(3, 0))) it.plusDays(1) else it }.atZone(zone).toInstant() }
        val lastAt = at(last)
        val sched = ScheduledState(lastTrip = at(scheduledLast), resumesAt = at("05:40").plusSeconds(86400), inBreak = false, version = v)
        val obs = lastAt.minusSeconds(70 * 60)
        val buses = listOf(90L, 60L, 30L, 0L).map { lastAt.minusSeconds(it * 60) }
        return ServiceHoursLearner.observeDeep(this, key, buses, lastAt.plusSeconds(150 * 60), obs, zone, sched)
    }

    @Test fun `the timetable leads while it agrees with the buses that ran`() {
        val h = ServiceHours().checkedNight("2026-11-30", "00:40", "00:42").checkedNight("2026-12-01", "00:39", "00:42")
            .see("2026-12-02", "09:00", "09:05")
        assertTrue(ServiceHoursLearner.timetableTrusted(h.lines[key]!!, "v1"))
        val sched = ScheduledState(t("2026-12-03", "00:42"), t("2026-12-03", "05:40"), inBreak = false, version = "v1")
        assertEquals(LocalTime.of(0, 42), h.status("2026-12-02", "20:00", sched).lastTrip)
        assertEquals(2 to 2, ServiceHoursLearner.agreement(h.lines[key]!!, "v1"))
    }

    @Test fun `two recent disagreements hand the line to the learned trend`() {
        // The schedule changed: buses now stop at 23:40 but the stored timetable still says 00:42.
        val h = ServiceHours().checkedNight("2026-11-30", "23:40", "00:42").checkedNight("2026-12-01", "23:41", "00:42")
            .see("2026-12-02", "09:00", "09:05")
        assertFalse(ServiceHoursLearner.timetableTrusted(h.lines[key]!!, "v1"))
        val sched = ScheduledState(t("2026-12-03", "00:42"), t("2026-12-03", "05:40"), inBreak = false, version = "v1")
        assertEquals(LocalTime.of(23, 40), h.status("2026-12-02", "20:00", sched).lastTrip)
        assertEquals(0 to 2, ServiceHoursLearner.agreement(h.lines[key]!!, "v1"))
    }

    @Test fun `one disagreement is not enough to stop trusting the timetable`() {
        val h = ServiceHours().checkedNight("2026-11-30", "00:40", "00:42").checkedNight("2026-12-01", "23:10", "00:42")
            .see("2026-12-02", "09:00", "09:05")
        assertTrue(ServiceHoursLearner.timetableTrusted(h.lines[key]!!, "v1"))
    }

    @Test fun `a new timetable version starts with a clean slate`() {
        val h = ServiceHours().checkedNight("2026-11-30", "23:40", "00:42").checkedNight("2026-12-01", "23:41", "00:42")
            .see("2026-12-02", "09:00", "09:05")
        assertTrue(ServiceHoursLearner.timetableTrusted(h.lines[key]!!, "v2"))
        assertEquals(0 to 0, ServiceHoursLearner.agreement(h.lines[key]!!, "v2"))
    }

    // ---- storage

    @Test fun `old-style learned times are dropped, everything else round-trips`() {
        val old = """{"lines":{"$key":{"last":{"WEEKDAY":[{"date":"2026-11-30","minute":880}]},"first":{},"today":null}}}"""
        assertNull(ServiceHoursLearner.status(ServiceHours.decode(old), key, t("2026-12-01", "17:00"), zone).lastTrip)
        val h = ServiceHours().night("2026-11-30", "00:40").night("2026-12-01", "00:40").see("2026-12-02", "09:00", "09:05")
        assertEquals(h, ServiceHours.decode(h.encode()))
        assertEquals(ServiceHours(), ServiceHours.decode("garbage"))
    }
}
