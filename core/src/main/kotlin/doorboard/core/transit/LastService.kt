package doorboard.core.transit

import doorboard.core.model.LineDepartures
import java.time.Duration
import java.time.Instant

/**
 * Infers "last trip" and "service ended" from the live predictions alone.
 * 511's timetable endpoints proved unreliable (empty for Muni, weekdays missing, timeouts), but
 * StopMonitoring reaches hours ahead, so a long gap between trips marks the end of service.
 */
object LastService {
    const val GAP_MINUTES = 90L
    private val gap: Duration = Duration.ofMinutes(GAP_MINUTES)

    fun apply(line: LineDepartures, now: Instant): LineDepartures {
        val sorted = line.arrivals.sortedBy { it.time }
        val departed = sorted.filter { it.time.isBefore(now) }
        val future = sorted.filter { !it.time.isBefore(now) }
        if (future.isEmpty()) return line.copy(arrivals = sorted)

        if (!future.first().time.isBefore(now.plus(gap))) {
            return line.copy(arrivals = emptyList(), resumesAt = future.first().time)
        }
        val lastIndex = future.zipWithNext().indexOfFirst { (a, b) -> !Duration.between(a.time, b.time).minus(gap).isNegative }
        if (lastIndex < 0) return line.copy(arrivals = sorted)

        val kept = future.take(lastIndex + 1).mapIndexed { i, a -> if (i == lastIndex) a.copy(isLastOfDay = true) else a }
        return line.copy(arrivals = departed + kept)
    }
}
