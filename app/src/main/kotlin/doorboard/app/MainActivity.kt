package doorboard.app

import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import doorboard.app.ui.board.BoardScreen
import doorboard.app.ui.setup.SettingsScreen
import doorboard.app.ui.setup.SetupViewModel
import doorboard.app.ui.setup.WizardScreen
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.DoorBoardTheme
import doorboard.core.display.Brightness

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Draw into the camera-notch strip; the board puts its status line there.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()

        // As a home screen, Back on the board should never leave it (screens handle their own Back).
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        val c = (application as DoorBoardApp).container
        val deviceReader = DeviceStatusReader(applicationContext)
        setContent {
            DoorBoardTheme {
                val boardVm: BoardViewModel = viewModel(factory = viewModelFactory {
                    initializer { BoardViewModel(c.settingsStore.settings, c.transit, c.bart, c.throttle, c.weather, c.alerts, c.clock, hoursStore = c.serviceHours, environment = c.environment, tripUpdates = c.tripUpdates, schedules = c.schedules, bartSchedules = c.bartSchedules) }
                })
                val setupVm: SetupViewModel = viewModel(factory = viewModelFactory {
                    initializer { SetupViewModel(c.settingsStore, c.setup, c.transit, c.bart, c.weather, c.throttle, schedules = c.schedules, bartSchedules = c.bartSchedules, hours = c.serviceHours, clock = c.clock) }
                })
                val workoutVm: doorboard.app.ui.workout.WorkoutViewModel = viewModel(factory = viewModelFactory {
                    initializer { doorboard.app.ui.workout.WorkoutViewModel(c.workouts, c.clock) }
                })
                // The workout screen is remembered, so the phone wakes back into it.
                val workoutMode by c.workoutMode.active.collectAsStateWithLifecycle(initialValue = false)
                val modeScope = androidx.compose.runtime.rememberCoroutineScope()
                val settings by boardVm.settings.collectAsStateWithLifecycle()
                val state by boardVm.state.collectAsStateWithLifecycle()
                val moreTimes by boardVm.moreTimes.collectAsStateWithLifecycle()
                var showSettings by rememberSaveable { mutableStateOf(false) }

                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(boardVm, lifecycleOwner) {
                    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { boardVm.runWhileResumed() }
                }

                val s = settings
                val board = state
                // Morning / night dimming: set this window's brightness (no permission, nothing in the background).
                LaunchedEffect(board?.now?.epochSecond?.div(60), s?.dayBrightness, s?.nightBrightness, board?.weather?.sunrise) {
                    if (s != null && board != null) {
                        val local = board.now.atZone(board.zone).toLocalDateTime()
                        val level = Brightness.level(local, board.weather?.sunrise, board.weather?.sunset, s.dayBrightness, s.nightBrightness)
                        window.attributes = window.attributes.apply { screenBrightness = level }
                    }
                }
                when {
                    s == null || board == null -> Box(Modifier.fillMaxSize().background(BoardColors.Background))
                    s.needsSetup -> WizardScreen(setupVm)
                    showSettings -> SettingsScreen(setupVm, onClose = { showSettings = false; hideSystemBars() })
                    workoutMode -> {
                        val device = remember(board.now) { deviceReader.read() }
                        doorboard.app.ui.workout.WorkoutScreen(
                            workoutVm, onBack = { modeScope.launch { c.workoutMode.set(false) } },
                            now = board.now, battery = device.batteryPercent, charging = device.charging,
                            use24h = DateFormat.is24HourFormat(this),
                        )
                    }
                    else -> {
                        val device = remember(board.now) { deviceReader.read() }
                        androidx.compose.runtime.CompositionLocalProvider(doorboard.app.ui.board.LocalWorkouts provides { modeScope.launch { c.workoutMode.set(true) } }) {
                        BoardScreen(
                            state = board,
                            device = device,
                            use24h = DateFormat.is24HourFormat(this),
                            onOpenSettings = { showSettings = true },
                            moreTimes = moreTimes,
                            onExpand = { boardVm.loadMoreTimes(it) },
                        )
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Immersive mode: bars hidden, a swipe brings them back briefly. */
    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
