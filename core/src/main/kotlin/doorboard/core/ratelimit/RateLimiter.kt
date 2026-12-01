package doorboard.core.ratelimit

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 511 allows 60 requests per rolling hour per key. Arrivals may use up to 55 of them;
 * background work (alerts, lookups) stops at 45 so it can never starve the arrivals.
 */
enum class Priority(val ceiling: Int) { ARRIVALS(55), BACKGROUND(45) }

data class Permit(val at: Instant)

/** Persists request times so the count survives the app being killed. */
interface RequestLogStore {
    suspend fun read(): List<Instant>
    suspend fun write(times: List<Instant>)
}

class InMemoryRequestLogStore : RequestLogStore {
    var times: List<Instant> = emptyList()
        private set
    override suspend fun read() = times
    override suspend fun write(times: List<Instant>) { this.times = times }
}

class RateLimiter(
    private val store: RequestLogStore,
    private val clock: Clock,
    private val window: Duration = Duration.ofHours(1),
) {
    private val mutex = Mutex()

    /** Records a request now and returns a permit, or null when over [priority]'s ceiling. */
    suspend fun tryAcquire(priority: Priority): Permit? = mutex.withLock {
        val now = clock.instant()
        val live = prune(store.read(), now)
        if (live.size >= priority.ceiling) {
            store.write(live)
            null
        } else {
            store.write(live + now)
            Permit(now)
        }
    }

    /** Gives back a permit whose request never reached the server (e.g. no network). */
    suspend fun refund(permit: Permit) = mutex.withLock {
        val times = store.read().toMutableList()
        if (times.remove(permit.at)) store.write(times)
    }

    suspend fun used(): Int = mutex.withLock { prune(store.read(), clock.instant()).size }

    /** How long until [priority] could get a permit. */
    suspend fun waitFor(priority: Priority): Duration = mutex.withLock {
        val now = clock.instant()
        val live = prune(store.read(), now).sorted()
        if (live.size < priority.ceiling) return@withLock Duration.ZERO
        val freesAt = live[live.size - priority.ceiling].plus(window)
        Duration.between(now, freesAt).coerceAtLeast(Duration.ZERO)
    }

    private fun prune(times: List<Instant>, now: Instant): List<Instant> {
        val cutoff = now.minus(window)
        return times.filter { it.isAfter(cutoff) && !it.isAfter(now.plusSeconds(60)) }
    }
}
