package doorboard.app.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import doorboard.app.data.SettingsStore
import doorboard.core.geo.BartStation
import doorboard.core.geo.GeocodeResult
import doorboard.core.geo.LocationInput
import doorboard.core.geo.Operator
import doorboard.core.geo.StopLookup
import doorboard.core.net.ParseException
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.ratelimit.ThrottleSnapshot
import doorboard.core.repo.BartRepository
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.repo.SetupRepository
import doorboard.core.repo.TransitRepository
import doorboard.core.repo.WeatherRepository
import doorboard.core.settings.Settings
import doorboard.core.settings.SettingsCodec
import doorboard.core.settings.WeatherLocation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Shared by the setup wizard and the settings screen. Edits are saved immediately. */
class SetupViewModel(
    private val store: SettingsStore,
    private val setup: SetupRepository,
    private val transit: TransitRepository,
    private val bart: BartRepository,
    private val weather: WeatherRepository,
    private val throttle: Sf511Throttle,
    private val schedules: doorboard.core.repo.ScheduleRepository? = null,
    private val bartSchedules: doorboard.core.repo.BartScheduleRepository? = null,
    private val hours: doorboard.core.transit.ServiceHoursStorage? = null,
    private val clock: java.time.Clock = java.time.Clock.systemUTC(),
) : ViewModel() {
    /** Each agency's timetable: in use, upcoming, and how well it matched the buses that ran. */
    suspend fun scheduleReports(): List<doorboard.core.schedule.ScheduleReport> {
        val repo = schedules ?: return emptyList()
        val s = settings.value ?: return emptyList()
        val h = hours?.load() ?: doorboard.core.transit.ServiceHours()
        val today = clock.instant().atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return s.stops.map { it.agency }.distinct().map { doorboard.core.schedule.ScheduleReport.build(it, repo.all(it), h, today) }
    }

    /** BART: the stored schedule (date, when fetched) and how often its last trains matched what ran. */
    suspend fun bartScheduleReport(): Triple<doorboard.core.bart.BartStationSchedule?, Pair<Int, Int>, List<String>>? {
        val station = settings.value?.bart?.station ?: return null
        val h = hours?.load() ?: doorboard.core.transit.ServiceHours()
        var matched = 0
        var checked = 0
        val setAside = mutableListOf<String>()
        h.lines.filterKeys { it.startsWith("BART:${station.uppercase()}:") }.forEach { (key, line) ->
            val (m, c) = doorboard.core.transit.ServiceHoursLearner.agreement(line, doorboard.core.bart.BartStationSchedule.VERSION)
            matched += m; checked += c
            if (!doorboard.core.transit.ServiceHoursLearner.timetableTrusted(line, doorboard.core.bart.BartStationSchedule.VERSION)) setAside += key.substringAfterLast(':')
        }
        return Triple(bartSchedules?.latest(station), matched to checked, setAside)
    }

    /** "Check now": downloads each agency's timetable again (one 511 request each). */
    suspend fun checkSchedulesNow(): List<doorboard.core.schedule.ScheduleReport> {
        val repo = schedules ?: return emptyList()
        val s = settings.value ?: return emptyList()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            for ((agency, group) in s.stops.groupBy { it.agency }) repo.refreshIfNeeded(agency, group.map { it.stopCode }.toSet(), force = true)
        }
        return scheduleReports()
    }

    /** 511's RateLimit-Remaining from the last few responses, the refresh interval, and any pause. */
    suspend fun throttleSnapshot(): ThrottleSnapshot = throttle.snapshot()

    val settings: StateFlow<Settings?> = store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _operators = MutableStateFlow<List<Operator>>(emptyList())
    val operators: StateFlow<List<Operator>> = _operators.asStateFlow()
    private val _stations = MutableStateFlow<List<BartStation>>(emptyList())
    val stations: StateFlow<List<BartStation>> = _stations.asStateFlow()

    fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { store.update(transform) }
    }

    /** Tests the key with one 511 request (the agency list, which we need anyway). */
    suspend fun testKey(key: String): String {
        if (key.isBlank()) return "Enter a key first."
        val r = setup.operators(key)
        r.data?.let { _operators.value = it }
        return when {
            r.data != null -> "Key works ✓"
            else -> describeFailure(r, "511")
        }
    }

    fun loadOperators() = viewModelScope.launch {
        val key = store.current().sf511Key
        if (key.isNotBlank() && _operators.value.isEmpty()) setup.operators(key).data?.let { _operators.value = it }
    }

    fun loadStations() = viewModelScope.launch {
        if (_stations.value.isEmpty()) setup.bartStations(store.current().bartKey).data?.let { _stations.value = it.sortedBy { s -> s.name } }
    }

    suspend fun lookupStop(agency: String, stopCode: String): Result<StopLookup> {
        if (stopCode.isBlank()) return Result.failure(IllegalArgumentException("Enter the stop number."))
        if (store.current().sf511Key.isBlank()) return Result.failure(IllegalStateException("Add your 511 key first."))
        val r = setup.lookupStop(agency, stopCode)
        val data = r.data
        return when {
            data != null && data.lines.isEmpty() -> Result.failure(IllegalStateException("511 has no departures for stop $stopCode right now. Check the number, or add it anyway and type the lines."))
            data != null -> Result.success(data)
            else -> Result.failure(IllegalStateException(describeFailure(r, "511")))
        }
    }

    suspend fun geocode(text: String): Result<List<GeocodeResult>> {
        val query = LocationInput.classify(text) ?: return Result.failure(IllegalArgumentException("Enter an address, a place or ZIP code, or coordinates like 37.78, -122.42."))
        val r = setup.geocode(query)
        val data = r.data
        return when {
            data == null -> Result.failure(IllegalStateException(describeFailure(r, "the lookup service")))
            data.isEmpty() -> Result.failure(IllegalStateException("Nothing found. Try adding the city, or use coordinates."))
            else -> Result.success(data)
        }
    }

    /** Stores the chosen place rounded to ~1 km; the exact point is never saved. */
    fun chooseLocation(result: GeocodeResult) = update {
        it.copy(location = WeatherLocation(LocationInput.round2(result.latitude), LocationInput.round2(result.longitude), LocationInput.storedLabel(result.label)))
    }

    suspend fun testConnections(): List<String> {
        val s = store.current()
        val lines = mutableListOf<String>()
        s.stops.firstOrNull()?.let { stop ->
            val r = transit.stop(stop.agency, stop.stopCode)
            lines += "511 (${stop.title}): " + if (r.data != null && r.status != FetchStatus.FAILED) "OK" else describeFailure(r, "511")
        } ?: lines.add("511: no stops configured")
        s.bart?.let { b ->
            val r = bart.departures(b.station)
            lines += "BART (${b.stationName}): " + if (r.data != null && r.status != FetchStatus.FAILED) "OK" else describeFailure(r, "BART")
        } ?: lines.add("BART: not configured")
        s.location?.let { loc ->
            val r = weather.forecast(loc, s.units)
            lines += "Weather (${loc.label}): " + if (r.data != null && r.status != FetchStatus.FAILED) "OK" else describeFailure(r, "Open-Meteo")
        } ?: lines.add("Weather: no location set")
        return lines
    }

    fun export(includeKey: Boolean): String = SettingsCodec.export(settings.value ?: Settings(), includeKey)

    suspend fun import(text: String): String = try {
        val current = store.current()
        val imported = SettingsCodec.import(text, current)
        store.update { imported }
        "Settings imported."
    } catch (e: ParseException) {
        "That file isn't a DoorBoard settings file."
    }

    private fun describeFailure(r: Fetched<*>, service: String): String = when {
        r.status == FetchStatus.NO_KEY -> "No key entered."
        r.status == FetchStatus.QUOTA_LIMITED -> "511's hourly limit is used up; try again in ${r.retryIn?.toMinutes() ?: "a few"} min."
        r.httpCode == 401 || r.httpCode == 403 -> "$service rejected the key (HTTP ${r.httpCode})."
        r.httpCode != null -> "$service answered HTTP ${r.httpCode}."
        else -> "Couldn't connect. Check Wi-Fi."
    }
}
