package doorboard.app

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. */
class MutableClock(var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
    override fun instant(): Instant = now
}

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelTest {
    private val start = Instant.parse("2026-11-30T16:00:00Z")

    @Test fun `ticker refreshes the board every 15 seconds while resumed`() = runTest {
        val clock = MutableClock(start)
        val vm = BoardViewModel(clock)
        val job = launch { vm.runWhileResumed() }
        runCurrent()
        assertEquals(start, vm.state.value.now)

        clock.now = start.plusSeconds(15)
        advanceTimeBy(15_001)
        assertEquals(start.plusSeconds(15), vm.state.value.now)
        job.cancel()
    }

    @Test fun `nothing updates after the screen turns off`() = runTest {
        val clock = MutableClock(start)
        val vm = BoardViewModel(clock)
        val job = launch { vm.runWhileResumed() }
        runCurrent()
        job.cancel() // repeatOnLifecycle cancels this when the Activity pauses.

        clock.now = start.plusSeconds(600)
        advanceTimeBy(600_000)
        assertEquals(start, vm.state.value.now)
    }
}
