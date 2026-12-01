package doorboard.core.display

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Screen brightness for the time of day: bright in the middle of the day, dimmer in the
 * morning and at night. "Middle of the day" runs from two hours after sunrise until sunset,
 * so it follows the seasons; without sun times it is 9 am to 5 pm.
 */
object Brightness {
    private val FALLBACK_START: LocalTime = LocalTime.of(9, 0)
    private val FALLBACK_END: LocalTime = LocalTime.of(17, 0)

    /** A window brightness between 0.05 and 1.0. */
    fun level(now: LocalDateTime, sunrise: LocalDateTime?, sunset: LocalDateTime?, dayPercent: Int, nightPercent: Int): Float {
        val bright = if (sunrise != null && sunset != null) {
            val start = sunrise.toLocalTime().plusHours(2)
            val t = now.toLocalTime()
            !t.isBefore(start) && t.isBefore(sunset.toLocalTime())
        } else {
            val t = now.toLocalTime()
            !t.isBefore(FALLBACK_START) && t.isBefore(FALLBACK_END)
        }
        return (if (bright) dayPercent else nightPercent).coerceIn(5, 100) / 100f
    }
}
