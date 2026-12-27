package doorboard.core.workout

import doorboard.core.net.DoorJson
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * An exercise. [variantName] is an easier form logged in the same set, e.g. push-ups that finish on
 * the knees ("Knee"), shown stacked on top in [variantColorHex].
 */
@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val colorHex: String,
    val variantName: String? = null,
    val variantColorHex: String? = null,
    /** Unused (the chart now stacks in list order); kept so older saved logs still read. */
    val stack: Int = 0,
    /** Removed from the list and charts but kept, with its sets, so it can be restored. */
    val hidden: Boolean = false,
)

/** One set: [reps] of the exercise plus [variantReps] of its variant (e.g. knee push-ups). */
@Serializable
data class WorkoutSet(val id: String, val exerciseId: String, val atMillis: Long, val reps: Int, val variantReps: Int = 0)

/** Every exercise and every set, kept on the phone only. */
@Serializable
data class WorkoutLog(
    val exercises: List<Exercise> = DEFAULT_EXERCISES,
    val sets: List<WorkoutSet> = emptyList(),
) {
    fun exercise(id: String) = exercises.firstOrNull { it.id == id }

    /** The exercises to log and chart, in list order. */
    fun visible(): List<Exercise> = exercises.filterNot { it.hidden }

    /** Removed exercises that still have history (they can be restored). */
    fun removed(): List<Exercise> = exercises.filter { it.hidden }

    /** Bottom to top in the stacked chart: the list's last exercise at the bottom, its first on top. */
    fun stackOrder(): List<Exercise> = visible().reversed()

    /** Swaps [id] with the visible exercise above ([up]) or below it in the list. */
    fun moveExercise(id: String, up: Boolean): WorkoutLog {
        val shown = visible()
        val i = shown.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in shown.indices) return this
        val a = exercises.indexOf(shown[i])
        val b = exercises.indexOf(shown[j])
        val list = exercises.toMutableList()
        list[a] = shown[j]
        list[b] = shown[i]
        return copy(exercises = list)
    }

    /** Hides an exercise that has sets (keeping its history); deletes one that was never logged. */
    fun removeExercise(id: String): WorkoutLog =
        if (sets.any { it.exerciseId == id }) copy(exercises = exercises.map { if (it.id == id) it.copy(hidden = true) else it })
        else copy(exercises = exercises.filterNot { it.id == id })

    fun restoreExercise(id: String): WorkoutLog = copy(exercises = exercises.map { if (it.id == id) it.copy(hidden = false) else it })

    fun updateExercise(id: String, name: String, colorHex: String, variantName: String?, variantColorHex: String?): WorkoutLog =
        copy(
            exercises = exercises.map { e ->
                if (e.id != id) e
                else {
                    val easier = variantName?.trim()?.ifEmpty { null }
                    e.copy(
                        name = name.trim().ifEmpty { e.name },
                        colorHex = colorHex,
                        variantName = easier,
                        variantColorHex = if (easier == null) null else variantColorHex ?: e.variantColorHex,
                    )
                }
            },
        )

    fun addSet(exerciseId: String, atMillis: Long, reps: Int, variantReps: Int = 0): WorkoutLog =
        copy(sets = sets + WorkoutSet(UUID.randomUUID().toString(), exerciseId, atMillis, reps.coerceAtLeast(0), variantReps.coerceAtLeast(0)))

    fun editSet(id: String, reps: Int, variantReps: Int): WorkoutLog =
        copy(sets = sets.map { if (it.id == id) it.copy(reps = reps.coerceAtLeast(0), variantReps = variantReps.coerceAtLeast(0)) else it })

    fun deleteSet(id: String): WorkoutLog = copy(sets = sets.filterNot { it.id == id })

    /** The most recent set's (reps, variant reps), the natural starting point for the next one. */
    fun lastReps(exerciseId: String): Pair<Int, Int>? =
        sets.filter { it.exerciseId == exerciseId }.maxByOrNull { it.atMillis }?.let { it.reps to it.variantReps }

    /** Adds an exercise on top of the stack; returns the log and the new exercise's id. */
    fun addExercise(name: String, colorHex: String, variantName: String? = null, variantColorHex: String? = null): Pair<WorkoutLog, String> {
        val base = name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "exercise" }
        var id = base
        var n = 2
        while (exercises.any { it.id == id }) id = "$base-${n++}"
        val ex = Exercise(id, name.trim(), colorHex, variantName?.trim()?.ifEmpty { null }, variantColorHex)
        return copy(exercises = exercises + ex) to id
    }

    fun encode(): String = DoorJson.encodeToString(serializer(), this)

    companion object {
        /** Listed in this order; stacked crunches (bottom), squats, pull-ups, push-ups (top). */
        val DEFAULT_EXERCISES = listOf(
            Exercise("pushups", "Push-ups", "#3B82F6", variantName = "Knee", variantColorHex = "#93C5FD", stack = 3),
            Exercise("pullups", "Pull-ups", "#22C55E", stack = 2),
            Exercise("squats", "Squats", "#EF4444", stack = 1),
            Exercise("crunches", "Bicycle crunches", "#FACC15", stack = 0),
        )

        fun decode(text: String?): WorkoutLog =
            text?.let { runCatching { DoorJson.decodeFromString(serializer(), it) }.getOrNull() } ?: WorkoutLog()
    }
}

/** One exercise on one day. */
data class ExerciseDay(val reps: Int, val variantReps: Int, val sets: List<WorkoutSet>) {
    /** "3×12" when every set is the same, otherwise each set ("10, 8+2, 6+4": full + variant). */
    val label: String
        get() {
            val parts = sets.map { if (it.variantReps > 0) "${it.reps}+${it.variantReps}" else "${it.reps}" }
            return if (parts.size > 1 && parts.distinct().size == 1) "${parts.size}×${parts.first()}" else parts.joinToString(", ")
        }
}

/** One calendar day; [totals] is empty on a rest day. */
data class WorkoutDay(val date: LocalDate, val totals: Map<String, ExerciseDay>)

object WorkoutStats {
    /** Every day from [from] to [to] (inclusive), so rest days show as gaps. */
    fun daily(log: WorkoutLog, zone: ZoneId, from: LocalDate, to: LocalDate): List<WorkoutDay> {
        val byDay = log.sets.groupBy { Instant.ofEpochMilli(it.atMillis).atZone(zone).toLocalDate() }
        val out = mutableListOf<WorkoutDay>()
        var d = from
        while (!d.isAfter(to)) {
            val totals = byDay[d].orEmpty().sortedBy { it.atMillis }.groupBy { it.exerciseId }
                .mapValues { (_, s) -> ExerciseDay(s.sumOf { it.reps }, s.sumOf { it.variantReps }, s) }
            out += WorkoutDay(d, totals)
            d = d.plusDays(1)
        }
        return out
    }
}

object WorkoutCsv {
    private val date = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val time = DateTimeFormatter.ofPattern("HH:mm")

    /** One row per set: date, time, exercise, set number (per exercise and day), reps, variant, variant reps. */
    fun export(log: WorkoutLog, zone: ZoneId): String {
        val rows = StringBuilder("date,time,exercise,set,reps,variant,variant_reps\n")
        val counter = mutableMapOf<Pair<LocalDate, String>, Int>()
        for (s in log.sets.sortedBy { it.atMillis }) {
            val at = Instant.ofEpochMilli(s.atMillis).atZone(zone)
            val ex = log.exercise(s.exerciseId)
            val n = counter.merge(at.toLocalDate() to s.exerciseId, 1, Int::plus)!!
            rows.append(listOf(date.format(at), time.format(at), q(ex?.name ?: s.exerciseId), "$n", "${s.reps}", q(ex?.variantName.orEmpty()), "${s.variantReps}").joinToString(",")).append('\n')
        }
        return rows.toString()
    }

    private fun q(v: String) = if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
}

/** Where the log is kept between wakes (a file in the app's private storage). */
interface WorkoutStore {
    suspend fun load(): WorkoutLog
    suspend fun save(log: WorkoutLog)
}

class InMemoryWorkoutStore : WorkoutStore {
    private var log = WorkoutLog()
    override suspend fun load() = log
    override suspend fun save(log: WorkoutLog) { this.log = log }
}
