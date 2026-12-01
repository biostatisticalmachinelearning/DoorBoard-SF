package doorboard.app

import androidx.lifecycle.ViewModel
import doorboard.core.demo.DemoBoard
import doorboard.core.model.BoardState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Owns the board state. All periodic work happens inside [runWhileResumed], which the UI
 * calls under `repeatOnLifecycle(RESUMED)`: when the screen goes off it is cancelled and
 * nothing runs.
 */
class BoardViewModel(private val clock: Clock) : ViewModel() {
    private val _state = MutableStateFlow(build())
    val state: StateFlow<BoardState> = _state.asStateFlow()

    suspend fun runWhileResumed() = coroutineScope {
        launch { countdownTicker() }
    }

    /** Recomputes minutes from stored times every 15 s, aligned to the clock. No network. */
    private suspend fun countdownTicker() {
        while (true) {
            _state.value = build()
            val millis = clock.millis()
            delay(TICK_MS - millis % TICK_MS)
        }
    }

    private fun build(): BoardState = DemoBoard.build(clock.instant(), clock.zone)

    companion object {
        const val TICK_MS = 15_000L
    }
}
