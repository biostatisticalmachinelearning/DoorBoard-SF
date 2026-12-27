package doorboard.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import doorboard.core.workout.WorkoutCsv
import doorboard.core.workout.WorkoutLog
import doorboard.core.workout.WorkoutStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZoneId

class WorkoutViewModel(
    private val store: WorkoutStore,
    private val clock: Clock,
    val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ViewModel() {
    private val _log = MutableStateFlow<WorkoutLog?>(null)
    val log: StateFlow<WorkoutLog?> = _log.asStateFlow()
    private val lock = Mutex()

    init {
        viewModelScope.launch { _log.value = store.load() }
    }

    private fun change(f: (WorkoutLog) -> WorkoutLog) {
        viewModelScope.launch {
            lock.withLock {
                val next = f(_log.value ?: store.load())
                _log.value = next
                store.save(next)
            }
        }
    }

    fun addSet(exerciseId: String, reps: Int, variantReps: Int) = change { it.addSet(exerciseId, clock.millis(), reps, variantReps) }
    fun editSet(id: String, reps: Int, variantReps: Int) = change { it.editSet(id, reps, variantReps) }
    fun deleteSet(id: String) = change { it.deleteSet(id) }
    fun addExercise(name: String, color: String, variant: String?, variantColor: String?) =
        change { it.addExercise(name, color, variant, variantColor).first }

    fun updateExercise(id: String, name: String, color: String, variant: String?, variantColor: String?) =
        change { it.updateExercise(id, name, color, variant, variantColor) }
    fun moveExercise(id: String, up: Boolean) = change { it.moveExercise(id, up) }
    fun removeExercise(id: String) = change { it.removeExercise(id) }
    fun restoreExercise(id: String) = change { it.restoreExercise(id) }

    fun csv(): String = WorkoutCsv.export(_log.value ?: WorkoutLog(), zone())
    fun now() = clock.instant()
}
