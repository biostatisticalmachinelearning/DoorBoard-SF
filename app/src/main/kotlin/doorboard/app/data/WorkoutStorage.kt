package doorboard.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import doorboard.core.workout.WorkoutLog
import doorboard.core.workout.WorkoutStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/** The workout log as one JSON file in the app's private storage (never in backups of settings). */
class FileWorkoutStore(private val dir: File) : WorkoutStore {
    private val file get() = File(dir, "workouts.json")
    override suspend fun load(): WorkoutLog = withContext(Dispatchers.IO) { WorkoutLog.decode(runCatching { file.readText() }.getOrNull()) }
    override suspend fun save(log: WorkoutLog) = withContext(Dispatchers.IO) {
        val tmp = File(dir, "workouts.json.tmp")
        tmp.writeText(log.encode())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        Unit
    }
}

/** Whether the workout screen is showing, so the phone wakes back into it. */
class WorkoutModeStore(private val store: DataStore<Preferences>) {
    private val key = booleanPreferencesKey("workout_mode")
    val active: Flow<Boolean> = store.data.map { it[key] ?: false }
    suspend fun set(on: Boolean) { store.edit { it[key] = on } }
}
