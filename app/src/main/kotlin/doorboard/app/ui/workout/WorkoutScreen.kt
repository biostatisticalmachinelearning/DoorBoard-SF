package doorboard.app.ui.workout

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.core.workout.Exercise
import doorboard.core.workout.WorkoutLog
import doorboard.core.workout.WorkoutSet
import doorboard.core.workout.WorkoutStats
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private enum class Tab { LOG, PROGRESS }

/**
 * Workouts: a list of exercises (tap one to log a set), progress charts, and workout settings (⚙).
 * The big "◀ DoorBoard" button always goes back to the board.
 */
@Composable
fun WorkoutScreen(
    vm: WorkoutViewModel,
    onBack: () -> Unit,
    now: Instant = vm.now(),
    battery: Int? = null,
    charging: Boolean = false,
    use24h: Boolean = false,
) {
    val current by vm.log.collectAsStateWithLifecycle()
    val log = current ?: return Box(Modifier.fillMaxSize().background(BoardColors.Background))
    var tab by remember { mutableStateOf(Tab.LOG) }
    var open by remember { mutableStateOf<String?>(null) } // the exercise being logged
    var settings by remember { mutableStateOf(false) }
    val split = doorboard.app.ui.board.rememberCutoutSplit()
    // A cutout we can't put the status line beside (corner punch-hole): keep everything below it.
    val safeTop = if (split == null) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier
    Column(Modifier.fillMaxSize().background(BoardColors.Background).then(safeTop)) {
        StatusStrip(split, now, vm.zone(), use24h, battery, charging)
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B6CB0)),
                modifier = Modifier.height(52.dp),
            ) { Text("◀\uFE0E  DoorBoard", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White) } // \uFE0E: a plain arrow, not an emoji
            Text(
                if (settings) "Workout settings" else "Workouts",
                style = BoardType.Label.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp)
                    .background(if (settings) BoardColors.SurfaceRaised else Color.Transparent, CircleShape)
                    .clickable { settings = !settings },
            ) { Text(if (settings) "✕" else "⚙", fontSize = 24.sp, color = BoardColors.TextSecondary) }
        }
        if (settings) {
            WorkoutSettings(vm, log)
            return@Column
        }
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabButton("Log a set", tab == Tab.LOG, Modifier.weight(1f)) { tab = Tab.LOG }
            TabButton("Progress", tab == Tab.PROGRESS, Modifier.weight(1f)) { tab = Tab.PROGRESS }
        }
        when {
            tab == Tab.PROGRESS -> ProgressTab(vm, log)
            open != null && log.exercise(open!!)?.hidden == false -> ExercisePage(vm, log, open!!, onBack = { open = null })
            else -> ExerciseList(vm, log, onOpen = { open = it })
        }
    }
    }
}

/**
 * Clock on the left and battery on the right, beside the camera notch like the board's status line
 * (or as a small row when there's no notch), so the content starts below the cutout.
 */
@Composable
private fun StatusStrip(split: doorboard.core.display.CutoutSplit?, now: Instant, zone: java.time.ZoneId, use24h: Boolean, battery: Int?, charging: Boolean) {
    val local = now.atZone(zone)
    val clock = local.format(java.time.format.DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm", Locale.US))
    val date = local.format(java.time.format.DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()))
    val left = @Composable {
        Text(clock, style = BoardType.Label.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary, maxLines = 1)
        Text("  $date", style = BoardType.Small, color = BoardColors.TextSecondary, maxLines = 1)
    }
    val right = @Composable {
        battery?.let { pct ->
            val low = pct < 20 && !charging
            Text((if (charging) "⚡" else "") + "$pct%", style = BoardType.Small.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = if (low) BoardColors.Stale else BoardColors.TextSecondary, maxLines = 1)
        }
    }
    with(androidx.compose.ui.platform.LocalDensity.current) {
        if (split != null) {
            Row(Modifier.fillMaxWidth().height(split.height.toDp()), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(split.leftWidth.toDp()).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) { left() }
                Spacer(Modifier.width(split.gap.toDp()))
                Row(Modifier.width(split.rightWidth.toDp()).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) { right() }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                left()
                Spacer(Modifier.weight(1f))
                right()
            }
        }
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(44.dp)
            .background(if (selected) BoardColors.SurfaceRaised else Color.Transparent, RoundedCornerShape(10.dp))
            .border(1.dp, BoardColors.SurfaceRaised, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) { Text(text, style = BoardType.Label, color = if (selected) BoardColors.TextPrimary else BoardColors.TextSecondary) }
}

private fun hex(s: String?, fallback: Color = Color.Gray): Color =
    s?.removePrefix("#")?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: fallback

// ---- Log a set: the list, then one exercise

private fun todayLabel(vm: WorkoutViewModel, log: WorkoutLog): Map<String, doorboard.core.workout.ExerciseDay> {
    val today = vm.now().atZone(vm.zone()).toLocalDate()
    return WorkoutStats.daily(log, vm.zone(), today, today).single().totals
}

/** Every exercise as a large row with what's been done today; tap to log a set. */
@Composable
private fun ExerciseList(vm: WorkoutViewModel, log: WorkoutLog, onOpen: (String) -> Unit) {
    val today = todayLabel(vm, log)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        log.visible().forEach { e ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(BoardColors.Surface, RoundedCornerShape(14.dp))
                    .clickable { onOpen(e.id) },
            ) {
                Box(Modifier.width(10.dp).height(72.dp).background(hex(e.colorHex), RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(e.name, style = BoardType.Label.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary)
                    Text(today[e.id]?.let { "Today: ${it.label}" } ?: "Not yet today", style = BoardType.Small, color = if (today[e.id] != null) BoardColors.TextSecondary else BoardColors.TextMuted)
                }
                Text("›", fontSize = 30.sp, color = BoardColors.TextMuted, modifier = Modifier.padding(end = 16.dp))
            }
        }
        Text("Add, edit or remove exercises, and export a CSV, in ⚙ (top right).", style = BoardType.Tiny, color = BoardColors.TextMuted, modifier = Modifier.padding(top = 4.dp))
    }
}

/** One exercise: set the reps, save the set, see today's sets and last time's. */
@Composable
private fun ExercisePage(vm: WorkoutViewModel, log: WorkoutLog, id: String, onBack: () -> Unit) {
    val ex = log.exercise(id) ?: return
    val last = log.lastReps(ex.id)
    var reps by remember(ex.id) { mutableIntStateOf(last?.first ?: 10) }
    var variant by remember(ex.id) { mutableIntStateOf(last?.second ?: 0) }
    var editing by remember { mutableStateOf<WorkoutSet?>(null) }
    val zone = vm.zone()
    val today = vm.now().atZone(zone).toLocalDate()
    val mine = log.sets.filter { it.exerciseId == ex.id }.sortedBy { it.atMillis }
    val todaySets = mine.filter { Instant.ofEpochMilli(it.atMillis).atZone(zone).toLocalDate() == today }
    val lastDay = mine.map { Instant.ofEpochMilli(it.atMillis).atZone(zone).toLocalDate() }.filter { it.isBefore(today) }.maxOrNull()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "◀ Exercises",
                style = BoardType.Label, color = BoardColors.TextSecondary,
                modifier = Modifier.background(BoardColors.Surface, RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(horizontal = 12.dp, vertical = 10.dp),
            )
            Box(Modifier.padding(start = 12.dp).size(14.dp).background(hex(ex.colorHex), CircleShape))
            Text("  ${ex.name}", style = BoardType.Label.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary)
        }
        Column(
            Modifier.fillMaxWidth().background(BoardColors.Surface, RoundedCornerShape(14.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Set ${todaySets.size + 1} today", style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = BoardColors.TextPrimary)
            Counter(if (ex.variantName != null) "Full" else "Reps", reps, hex(ex.colorHex)) { reps = it }
            ex.variantName?.let { Counter(it, variant, hex(ex.variantColorHex)) { v -> variant = v } }
            Button(
                onClick = { vm.addSet(ex.id, reps, if (ex.variantName != null) variant else 0) },
                enabled = reps + variant > 0,
                colors = ButtonDefaults.buttonColors(containerColor = hex(ex.colorHex).copy(alpha = 0.9f)),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Save set", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.Black) }
        }
        Text("Today", style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = Color(0xFFD5DBE2))
        if (todaySets.isEmpty()) Text("No sets yet today.", style = BoardType.Small, color = BoardColors.TextMuted)
        else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                todaySets.forEach { s ->
                    Text(
                        if (s.variantReps > 0) "${s.reps}+${s.variantReps}" else "${s.reps}",
                        style = BoardType.Label.copy(fontWeight = FontWeight.Bold), color = BoardColors.TextPrimary,
                        modifier = Modifier.background(BoardColors.SurfaceRaised, RoundedCornerShape(8.dp)).clickable { editing = s }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Text("Tap a set to change or delete it.", style = BoardType.Tiny, color = BoardColors.TextMuted)
        }
        lastDay?.let { d ->
            val t = WorkoutStats.daily(log, zone, d, d).single().totals[ex.id]
            if (t != null) Text("Last time, ${dayName(d, today)}: ${t.label}", style = BoardType.Small, color = BoardColors.TextSecondary)
        }
        Spacer(Modifier.height(24.dp))
    }
    editing?.let { s ->
        EditSetDialog(s, ex, onDismiss = { editing = null }, onSave = { r, v -> vm.editSet(s.id, r, v); editing = null }, onDelete = { vm.deleteSet(s.id); editing = null })
    }
}

/** A big number with − and + on either side. */
@Composable
private fun Counter(label: String, value: Int, color: Color, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = BoardType.Label, color = color, modifier = Modifier.width(60.dp))
        StepButton("−") { onChange((value - 1).coerceAtLeast(0)) }
        Text("$value", style = BoardType.BigTemp.copy(fontSize = 44.sp), color = BoardColors.TextPrimary, modifier = Modifier.width(96.dp).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+") { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(60.dp).background(BoardColors.SurfaceRaised, CircleShape).clickable(onClick = onClick),
    ) { Text(text, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = BoardColors.TextPrimary) }
}

@Composable
private fun EditSetDialog(s: WorkoutSet, e: Exercise?, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit, onDelete: () -> Unit) {
    var reps by remember { mutableIntStateOf(s.reps) }
    var variant by remember { mutableIntStateOf(s.variantReps) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${e?.name ?: "Set"} · change set") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Counter(if (e?.variantName != null) "Full" else "Reps", reps, hex(e?.colorHex)) { reps = it }
                e?.variantName?.let { Counter(it, variant, hex(e.variantColorHex)) { v -> variant = v } }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(reps, variant) }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Delete", color = BoardColors.AlertRed) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private val PALETTE = listOf(
    "#3B82F6", "#22C55E", "#EF4444", "#FACC15", "#A855F7", "#F97316",
    "#14B8A6", "#EC4899", "#84CC16", "#06B6D4", "#F43F5E", "#94A3B8",
)

private fun lighter(color: String): String {
    val c = hex(color)
    fun mix(v: Float) = ((v + (1f - v) * 0.55f) * 255).toInt().coerceIn(0, 255)
    return "#%02X%02X%02X".format(mix(c.red), mix(c.green), mix(c.blue))
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Swatches(colors: List<String>, selected: String?, onPick: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { p ->
            Box(
                Modifier.size(32.dp).background(hex(p), CircleShape)
                    .border(3.dp, if (p.equals(selected, ignoreCase = true)) Color.White else Color.Transparent, CircleShape)
                    .clickable { onPick(p) },
            )
        }
    }
}

/** Add an exercise ([existing] null) or edit one: name, colour, and an optional easier form with its colour. */
@Composable
private fun ExerciseDialog(existing: Exercise?, onDismiss: () -> Unit, onSave: (name: String, color: String, variant: String?, variantColor: String?) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var color by remember { mutableStateOf(existing?.colorHex ?: PALETTE[4]) }
    var hasVariant by remember { mutableStateOf(existing?.variantName != null) }
    var variant by remember { mutableStateOf(existing?.variantName.orEmpty()) }
    var variantColor by remember { mutableStateOf(existing?.variantColorHex) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add exercise" else "Edit ${existing.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Colour")
                Swatches(PALETTE, color) { color = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = hasVariant, onCheckedChange = { hasVariant = it })
                    Text("Also log an easier form in the same set")
                }
                if (hasVariant) {
                    OutlinedTextField(value = variant, onValueChange = { variant = it }, label = { Text("Easier form, e.g. Knee") }, singleLine = true)
                    Text("Its colour (stacked on top)")
                    val auto = lighter(color)
                    Swatches(listOf(auto) + PALETTE.map(::lighter).filterNot { it == auto }, variantColor ?: auto) { variantColor = it }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val v = if (hasVariant) variant.ifBlank { "Easier" } else null
                onSave(name, color, v, v?.let { variantColor ?: lighter(color) })
            }) { Text(if (existing == null) "Add" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---- Workout settings

/** Add, edit, reorder and remove exercises; restore removed ones; export the CSV. */
@Composable
private fun WorkoutSettings(vm: WorkoutViewModel, log: WorkoutLog) {
    var editing by remember { mutableStateOf<Exercise?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Exercise?>(null) }
    val context = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) context.contentResolver.openOutputStream(uri)?.use { it.write(vm.csv().toByteArray()) }
    }
    val shown = log.visible()
    Column(Modifier.fillMaxSize().padding(top = 10.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Exercises", style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = Color(0xFFD5DBE2))
        Text("Tap one to change its name, colour or easier form. The order here is the order in the list, and the top of each chart bar.", style = BoardType.Small, color = BoardColors.TextMuted)
        shown.forEachIndexed { i, e ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().background(BoardColors.Surface, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            ) {
                Row(Modifier.weight(1f).clickable { editing = e }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).background(hex(e.colorHex), CircleShape))
                    e.variantColorHex?.let { Box(Modifier.padding(start = 2.dp).size(14.dp).background(hex(it), CircleShape)) }
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(e.name, style = BoardType.Label, color = BoardColors.TextPrimary)
                        e.variantName?.let { Text("with $it", style = BoardType.Tiny, color = BoardColors.TextMuted) }
                    }
                }
                SmallButton("↑", enabled = i > 0) { vm.moveExercise(e.id, up = true) }
                SmallButton("↓", enabled = i < shown.lastIndex) { vm.moveExercise(e.id, up = false) }
                SmallButton("✕", enabled = true, color = BoardColors.AlertRed) { removing = e }
            }
        }
        OutlinedButton(onClick = { adding = true }) { Text("Add exercise") }

        val removed = log.removed()
        if (removed.isNotEmpty()) {
            Text("Removed exercises", style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = Color(0xFFD5DBE2), modifier = Modifier.padding(top = 10.dp))
            Text("Hidden from the list and charts; their sets stay in the CSV.", style = BoardType.Small, color = BoardColors.TextMuted)
            removed.forEach { e ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(hex(e.colorHex), CircleShape))
                    Text("  ${e.name}", style = BoardType.Label, color = BoardColors.TextSecondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.restoreExercise(e.id) }) { Text("Restore") }
                }
            }
        }

        Text("Data", style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = Color(0xFFD5DBE2), modifier = Modifier.padding(top = 10.dp))
        Text("${log.sets.size} sets logged, kept only on this phone.", style = BoardType.Small, color = BoardColors.TextMuted)
        OutlinedButton(onClick = { export.launch("doorboard-workouts.csv") }) { Text("Export CSV") }
        Spacer(Modifier.height(24.dp))
    }
    if (adding) ExerciseDialog(null, onDismiss = { adding = false }) { n, c, v, vc -> vm.addExercise(n, c, v, vc); adding = false }
    editing?.let { e -> ExerciseDialog(e, onDismiss = { editing = null }) { n, c, v, vc -> vm.updateExercise(e.id, n, c, v, vc); editing = null } }
    removing?.let { e ->
        val logged = log.sets.count { it.exerciseId == e.id }
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${e.name}?") },
            text = {
                Text(
                    if (logged > 0) "It leaves the list and charts. Its $logged logged sets are kept (and stay in the CSV), and you can restore it later."
                    else "It has no logged sets, so it's deleted.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.removeExercise(e.id); removing = null }) { Text("Remove", color = BoardColors.AlertRed) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SmallButton(text: String, enabled: Boolean, color: Color = BoardColors.TextSecondary, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).clickable(enabled = enabled, onClick = onClick),
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (enabled) color else BoardColors.SurfaceRaised) }
}

// ---- Progress

private enum class Range(val days: Long, val label: String) { TWO_WEEKS(14, "2 weeks"), MONTH(30, "Month"), THREE_MONTHS(90, "3 months") }

@Composable
private fun ProgressTab(vm: WorkoutViewModel, log: WorkoutLog) {
    var only by remember { mutableStateOf<String?>(null) } // null = all exercises
    var range by remember { mutableStateOf(Range.TWO_WEEKS) }
    val today = vm.now().atZone(vm.zone()).toLocalDate()
    val days = WorkoutStats.daily(log, vm.zone(), today.minusDays(range.days - 1), today)
    val shown = if (only == null) log.stackOrder() else listOfNotNull(log.exercise(only!!)?.takeUnless { it.hidden })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All", only == null, Color.White) { only = null }
            log.visible().forEach { e -> Chip(e.name, only == e.id, hex(e.colorHex)) { only = e.id } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Range.entries.forEach { r -> Chip(r.label, range == r, Color.White) { range = r } }
        }
        val active = days.count { d -> shown.any { it.id in d.totals } }
        Text("Worked out on $active of ${days.size} days", style = BoardType.Label, color = BoardColors.TextPrimary)
        StackedBars(days, shown, labels = range == Range.TWO_WEEKS)
        Legend(shown)
        // One exercise: each day's sets, newest first ("Tue 12/8: 14, 12+2, 10+4").
        if (only != null) {
            val e = shown.single()
            days.reversed().mapNotNull { d -> d.totals[e.id]?.let { d.date to it } }.take(10).forEach { (date, t) ->
                Row {
                    Text(dayName(date, today).replaceFirstChar { it.uppercase() }, style = BoardType.Small, color = BoardColors.TextSecondary, modifier = Modifier.width(110.dp))
                    Text(t.label, style = BoardType.Small.copy(fontWeight = FontWeight.SemiBold), color = BoardColors.TextPrimary)
                }
            }
        }
        // Totals per exercise over the range, and the best day.
        shown.reversed().forEach { e ->
            val per = days.mapNotNull { it.totals[e.id]?.let { t -> it.date to t } }
            if (per.isNotEmpty()) {
                val total = per.sumOf { it.second.reps + it.second.variantReps }
                val best = per.maxBy { it.second.reps + it.second.variantReps }
                Text(
                    "${e.name}: $total reps · best ${dayName(best.first, today)} (${best.second.label})",
                    style = BoardType.Small, color = BoardColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        text,
        style = BoardType.Small.copy(fontWeight = FontWeight.SemiBold),
        color = if (selected) Color.Black else BoardColors.TextPrimary,
        modifier = Modifier
            .background(if (selected) color else BoardColors.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, if (selected) color else BoardColors.SurfaceRaised, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** One bar per day; each exercise stacked bottom to top, its easier form (e.g. knee) on top in a lighter colour. */
@Composable
private fun StackedBars(days: List<doorboard.core.workout.WorkoutDay>, exercises: List<Exercise>, labels: Boolean) {
    val totals = days.map { d -> exercises.sumOf { e -> d.totals[e.id]?.let { it.reps + it.variantReps } ?: 0 } }
    val max = (totals.maxOrNull() ?: 0).coerceAtLeast(10)
    val step = niceStep(max)
    val top = ((max + step - 1) / step) * step
    Column {
        Row(Modifier.fillMaxWidth().height(220.dp)) {
            // y axis
            Column(Modifier.width(30.dp).height(200.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                (top downTo 0 step step).forEach { v -> Text("$v", style = BoardType.Tiny, color = BoardColors.TextMuted) }
            }
            Box(Modifier.weight(1f).height(220.dp)) {
                Canvas(Modifier.fillMaxWidth().height(200.dp).padding(start = 6.dp)) {
                    val n = days.size
                    val slot = size.width / n
                    val bar = (slot * 0.7f).coerceAtLeast(2f)
                    // grid
                    var g = 0
                    while (g <= top) {
                        val y = size.height * (1f - g.toFloat() / top)
                        drawLine(Color(0xFF2A313B), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        g += step
                    }
                    days.forEachIndexed { i, d ->
                        var y = size.height
                        val x = i * slot + (slot - bar) / 2
                        exercises.forEach { e ->
                            val t = d.totals[e.id] ?: return@forEach
                            listOf(t.reps to hex(e.colorHex), t.variantReps to hex(e.variantColorHex, hex(e.colorHex))).forEach { (v, c) ->
                                if (v > 0) {
                                    val h = size.height * v / top
                                    drawRoundRect(c, topLeft = Offset(x, y - h), size = Size(bar, h), cornerRadius = CornerRadius(2f, 2f))
                                    y -= h
                                }
                            }
                        }
                    }
                }
                if (labels) {
                    // Each day's total reps just above its bar (two weeks only, where there's room).
                    Row(Modifier.fillMaxWidth().height(200.dp).padding(start = 6.dp)) {
                        days.forEachIndexed { i, _ ->
                            Box(Modifier.weight(1f).height(200.dp)) {
                                val t = totals[i]
                                if (t > 0) {
                                    val fromTop = 200f * (1f - t.toFloat() / top) - 14f
                                    Text(
                                        "$t", style = BoardType.Tiny.copy(fontSize = 10.sp), color = BoardColors.TextSecondary, maxLines = 1, softWrap = false,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(top = fromTop.coerceAtLeast(0f).dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // x axis: a date label every few days
        Row(Modifier.fillMaxWidth().padding(start = 36.dp)) {
            val every = when { days.size <= 14 -> 2; days.size <= 31 -> 7; else -> 14 }
            // Each label spans its group of days, so it has room ("11/26" was clipped to one bar's width).
            days.chunked(every).forEach { group ->
                Text(
                    "${group.first().date.monthValue}/${group.first().date.dayOfMonth}",
                    style = BoardType.Tiny, color = BoardColors.TextMuted, maxLines = 1, softWrap = false,
                    modifier = Modifier.weight(group.size.toFloat()),
                )
            }
        }
    }
}

private fun niceStep(max: Int) = listOf(5, 10, 20, 25, 50, 100, 200, 250, 500).first { max / it <= 5 }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Legend(exercises: List<Exercise>) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        exercises.reversed().forEach { e ->
            LegendItem(e.name, hex(e.colorHex))
            e.variantName?.let { LegendItem("$it ${e.name.lowercase()}", hex(e.variantColorHex)) }
        }
    }
}

@Composable
private fun LegendItem(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Text(" $text", style = BoardType.Small, color = BoardColors.TextSecondary)
    }
}

private fun dayName(d: LocalDate, today: LocalDate) = when (d) {
    today -> "today"
    today.minusDays(1) -> "yesterday"
    else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " ${d.monthValue}/${d.dayOfMonth}"
}
