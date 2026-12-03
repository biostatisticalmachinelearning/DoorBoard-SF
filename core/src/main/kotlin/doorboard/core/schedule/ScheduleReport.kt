package doorboard.core.schedule

import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursLearner
import java.time.LocalDate

/** What Settings shows about an agency's timetable: which one is in use, the next one, and its track record. */
data class ScheduleReport(
    val agency: String,
    val current: StopSchedule?,
    val upcoming: StopSchedule?,
    /** Days on which the current timetable's last trip matched the confirmed one, out of [checked]. */
    val matched: Int,
    val checked: Int,
    /** Lines for which the current timetable is set aside (it disagreed on the last two checked days). */
    val setAside: List<String>,
) {
    companion object {
        fun build(agency: String, schedules: List<StopSchedule>, hours: ServiceHours, today: LocalDate): ScheduleReport {
            val current = schedules.firstOrNull { it.covers(today) }
            val upcoming = schedules.filter { it.feedStart > ymd(today) }.minByOrNull { it.feedStart }
            val lines = hours.lines.filterKeys { it.startsWith("$agency:") }
            var matched = 0
            var checked = 0
            val setAside = mutableListOf<String>()
            if (current != null) {
                for ((key, h) in lines) {
                    val (m, c) = ServiceHoursLearner.agreement(h, current.feedVersion)
                    matched += m
                    checked += c
                    if (!ServiceHoursLearner.timetableTrusted(h, current.feedVersion)) setAside += key.substringAfterLast(':')
                }
            }
            return ScheduleReport(agency, current, upcoming, matched, checked, setAside.distinct().sorted())
        }
    }
}
