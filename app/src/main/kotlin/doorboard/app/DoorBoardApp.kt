package doorboard.app

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import doorboard.app.data.DataStoreBartColourStore
import doorboard.app.data.DataStoreBodyCache
import doorboard.app.data.DataStoreThrottleStore
import doorboard.app.data.DataStoreServiceHours
import doorboard.app.data.SettingsStore
import doorboard.core.net.OkHttpFetcher
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.repo.AlertsRepository
import doorboard.core.repo.BartRepository
import doorboard.core.repo.EnvironmentRepository
import doorboard.core.repo.SetupRepository
import doorboard.core.repo.TransitRepository
import doorboard.core.repo.TripUpdatesRepository
import doorboard.core.repo.WeatherRepository
import doorboard.core.repo.ScheduleRepository
import doorboard.core.net.OkHttpStreamFetcher
import doorboard.app.data.FileScheduleStorage
import okhttp3.OkHttpClient
import java.time.Clock
import java.util.concurrent.TimeUnit

private val Context.dataStore by preferencesDataStore(name = "doorboard")

/** Manual dependency container: built once per process. */
class AppContainer(context: Context) {
    val clock: Clock = Clock.systemUTC()
    private val store = context.applicationContext.dataStore
    val settingsStore = SettingsStore(store)

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Logs source + outcome only, under DoorBoard.Net, so we can confirm nothing runs with the screen off. */
    val http = OkHttpFetcher(okHttp, { source, message -> Log.i(NET_TAG, "$source $message") }, clock)

    /** Paces 511 from its RateLimit-Remaining header; pauses after a 429. */
    val throttle = Sf511Throttle(DataStoreThrottleStore(store), clock)
    private val cache = DataStoreBodyCache(store)
    val transit = TransitRepository(http, throttle, cache, clock, apiKey = { settingsStore.current().sf511Key })
    val bart = BartRepository(http, cache, clock, apiKey = { settingsStore.current().bartKey }, colours = DataStoreBartColourStore(store))
    val setup = SetupRepository(http, throttle, cache, clock, transit)
    val weather = WeatherRepository(http, cache, clock)
    val serviceHours = DataStoreServiceHours(store)
    val environment = EnvironmentRepository(http, cache, clock)
    /** Full trip-updates feed: last on each refresh (quota allowing) and when a card is expanded; in memory only. */
    val tripUpdates = TripUpdatesRepository(http, throttle, clock, apiKey = { settingsStore.current().sf511Key })

    /** Each agency's published timetable (~9 MB download about weekly), cut to the user's stops. */
    val schedules = ScheduleRepository(
        OkHttpStreamFetcher(
            okHttp.newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build(),
            { source, message -> Log.i(NET_TAG, "$source $message") },
        ),
        throttle, clock, apiKey = { settingsStore.current().sf511Key },
        storage = FileScheduleStorage(context.applicationContext.filesDir),
        zone = java.time.ZoneId.systemDefault(),
    )

    /** Workouts: the log (a private file) and whether the workout screen is showing. */
    val workouts = doorboard.app.data.FileWorkoutStore(context.applicationContext.filesDir)
    val workoutMode = doorboard.app.data.WorkoutModeStore(store)

    /** Today's BART schedule for the station (two small BART requests a day). */
    val bartSchedules = doorboard.core.repo.BartScheduleRepository(
        http, clock, apiKey = { settingsStore.current().bartKey },
        storage = doorboard.app.data.FileBartScheduleStorage(context.applicationContext.filesDir),
        zone = java.time.ZoneId.of("America/Los_Angeles"),
    )
    val alerts = AlertsRepository(http, throttle, cache, clock, sf511Key = { settingsStore.current().sf511Key }, bartKey = { settingsStore.current().bartKey })

    companion object {
        const val NET_TAG = "DoorBoard.Net"
    }
}

class DoorBoardApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
