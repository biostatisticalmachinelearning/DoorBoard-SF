package doorboard.core.schedule

import doorboard.core.transit.DayRecord
import doorboard.core.transit.LineHistory
import doorboard.core.transit.ServiceHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ScheduleReportTest {
    private fun sched(version: String, start: Int, end: Int, fetched: Long = 1000L) =
        StopSchedule("SF", start, end, version, fetched, listOf("15643"), emptyList(), emptyMap())

    private fun day(date: String, last: Int, scheduled: Int, v: String) = DayRecord(date, last = last, scheduledLast = scheduled, scheduleVersion = v)

    @Test fun `summarises the timetable in use, the next one, and how well it matched`() {
        val hours = ServiceHours(
            mapOf(
                "SF:15643:F" to LineHistory(listOf(day("2026-12-05", 1158, 1158, "v1"), day("2026-12-06", 1159, 1158, "v1"))),
                "SF:15643:9" to LineHistory(listOf(day("2026-12-05", 1240, 1299, "v1"), day("2026-12-06", 1241, 1299, "v1"))),
                "AC:5555:51A" to LineHistory(listOf(day("2026-12-05", 1, 500, "v1"))), // another agency: ignored
            ),
        )
        val r = ScheduleReport.build("SF", listOf(sched("v1", 20261205, 20270129), sched("v2", 20270130, 20270601)), hours, LocalDate.parse("2026-12-07"))
        assertEquals("v1", r.current?.feedVersion)
        assertEquals("v2", r.upcoming?.feedVersion)
        assertEquals(2, r.matched)
        assertEquals(4, r.checked)
        assertEquals(listOf("9"), r.setAside)
    }

    @Test fun `with no timetable covering today, nothing is current`() {
        val r = ScheduleReport.build("SF", listOf(sched("v2", 20261205, 20270129)), ServiceHours(), LocalDate.parse("2026-12-02"))
        assertNull(r.current)
        assertEquals("v2", r.upcoming?.feedVersion)
        assertEquals(0, r.checked)
    }
}
