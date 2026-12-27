package doorboard.core.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WorkoutLogTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    /** Tue 8 Dec: push-ups 3 sets (two finished on knees), pull-ups 2; Wed: nothing; Thu 10: squats and crunches. */
    private val log = WorkoutLog()
        .addSet("pushups", at("2026-12-08T07:40"), reps = 10)
        .addSet("pushups", at("2026-12-08T07:44"), reps = 8, variantReps = 2)
        .addSet("pullups", at("2026-12-08T07:46"), reps = 6)
        .addSet("pushups", at("2026-12-08T07:50"), reps = 6, variantReps = 4)
        .addSet("pullups", at("2026-12-08T07:52"), reps = 5)
        .addSet("squats", at("2026-12-10T19:00"), reps = 20)
        .addSet("crunches", at("2026-12-10T19:05"), reps = 30)

    @Test fun `starts with the four exercises, push-ups with a knee variant`() {
        val ex = WorkoutLog().exercises
        assertEquals(listOf("Push-ups", "Pull-ups", "Squats", "Bicycle crunches"), ex.map { it.name })
        assertEquals("Knee", ex.first { it.id == "pushups" }.variantName)
        assertNull(ex.first { it.id == "squats" }.variantName)
        // Stacked bottom to top: crunches (yellow), squats (red), pull-ups (green), push-ups (blue, knee light blue).
        assertEquals(listOf("crunches", "squats", "pullups", "pushups"), WorkoutLog().stackOrder().map { it.id })
    }

    @Test fun `sets can be edited and deleted`() {
        val id = log.sets.first().id
        val edited = log.editSet(id, reps = 12, variantReps = 1)
        assertEquals(12, edited.sets.first { it.id == id }.reps)
        assertEquals(1, edited.sets.first { it.id == id }.variantReps)
        assertEquals(log.sets.size - 1, log.deleteSet(id).sets.size)
    }

    @Test fun `the last set's reps are the starting point for the next`() {
        assertEquals(6 to 4, log.lastReps("pushups"))
        assertEquals(5 to 0, log.lastReps("pullups"))
        assertNull(WorkoutLog().lastReps("pushups"))
    }

    @Test fun `daily totals per exercise, with every day in the range so gaps show`() {
        val days = WorkoutStats.daily(log, zone, LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-10"))
        assertEquals(4, days.size)
        assertTrue(days[0].totals.isEmpty()) // Monday: nothing
        val tue = days[1]
        assertEquals(24, tue.totals.getValue("pushups").reps) // 10 + 8 + 6 full
        assertEquals(6, tue.totals.getValue("pushups").variantReps) // 2 + 4 knee
        assertEquals(11, tue.totals.getValue("pullups").reps)
        assertTrue(days[2].totals.isEmpty()) // Wednesday: rest day
        assertEquals(setOf("squats", "crunches"), days[3].totals.keys)
    }

    @Test fun `a day's sets read like 3x10 when equal, otherwise listed`() {
        val tue = WorkoutStats.daily(log, zone, LocalDate.parse("2026-12-08"), LocalDate.parse("2026-12-08")).single()
        assertEquals("10, 8+2, 6+4", tue.totals.getValue("pushups").label) // full + knee
        assertEquals("6, 5", tue.totals.getValue("pullups").label)
        val even = WorkoutLog().addSet("squats", at("2026-12-08T07:00"), 12).addSet("squats", at("2026-12-08T07:05"), 12).addSet("squats", at("2026-12-08T07:10"), 12)
        assertEquals("3×12", WorkoutStats.daily(even, zone, LocalDate.parse("2026-12-08"), LocalDate.parse("2026-12-08")).single().totals.getValue("squats").label)
    }

    @Test fun `exports a CSV with one row per set, numbered per exercise and day`() {
        val csv = WorkoutCsv.export(log, zone).lines()
        assertEquals("date,time,exercise,set,reps,variant,variant_reps", csv[0])
        assertEquals("2026-12-08,07:40,Push-ups,1,10,Knee,0", csv[1])
        assertEquals("2026-12-08,07:44,Push-ups,2,8,Knee,2", csv[2])
        assertEquals("2026-12-08,07:46,Pull-ups,1,6,,0", csv[3])
        assertEquals("2026-12-10,19:05,Bicycle crunches,1,30,,0", csv[7])
        assertEquals(8, csv.filter { it.isNotEmpty() }.size)
    }

    @Test fun `names with commas or quotes are quoted in the CSV`() {
        val custom = WorkoutLog().addExercise("Lunges, walking", "#AA66CC").let { (l, id) -> l.addSet(id, at("2026-12-08T08:00"), 10) }
        assertTrue(WorkoutCsv.export(custom, zone).lines()[1].contains("\"Lunges, walking\""))
    }

    @Test fun `new exercises get their own id and join the end of the list, the bottom of the stack`() {
        val (l, id) = WorkoutLog().addExercise("Plank seconds", "#AA66CC")
        assertEquals("plank-seconds", id)
        assertEquals(id, l.visible().last().id)
        assertEquals(id, l.stackOrder().first().id)
        assertEquals("plank-seconds-2", l.addExercise("Plank seconds", "#123456").second)
    }

    @Test fun `the chart stacks the list bottom to top, so moving one up the list moves it up the bars`() {
        val moved = WorkoutLog().moveExercise("squats", up = true)
        assertEquals(listOf("pushups", "squats", "pullups", "crunches"), moved.visible().map { it.id })
        assertEquals(listOf("crunches", "pullups", "squats", "pushups"), moved.stackOrder().map { it.id })
        assertEquals(WorkoutLog().exercises, WorkoutLog().moveExercise("pushups", up = true).exercises) // already first
    }

    @Test fun `removing an exercise with sets hides it but keeps its history, and it can come back`() {
        val removed = log.removeExercise("pullups")
        assertEquals(listOf("pushups", "squats", "crunches"), removed.visible().map { it.id })
        assertTrue(removed.sets.any { it.exerciseId == "pullups" })
        assertTrue(WorkoutCsv.export(removed, zone).contains("Pull-ups")) // still in the CSV
        assertEquals(listOf("pullups"), removed.removed().map { it.id })
        assertEquals(log.visible().map { it.id }, removed.restoreExercise("pullups").visible().map { it.id })
    }

    @Test fun `removing an exercise that was never logged deletes it`() {
        val (l, id) = WorkoutLog().addExercise("Lunges", "#AA66CC")
        val gone = l.removeExercise(id)
        assertNull(gone.exercise(id))
        assertTrue(gone.removed().isEmpty())
    }

    @Test fun `an exercise's name, colour and easier form can be changed`() {
        val e = log.updateExercise("pullups", name = "Chin-ups", colorHex = "#00AA00", variantName = "Assisted", variantColorHex = "#88DD88").exercise("pullups")!!
        assertEquals(listOf("Chin-ups", "#00AA00", "Assisted", "#88DD88"), listOf(e.name, e.colorHex, e.variantName, e.variantColorHex))
        assertNull(log.updateExercise("pushups", name = "Push-ups", colorHex = "#3B82F6", variantName = " ", variantColorHex = null).exercise("pushups")!!.variantName)
    }

    @Test fun `round-trips through JSON`() {
        assertEquals(log, WorkoutLog.decode(log.encode()))
        assertEquals(WorkoutLog(), WorkoutLog.decode("not json"))
    }
}
