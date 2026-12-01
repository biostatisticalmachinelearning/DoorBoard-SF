package doorboard.app.ui.setup

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.ui.theme.BoardColors

private enum class Step(val title: String) {
    WELCOME("Welcome"),
    KEY("Your 511 key"),
    STOPS("Your stops"),
    BART("BART"),
    LOCATION("Weather location"),
    DONE("All set"),
}

/** First-run setup. Every edit saves immediately, so leaving halfway loses nothing. */
@Composable
fun WizardScreen(vm: SetupViewModel) {
    val settings by vm.settings.collectAsState()
    val s = settings ?: return
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    val step = Step.entries[stepIndex]
    BackHandler(enabled = stepIndex > 0) { stepIndex-- }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importMessage by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.orEmpty()
            // On success the settings are complete and the board replaces this screen.
            importMessage = vm.import(text).takeUnless { it == "Settings imported." }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(BoardColors.Background)
            .windowInsetsPadding(WindowInsets.displayCutout)
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        if (step != Step.WELCOME) {
            Text("Step $stepIndex of ${Step.entries.size - 1}", color = BoardColors.TextMuted, fontSize = 14.sp)
        }
        Text(step.title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = BoardColors.TextPrimary)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (step) {
                Step.WELCOME -> {
                    Hint("DoorBoard shows your next buses and trains, today's hourly weather, and alerts that matter — the moment you wake the screen.")
                    Hint("Nothing about where you live is built in: you'll pick your own stops, station and weather location, and they stay on this phone.")
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { stepIndex++ }, modifier = Modifier.fillMaxWidth()) { Text("Set up", fontSize = 18.sp) }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.update { it.copy(demoMode = true) } }, modifier = Modifier.fillMaxWidth()) {
                        Text("Try demo mode first")
                    }
                    Hint("Demo mode shows made-up data. Turn it off later in settings (long-press ⚙ on the board).")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import settings from a file")
                    }
                    Hint("Restores stops, station and location exported from DoorBoard (Settings → Export settings).")
                    importMessage?.let { Text(it, color = BoardColors.Stale, fontSize = 14.sp) }
                }
                Step.KEY -> {
                    Hint("Bus and train times for every Bay Area agency come from 511.org. You need a free personal key; BART works without one.")
                    KeyEditor(vm, s.sf511Key)
                }
                Step.STOPS -> {
                    Hint("Add each stop you leave from. Pick the agency, type the stop number, tap Look up, and tick the lines you take.")
                    StopsEditor(vm, s.stops)
                }
                Step.BART -> {
                    Hint("Optional. Pick your BART station to show trains in both directions.")
                    BartEditor(vm, s.bart)
                }
                Step.LOCATION -> {
                    Hint("Where should the weather be for?")
                    LocationEditor(vm, s.location)
                }
                Step.DONE -> {
                    Hint("You can change any of this later: long-press the ⚙ in the board's bottom-right corner.")
                    SectionTitle("Make it the home screen")
                    Hint("So the Home button always returns to the board: press Home, choose DoorBoard, then tap Always.")
                    SectionTitle("Screen timeout")
                    Hint("DoorBoard only fetches while the screen is on. A 1-minute timeout (Settings → Display) keeps the battery going for days.")
                }
            }
        }
        if (step != Step.WELCOME) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { stepIndex-- }) { Text("Back") }
                if (step == Step.DONE) {
                    Button(onClick = { vm.update { it.copy(setupComplete = true, demoMode = false) } }) { Text("Show my board", fontSize = 18.sp) }
                } else {
                    Button(onClick = { stepIndex++ }) { Text(if (step == Step.BART && s.bart == null) "Skip" else "Next", fontSize = 18.sp) }
                }
            }
        }
    }
}
