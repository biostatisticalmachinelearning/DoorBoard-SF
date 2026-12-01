package doorboard.core.format

import java.time.LocalTime

/** Compact time labels for a board read at a glance: "5:12a", "3p", "3–6p". */
object TimeFormat {
    /** "5:12a" in 12-hour mode, "05:12" in 24-hour mode. */
    fun clock(time: LocalTime, use24h: Boolean): String {
        if (use24h) return "%02d:%02d".format(time.hour, time.minute)
        return "%d:%02d%s".format(twelveHour(time.hour), time.minute, suffix(time.hour))
    }

    /** "3p" / "12a" in 12-hour mode, "15" in 24-hour mode. */
    fun hour(time: LocalTime, use24h: Boolean): String =
        if (use24h) "%02d".format(time.hour) else "${twelveHour(time.hour)}${suffix(time.hour)}"

    /** "3–6p" when both ends share a suffix, "11a–2p" when not, "3p" when equal. */
    fun hourRange(start: LocalTime, end: LocalTime, use24h: Boolean): String {
        if (start.hour == end.hour) return hour(start, use24h)
        if (use24h) return "${hour(start, true)}–${hour(end, true)}"
        val startLabel = if (suffix(start.hour) == suffix(end.hour)) twelveHour(start.hour).toString() else hour(start, false)
        return "$startLabel–${hour(end, false)}"
    }

    private fun twelveHour(hour: Int) = if (hour % 12 == 0) 12 else hour % 12
    private fun suffix(hour: Int) = if (hour < 12) "a" else "p"
}
