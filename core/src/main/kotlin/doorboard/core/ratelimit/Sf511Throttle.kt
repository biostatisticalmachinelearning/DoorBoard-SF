package doorboard.core.ratelimit

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** What the throttle remembers between wakes. */
@Serializable
data class ThrottleState(
    /** RateLimit-Remaining from the most recent 511 responses, oldest first. */
    val recent: List<Int> = emptyList(),
    /** 429s in a row. */
    val strikes: Int = 0,
    val pausedUntilMillis: Long? = null,
)

interface ThrottleStore {
    suspend fun load(): ThrottleState
    suspend fun save(state: ThrottleState)
}

class InMemoryThrottleStore : ThrottleStore {
    var state = ThrottleState()
        private set
    override suspend fun load() = state
    override suspend fun save(state: ThrottleState) { this.state = state }
}

data class ThrottleSnapshot(val recentRemaining: List<Int>, val refreshInterval: Duration, val pausedFor: Duration?)

/**
 * Paces 511 requests from 511's own `RateLimit-Remaining` header rather than a local count.
 *
 * Observed (Dec 2026): 511 enforces "60 per 3600 seconds" on each of several load-balanced servers
 * separately; every response carries `RateLimit-Limit` and `RateLimit-Remaining` for the server
 * that answered; a refusal is HTTP 429 with no `Retry-After`. So the lowest of the last few counts
 * is the early warning:
 *
 *  - lowest ≥ 30 → refresh every minute; < 30 → 2 min; < 20 → 3 min; < 10 → 5 min.
 *  - a 429 → pause 5 min, then try once; a second 429 in a row → pause 10 min.
 */
class Sf511Throttle(private val store: ThrottleStore, private val clock: Clock) {
    private val mutex = Mutex()

    suspend fun onResponse(code: Int, remaining: Int?) = mutex.withLock {
        val s = store.load()
        val now = clock.instant()
        val next = if (code == 429) {
            val strikes = s.strikes + 1
            val pause = if (strikes >= 2) LONG_PAUSE else SHORT_PAUSE
            s.copy(strikes = strikes, pausedUntilMillis = now.plus(pause).toEpochMilli())
        } else {
            val recent = if (remaining != null) (s.recent + remaining).takeLast(WINDOW) else s.recent
            s.copy(recent = recent, strikes = 0, pausedUntilMillis = null)
        }
        store.save(next)
    }

    /** How much longer 511 requests are paused after a 429, or null when they're allowed. */
    suspend fun pausedFor(): Duration? = mutex.withLock { pausedFor(store.load()) }

    suspend fun refreshInterval(): Duration = mutex.withLock { interval(store.load()) }

    suspend fun snapshot(): ThrottleSnapshot = mutex.withLock {
        val s = store.load()
        ThrottleSnapshot(s.recent, interval(s), pausedFor(s))
    }

    private fun pausedFor(s: ThrottleState): Duration? {
        val until = s.pausedUntilMillis?.let(Instant::ofEpochMilli) ?: return null
        val left = Duration.between(clock.instant(), until)
        return left.takeIf { !it.isNegative && !it.isZero }
    }

    private fun interval(s: ThrottleState): Duration {
        val lowest = s.recent.minOrNull() ?: return Duration.ofMinutes(1)
        return when {
            lowest < 10 -> Duration.ofMinutes(5)
            lowest < 20 -> Duration.ofMinutes(3)
            lowest < 30 -> Duration.ofMinutes(2)
            else -> Duration.ofMinutes(1)
        }
    }

    companion object {
        const val WINDOW = 5
        val SHORT_PAUSE: Duration = Duration.ofMinutes(5)
        val LONG_PAUSE: Duration = Duration.ofMinutes(10)
    }
}
