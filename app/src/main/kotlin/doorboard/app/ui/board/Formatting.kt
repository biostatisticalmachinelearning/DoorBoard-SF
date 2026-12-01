package doorboard.app.ui.board

import doorboard.core.format.TimeFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

fun formatClock(time: LocalTime, use24h: Boolean): String = TimeFormat.clock(time, use24h)

fun formatClock(instant: Instant, zone: ZoneId, use24h: Boolean): String =
    TimeFormat.clock(instant.atZone(zone).toLocalTime(), use24h)

fun formatHour(time: LocalTime, use24h: Boolean): String = TimeFormat.hour(time, use24h)
