package doorboard.app.ui.setup

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.BuildConfig
import doorboard.app.ui.theme.BoardColors
import doorboard.core.model.UnitSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(vm: SetupViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val s = settings ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var testResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var includeKey by remember { mutableStateOf(false) }
    var note by remember(s.pinnedNote) { mutableStateOf(s.pinnedNote) }
    BackHandler(onBack = onClose)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val text = vm.export(includeKey)
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            Toast.makeText(context, "Settings exported", Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.orEmpty()
            Toast.makeText(context, vm.import(text), Toast.LENGTH_LONG).show()
        }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(BoardColors.Background)
            .windowInsetsPadding(WindowInsets.displayCutout)
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = BoardColors.TextPrimary, modifier = Modifier.weight(1f))
                Button(onClick = onClose) { Text("Done") }
            }
        }
        item {
            SectionTitle("511 key")
            KeyEditor(vm, s.sf511Key)
            var snap by remember { mutableStateOf<doorboard.core.ratelimit.ThrottleSnapshot?>(null) }
            LaunchedEffect(Unit) { snap = vm.throttleSnapshot() }
            snap?.let { t ->
                val n = t.recentRemaining.size
                Hint(
                    if (n == 0) "511 requests left: no answers from 511 yet."
                    else "511 requests left (last ${if (n == 1) "answer" else "$n answers"}, newest first): ${t.recentRemaining.reversed().joinToString(", ")}.",
                )
                Hint(
                    t.pausedFor?.let { "Paused after 511 refused a request; next try in ${it.toMinutes() + 1} min." }
                        ?: "Refreshing every ${t.refreshInterval.toMinutes()} min while the screen is on. Slows to 2, 3 or 5 min when 511 reports under 30, 20 or 10 left.",
                )
            }
        }
        item { SectionTitle("Stops"); StopsEditor(vm, s.stops) }
        item { SectionTitle("BART"); BartEditor(vm, s.bart) }
        item { SectionTitle("Weather location"); LocationEditor(vm, s.location) }
        item {
            SectionTitle("Display")
            Row(verticalAlignment = Alignment.CenterVertically) {
                UnitSystem.entries.forEach { u ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.update { it.copy(units = u) } }.padding(end = 16.dp)) {
                        RadioButton(selected = s.units == u, onClick = null)
                        Text(" ${u.temperature}, ${u.speed}", color = BoardColors.TextPrimary)
                    }
                }
            }
            SwitchRow("Compact BART view (times coloured by line)", s.compactBart) { v -> vm.update { it.copy(compactBart = v) } }
            Stepper("Hours in weather strip", s.hoursShown, 6..24, { v -> vm.update { it.copy(hoursShown = v) } })
            Stepper("Rain jacket when rain ≥", s.rainJacketPercent, 5..90, { v -> vm.update { it.copy(rainJacketPercent = v) } }, step = 5, suffix = "%")
            Stepper("Windy when gusts ≥", s.windyGust.toInt(), 5..80, { v -> vm.update { it.copy(windyGust = v.toDouble()) } }, suffix = " ${s.units.speed}")
            Stepper("Air quality banner at AQI", s.aqiThreshold, 50..300, { v -> vm.update { it.copy(aqiThreshold = v) } }, step = 10)
            Stepper("UV chip at index", s.uvThreshold, 1..11, { v -> vm.update { it.copy(uvThreshold = v) } })
            Stepper("Brightness, middle of the day", s.dayBrightness, 10..100, { v -> vm.update { it.copy(dayBrightness = v) } }, step = 5, suffix = "%")
            Stepper("Brightness, morning & night", s.nightBrightness, 10..100, { v -> vm.update { it.copy(nightBrightness = v) } }, step = 5, suffix = "%")
            Hint("Middle of the day runs from two hours after sunrise until sunset at your weather location.")
        }
        item {
            SectionTitle("Alerts")
            SwitchRow("Transit service alerts", s.transitAlerts) { v -> vm.update { it.copy(transitAlerts = v) } }
            SwitchRow("Weather alerts (US National Weather Service)", s.weatherAlerts) { v -> vm.update { it.copy(weatherAlerts = v) } }
        }
        item {
            SectionTitle("Pinned note")
            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Shown on the board until cleared") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.update { it.copy(pinnedNote = note.trim()) } }, enabled = note != s.pinnedNote) { Text("Save note") }
                TextButton(onClick = { note = ""; vm.update { it.copy(pinnedNote = "") } }, enabled = s.pinnedNote.isNotEmpty()) { Text("Clear") }
            }
        }
        item {
            SectionTitle("Tools")
            OutlinedButton(onClick = { scope.launch { testResults = listOf("Testing…"); testResults = vm.testConnections() } }) { Text("Test connections") }
            testResults.forEach { Text(it, color = BoardColors.TextSecondary, fontSize = 14.sp) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("doorboard-settings.json") }) { Text("Export settings") }
                Checkbox(checked = includeKey, onCheckedChange = { includeKey = it })
                Text("include 511 key", color = BoardColors.TextSecondary, fontSize = 14.sp)
            }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Import settings") }
            Hint("Exports are plain files. Keep them private: they list your stops.")
            SwitchRow("Demo mode (made-up data)", s.demoMode) { v -> vm.update { it.copy(demoMode = v) } }
            TextButton(onClick = { vm.update { it.copy(setupComplete = false, demoMode = false) } }) { Text("Run setup again") }
        }
        item {
            SectionTitle("About")
            Hint("DoorBoard ${BuildConfig.VERSION_NAME}. Free for personal, non-commercial use (PolyForm Noncommercial 1.0.0).")
            Hint("Data: 511.org · BART (bart.gov) · Weather by Open-Meteo.com (CC BY 4.0) · US National Weather Service.")
            Hint("Make it the home screen: press Home, choose DoorBoard, then tap Always.")
            Column(Modifier.padding(bottom = 32.dp)) {}
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = BoardColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
