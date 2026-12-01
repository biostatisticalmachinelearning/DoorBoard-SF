package doorboard.app.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.ui.theme.BoardColors
import doorboard.core.geo.GeocodeResult
import doorboard.core.geo.StopLookup
import doorboard.core.model.BartConfig
import doorboard.core.model.StopConfig
import kotlinx.coroutines.launch
import java.util.UUID

/** Closes the on-screen keyboard and drops focus, so results below a text field are visible. */
@Composable
fun rememberHideKeyboard(): () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    return remember(keyboard, focus) { { keyboard?.hide(); focus.clearFocus() } }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = BoardColors.TextPrimary, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

@Composable
fun Hint(text: String) {
    Text(text, fontSize = 14.sp, color = BoardColors.TextSecondary, modifier = Modifier.padding(vertical = 4.dp))
}

/** A − value + control for small whole numbers. */
@Composable
fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit, step: Int = 1, suffix: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 16.sp, color = BoardColors.TextPrimary, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = value > range.first) { Text("−") }
        Text("$value$suffix", fontSize = 18.sp, color = BoardColors.TextPrimary, modifier = Modifier.width(72.dp).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = value < range.last) { Text("+") }
    }
}

// ---------------------------------------------------------------- 511 key

@Composable
fun KeyEditor(vm: SetupViewModel, currentKey: String) {
    var key by rememberSaveable(currentKey) { mutableStateOf(currentKey) }
    var show by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()
    Column {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it.trim(); status = null },
            label = { Text("511 API key") },
            singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") } },
            modifier = Modifier.fillMaxWidth(),
        )
        Hint("Free from 511.org/open-data/token — it arrives by email. It's stored only on this phone.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { hideKeyboard(); vm.update { it.copy(sf511Key = key) } }, enabled = key != currentKey) { Text("Save") }
            OutlinedButton(
                onClick = {
                    // Close the keyboard so the result ("Key works ✓") isn't hidden behind it.
                    hideKeyboard()
                    busy = true
                    scope.launch {
                        vm.update { it.copy(sf511Key = key) }
                        status = vm.testKey(key)
                        busy = false
                    }
                },
                enabled = !busy,
            ) { Text("Save & test") }
            if (busy) CircularProgressIndicator(Modifier.padding(start = 4.dp).width(20.dp))
        }
        status?.let { Text(it, color = if (it.endsWith("✓")) BoardColors.Live else BoardColors.Stale, modifier = Modifier.padding(top = 4.dp)) }
    }
}

// ---------------------------------------------------------------- Stops

@Composable
fun StopsEditor(vm: SetupViewModel, stops: List<StopConfig>) {
    var editing by remember { mutableStateOf<StopConfig?>(null) }
    var adding by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (stops.isEmpty()) Hint("No stops yet.")
        stops.forEachIndexed { i, stop ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().background(BoardColors.Surface, RoundedCornerShape(10.dp)).padding(10.dp),
            ) {
                Column(Modifier.weight(1f).clickable { editing = stop }) {
                    Text(listOf(stop.title, stop.subtitle).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 16.sp, color = BoardColors.TextPrimary)
                    Text(
                        "${stop.agency} stop ${stop.stopCode} · " + (if (stop.lines.isEmpty()) "all lines" else stop.lines.joinToString(", ")) + " · walk ${stop.walkMinutes} min",
                        fontSize = 13.sp, color = BoardColors.TextSecondary,
                    )
                }
                TextButton(onClick = { vm.update { it.copy(stops = it.stops.move(i, -1)) } }, enabled = i > 0) { Text("▲") }
                TextButton(onClick = { vm.update { it.copy(stops = it.stops.move(i, +1)) } }, enabled = i < stops.lastIndex) { Text("▼") }
            }
        }
        OutlinedButton(onClick = { adding = true }) { Text("+ Add a stop") }
        Hint("Tip: two stops with the same name (e.g. both directions at one corner) share a card.")
    }
    if (adding) StopDialog(vm, initial = null, onDismiss = { adding = false }, onSave = { s -> vm.update { it.copy(stops = it.stops + s) }; adding = false }, onDelete = null)
    editing?.let { stop ->
        StopDialog(
            vm, initial = stop,
            onDismiss = { editing = null },
            onSave = { s -> vm.update { it.copy(stops = it.stops.map { old -> if (old.id == s.id) s else old }) }; editing = null },
            onDelete = { vm.update { it.copy(stops = it.stops.filterNot { old -> old.id == stop.id }) }; editing = null },
        )
    }
}

private fun <T> List<T>.move(index: Int, by: Int): List<T> {
    val to = index + by
    if (to !in indices) return this
    return toMutableList().apply { add(to, removeAt(index)) }
}

@Composable
private fun StopDialog(vm: SetupViewModel, initial: StopConfig?, onDismiss: () -> Unit, onSave: (StopConfig) -> Unit, onDelete: (() -> Unit)?) {
    val operators by vm.operators.collectAsState()
    LaunchedEffect(Unit) { vm.loadOperators() }
    var agency by rememberSaveable { mutableStateOf(initial?.agency ?: "SF") }
    var code by rememberSaveable { mutableStateOf(initial?.stopCode ?: "") }
    var title by rememberSaveable { mutableStateOf(initial?.title ?: "") }
    var subtitle by rememberSaveable { mutableStateOf(initial?.subtitle ?: "") }
    var walk by rememberSaveable { mutableStateOf(initial?.walkMinutes ?: 0) }
    var linesText by rememberSaveable { mutableStateOf(initial?.lines?.joinToString(", ") ?: "") }
    var lookup by remember { mutableStateOf<StopLookup?>(null) }
    var chosen by remember { mutableStateOf(initial?.lines?.toSet() ?: emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pickAgency by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add a stop" else "Edit stop") },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                item {
                    OutlinedButton(onClick = { pickAgency = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Agency: " + (operators.firstOrNull { it.id == agency }?.name ?: agency))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = code, onValueChange = { code = it.trim(); lookup = null },
                            label = { Text("Stop number") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(enabled = !busy && code.isNotBlank(), onClick = {
                            hideKeyboard()
                            busy = true; error = null
                            scope.launch {
                                vm.lookupStop(agency, code)
                                    .onSuccess { l ->
                                        lookup = l
                                        if (title.isBlank()) title = l.stopName.orEmpty()
                                        if (chosen.isEmpty()) chosen = l.lines.map { it.lineRef }.toSet()
                                    }
                                    .onFailure { error = it.message }
                                busy = false
                            }
                        }) { Text("Look up") }
                    }
                    Hint("The stop number is on the pole or shelter sign (Muni: also at sfmta.com/stops).")
                    if (busy) CircularProgressIndicator()
                    error?.let { Text(it, color = BoardColors.Stale, fontSize = 14.sp) }
                }
                lookup?.let { l ->
                    item { Text(l.stopName ?: "Stop $code", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)) }
                    items(l.lines) { line ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable {
                            chosen = if (line.lineRef in chosen) chosen - line.lineRef else chosen + line.lineRef
                        }) {
                            Checkbox(checked = line.lineRef in chosen, onCheckedChange = null)
                            Text("${line.lineRef}  → ${line.destination}", fontSize = 15.sp)
                        }
                    }
                }
                if (lookup == null) item {
                    OutlinedTextField(
                        value = linesText, onValueChange = { linesText = it },
                        label = { Text("Lines (blank = all)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name on the board") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = subtitle, onValueChange = { subtitle = it }, label = { Text("Direction (e.g. Northbound)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Stepper("Walk from the door", walk, 0..30, { walk = it }, suffix = " min")
                    Hint("Arrivals sooner than your walk are greyed out. 0 = never grey out.")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = code.isNotBlank(), onClick = {
                val lines = lookup?.let { l -> if (chosen.size == l.lines.size) emptyList() else l.lines.map { it.lineRef }.filter { it in chosen } }
                    ?: linesText.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                onSave(
                    StopConfig(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        agency = agency,
                        stopCode = code,
                        title = title.ifBlank { "Stop $code" },
                        subtitle = subtitle.trim(),
                        lines = lines,
                        walkMinutes = walk,
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Remove", color = BoardColors.Stale) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )

    if (pickAgency) {
        ChoiceDialog(
            title = "Agency",
            options = operators.map { it.id to it.name }.ifEmpty { listOf("SF" to "SF Muni (save & test your key to list all agencies)") },
            selected = agency,
            onPick = { agency = it; pickAgency = false; lookup = null },
            onDismiss = { pickAgency = false },
        )
    }
}

/** A scrollable single-choice list in a dialog: agencies, BART stations. */
@Composable
fun ChoiceDialog(title: String, options: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(options) { (id, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 2.dp)) {
                        RadioButton(selected = id == selected, onClick = null)
                        Text(label, fontSize = 16.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

// ---------------------------------------------------------------- BART

@Composable
fun BartEditor(vm: SetupViewModel, current: BartConfig?) {
    val stations by vm.stations.collectAsState()
    LaunchedEffect(Unit) { vm.loadStations() }
    var picking by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
            Text("BART station: " + (current?.stationName ?: "None"))
        }
        if (stations.isEmpty()) Hint("Loading stations… (needs Wi-Fi)")
        current?.let { c ->
            Stepper("Walk from the door", c.walkMinutes, 0..30, { w -> vm.update { it.copy(bart = c.copy(walkMinutes = w)) } }, suffix = " min")
        }
    }
    if (picking) {
        ChoiceDialog(
            title = "BART station",
            options = listOf("" to "None") + stations.map { it.abbr to it.name },
            selected = current?.station ?: "",
            onPick = { abbr ->
                val st = stations.firstOrNull { it.abbr == abbr }
                vm.update { it.copy(bart = st?.let { s -> BartConfig(s.abbr, s.name, it.bart?.walkMinutes ?: 0) }) }
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

// ---------------------------------------------------------------- Weather location

@Composable
fun LocationEditor(vm: SetupViewModel, current: doorboard.core.settings.WeatherLocation?) {
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hideKeyboard = rememberHideKeyboard()
    Column {
        current?.let {
            Text("Now: ${it.label} (${"%.2f".format(it.latitude)}, ${"%.2f".format(it.longitude)})", color = BoardColors.TextPrimary, fontSize = 16.sp)
        } ?: Hint("Not set yet.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it; error = null },
                label = { Text("Address, place, ZIP or coordinates") },
                singleLine = true, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(enabled = !busy && text.isNotBlank(), onClick = {
                hideKeyboard()
                busy = true; error = null; results = emptyList()
                scope.launch {
                    vm.geocode(text).onSuccess { r ->
                        if (r.size == 1) { vm.chooseLocation(r.single()); text = "" } else results = r
                    }.onFailure { error = it.message }
                    busy = false
                }
            }) { Text("Find") }
        }
        Hint("Saved rounded to about 1 km — enough for the forecast, without pinpointing your home. A street address is sent once to the US Census geocoder and isn't stored. You can also paste a map link.")
        if (busy) CircularProgressIndicator()
        error?.let { Text(it, color = BoardColors.Stale, fontSize = 14.sp) }
        results.forEach { r ->
            HorizontalDivider()
            Text(r.label, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { vm.chooseLocation(r); results = emptyList(); text = "" }.padding(vertical = 10.dp))
        }
    }
}
