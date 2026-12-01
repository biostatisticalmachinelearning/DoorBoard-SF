package doorboard.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import doorboard.core.bart.BartEtd
import doorboard.core.board.BoardAssembler
import doorboard.core.board.BoardInputs
import doorboard.core.demo.DemoBoard
import doorboard.core.model.BartConfig
import doorboard.core.model.StopConfig
import doorboard.core.model.BoardState
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.repo.AlertsRepository
import doorboard.core.repo.BartRepository
import doorboard.core.repo.TripUpdatesRepository
import doorboard.core.sf511.TripStopTime
import kotlinx.coroutines.flow.asStateFlow
import doorboard.core.repo.EnvironmentRepository
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.repo.TransitRepository
import doorboard.core.repo.WeatherRepository
import doorboard.core.model.UnitSystem
import doorboard.core.settings.WeatherLocation
import doorboard.core.settings.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import doorboard.core.sf511.StopPrediction
import doorboard.core.transit.InMemoryServiceHoursStorage
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursLearner
import doorboard.core.transit.ServiceHoursStorage
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId

/**
 * Owns the board. All periodic work happens inside [runWhileResumed], which the UI runs under
 * `repeatOnLifecycle(RESUMED)`: when the screen goes off it is cancelled and nothing runs.
 */
/** Extra times for an expanded card, keyed by stop config id. */
data class MoreTimesState(
    val cardId: String,
    /** A fetch is in progress (with no times yet, or refreshing older ones). */
    val loading: Boolean,
    val byStop: Map<String, List<TripStopTime>> = emptyMap(),
    val problem: String? = null,
    /** When the times in [byStop] were fetched. */
    val fetchedAt: java.time.Instant? = null,
)

class BoardViewModel(
    settingsFlow: Flow<Settings>,
    private val transit: TransitRepository,
    private val bart: BartRepository,
    private val throttle: Sf511Throttle,
    private val weather: WeatherRepository,
    private val alerts: AlertsRepository,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val hoursStore: ServiceHoursStorage = InMemoryServiceHoursStorage(),
    private val environment: EnvironmentRepository? = null,
    private val tripUpdates: TripUpdatesRepository? = null,
) : ViewModel() {
    private val _moreTimes = MutableStateFlow<MoreTimesState?>(null)

    /** Extra times for the card that's expanded (from 511's trip-updates feed). */
    val moreTimes: StateFlow<MoreTimesState?> = _moreTimes.asStateFlow()

    /**
     * Someone expanded a card: fetch every later time for its stops (one 511 request, cached a
     * minute). Card ids are stop config ids, joined with "+" for a merged corner card.
     */
    fun loadMoreTimes(cardId: String) {
        val repo = tripUpdates ?: return
        val stops = settings.value?.stops.orEmpty().filter { it.id in cardId.split('+') }
        if (stops.isEmpty()) return
        viewModelScope.launch {
            val agencies = stops.groupBy { it.agency }
            // Show a saved feed (up to 5 minutes old) at once; refresh only if it's over a minute old.
            val saved = mutableMapOf<String, List<TripStopTime>>()
            var savedAt: java.time.Instant? = null
            for ((agency, group) in agencies) {
                repo.peek(agency, group.map { it.stopCode }.toSet())?.let { p ->
                    group.forEach { stop -> saved[stop.id] = p.data.orEmpty().filter { it.stopId == stop.stopCode } }
                    savedAt = listOfNotNull(savedAt, p.fetchedAt).minOrNull()
                }
            }
            val age = savedAt?.let { java.time.Duration.between(it, clock.instant()) }
            val fresh = age != null && age < TripUpdatesRepository.FRESH_FOR && saved.size == stops.size
            _moreTimes.value = MoreTimesState(cardId, loading = !fresh, byStop = saved, fetchedAt = savedAt)
            if (fresh) return@launch

            val byStop = mutableMapOf<String, List<TripStopTime>>()
            var problem: String? = null
            var fetchedAt: java.time.Instant? = null
            for ((agency, group) in agencies) {
                val r = repo.forStops(agency, group.map { it.stopCode }.toSet())
                val data = r.data
                if (data == null) {
                    problem = when (r.status) {
                        FetchStatus.QUOTA_LIMITED -> "511 is paused; try again in a few minutes"
                        FetchStatus.NO_KEY -> "needs a 511 key"
                        else -> "couldn't load more times"
                    }
                } else {
                    group.forEach { stop -> byStop[stop.id] = data.filter { it.stopId == stop.stopCode } }
                    fetchedAt = listOfNotNull(fetchedAt, r.fetchedAt).minOrNull()
                }
            }
            if (_moreTimes.value?.cardId != cardId) return@launch
            _moreTimes.value = if (byStop.isEmpty() && saved.isNotEmpty()) {
                MoreTimesState(cardId, loading = false, byStop = saved, problem = problem, fetchedAt = savedAt)
            } else {
                MoreTimesState(cardId, loading = false, byStop = byStop, problem = problem, fetchedAt = fetchedAt)
            }
        }
    }

    fun closeMoreTimes() { _moreTimes.value = null }

    private val hoursLock = Mutex()
    val settings: StateFlow<Settings?> = settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val inputs = MutableStateFlow(BoardInputs(emptyMap(), null, 0))
    private val tick = MutableStateFlow(clock.instant())

    val state: StateFlow<BoardState?> = combine(settings, inputs, tick) { s, i, now ->
        when {
            s == null -> null
            s.demoMode -> DemoBoard.build(now, zone())
            else -> BoardAssembler.assemble(s, i, now, zone())
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    suspend fun runWhileResumed() = coroutineScope {
        // Transit has priority: weather downloads wait until the first transit refresh after
        // waking has finished (or WEATHER_MAX_WAIT_MS), so a slow link serves bus times first.
        val transitReady = CompletableDeferred<Unit>()
        launch { countdownTicker() }
        launch {
            // Restart the refresh loop whenever the transit configuration changes.
            settings.filterNotNull()
                .map { TransitConfig(it.demoMode, it.stops, it.bart, it.sf511Key, it.bartKey) }
                .distinctUntilChanged()
                .collectLatest { config ->
                    if (config.demo || (config.stops.isEmpty() && config.bart == null)) {
                        transitReady.complete(Unit)
                        return@collectLatest
                    }
                    val s = settings.filterNotNull().first()
                    showCached(s)
                    transitLoop(s, transitReady)
                }
        }
        launch {
            settings.filterNotNull()
                .map { if (it.demoMode) null else it.location?.let { loc -> loc to it.units } }
                .distinctUntilChanged()
                .collectLatest { target -> if (target != null) weatherLoop(target.first, target.second, transitReady) }
        }
        launch {
            settings.filterNotNull()
                .map { s -> if (s.demoMode || !s.transitAlerts) null else AlertTargets(s.stops.map { it.agency }.distinct(), s.bart != null, s.sf511Key) }
                .distinctUntilChanged()
                .collectLatest { target ->
                    if (target == null) inputs.update { it.copy(transitAlerts = emptyMap(), bartAdvisories = null) }
                    else alertsLoop(target, transitReady)
                }
        }
        launch {
            settings.filterNotNull()
                .map { s -> if (s.demoMode) null else s.location?.let { it to s.weatherAlerts } }
                .distinctUntilChanged()
                .collectLatest { target ->
                    if (target == null) inputs.update { it.copy(nwsAlerts = null, airQuality = null) }
                    else environmentLoop(target.first, target.second, transitReady)
                }
        }
    }

    /**
     * NWS alerts (every 15 min) and air quality (hourly), for the weather location, after transit.
     * Checked every 5 minutes while the screen is on; the repository cache limits requests.
     */
    private suspend fun environmentLoop(location: WeatherLocation, nws: Boolean, transitReady: CompletableDeferred<Unit>) {
        val env = environment ?: return
        inputs.update { it.copy(nwsAlerts = if (nws) env.peekNws(location) else null, airQuality = env.peekAirQuality(location)) }
        withTimeoutOrNull(WEATHER_MAX_WAIT_MS) { transitReady.await() }
        while (true) {
            if (nws) env.nwsAlerts(location).let { r -> if (r.data != null) inputs.update { it.copy(nwsAlerts = r) } }
            env.airQuality(location).let { r -> if (r.data != null) inputs.update { it.copy(airQuality = r) } }
            delay(ALERTS_CHECK_MS)
        }
    }

    private data class AlertTargets(val agencies: List<String>, val bart: Boolean, val key: String)

    /**
     * Service alerts: checked every 5 minutes while the screen is on, fetched at most every
     * 15 minutes per agency (repository cache), and only after transit has loaded.
     */
    private suspend fun alertsLoop(t: AlertTargets, transitReady: CompletableDeferred<Unit>) {
        val cached = t.agencies.mapNotNull { a -> alerts.peekTransit(a)?.let { a to it } }.toMap()
        inputs.update { it.copy(transitAlerts = cached, bartAdvisories = if (t.bart) alerts.peekBart() else null) }
        withTimeoutOrNull(WEATHER_MAX_WAIT_MS) { transitReady.await() }
        while (true) {
            for (agency in t.agencies) {
                val r = alerts.transitAlerts(agency)
                if (r.data != null) inputs.update { it.copy(transitAlerts = it.transitAlerts + (agency to r)) }
            }
            if (t.bart) {
                val r = alerts.bartAdvisories()
                if (r.data != null) inputs.update { it.copy(bartAdvisories = r) }
            }
            delay(ALERTS_CHECK_MS)
        }
    }

    private data class TransitConfig(val demo: Boolean, val stops: List<StopConfig>, val bart: BartConfig?, val key: String, val bartKey: String)

    /** Recomputes minutes from stored times every 15 s, aligned to the clock. No network. */
    private suspend fun countdownTicker() {
        while (true) {
            tick.value = clock.instant()
            delay(TICK_MS - clock.millis() % TICK_MS)
        }
    }

    /** Cached data appears within a frame of waking, before any request. */
    /**
     * Records what a fresh fetch showed for each line at this stop, so the board learns last and
     * first trips. Lines: the ones chosen, or (for "all lines") every line seen there before or now.
     */
    private suspend fun learnHours(stop: StopConfig, predictions: List<StopPrediction>) = hoursLock.withLock {
        val now = clock.instant()
        var hours = hoursStore.load()
        val prefix = ServiceHours.key(stop.agency, stop.stopCode, "")
        val lines = stop.lines.ifEmpty {
            (predictions.map { it.lineRef } + hours.lines.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }).distinct()
        }
        for (line in lines) {
            val times = predictions.filter { it.lineRef.equals(line, ignoreCase = true) }.map { it.arrival }
            hours = ServiceHoursLearner.observe(hours, ServiceHours.key(stop.agency, stop.stopCode, line), times, now, zone())
        }
        hoursStore.save(hours)
        inputs.update { it.copy(serviceHours = hours) }
    }

    private suspend fun showCached(s: Settings) {
        val stops = s.stops.mapNotNull { stop -> transit.peek(stop.agency, stop.stopCode)?.let { stop.id to it } }.toMap()
        val b = s.bart?.let { bart.peek(it.station) }
        // copy(), not a new BoardInputs: rebuilding it here once dropped the weather on every settings change.
        val hours = hoursLock.withLock { hoursStore.load() }
        inputs.update { it.copy(stops = it.stops + stops.filterKeys { k -> k !in it.stops }, bart = it.bart ?: b, serviceHours = hours) }
        tick.value = clock.instant()
    }

    /** Forecast: cached 30 min by the repository, so checking every 5 min costs one request per 30. */
    private suspend fun weatherLoop(location: WeatherLocation, units: UnitSystem, transitReady: CompletableDeferred<Unit>) {
        // Cached weather shows at once; a download waits for transit.
        weather.peek(location, units)?.let { cached -> inputs.update { it.copy(weather = it.weather ?: cached) } }
        withTimeoutOrNull(WEATHER_MAX_WAIT_MS) { transitReady.await() }
        while (true) {
            for (backoff in RETRY_BACKOFF_MS + 0L) {
                val r = weather.forecast(location, units)
                if (r.data != null || r.status != FetchStatus.FAILED) {
                    inputs.update { it.copy(weather = r) }
                    break
                }
                if (r.httpCode != null || backoff == 0L) break
                delay(backoff)
            }
            delay(WEATHER_CHECK_MS)
        }
    }

    private suspend fun transitLoop(s: Settings, transitReady: CompletableDeferred<Unit>) {
        while (true) {
            refreshWithRetry(s, onFirstPass = { transitReady.complete(Unit) })
            // Every minute normally; slower when 511 reports few requests left (see Sf511Throttle).
            delay(throttle.refreshInterval().toMillis())
        }
    }

    /** One refresh of every source; on a network failure (Wi-Fi reconnecting) retry after 1, 2, 4, 8 s. */
    private suspend fun refreshWithRetry(s: Settings, onFirstPass: () -> Unit = {}) {
        for (backoff in RETRY_BACKOFF_MS) {
            val anyOffline = refreshOnce(s)
            onFirstPass()
            if (!anyOffline) return
            delay(backoff)
        }
        refreshOnce(s)
    }

    /**
     * Requests every stop and BART concurrently (starts staggered by [STAGGER_MS]), so one slow
     * response never holds up the others. Each card updates as soon as its own answer arrives.
     * Returns true if any source failed without reaching the server.
     */
    private suspend fun refreshOnce(s: Settings): Boolean = coroutineScope {
        val stopJobs = s.stops.mapIndexed { i, stop ->
            async {
                delay(i * STAGGER_MS)
                val r = transit.stop(stop.agency, stop.stopCode)
                inputs.update { it.copy(stops = it.stops + (stop.id to r)) }
                if (r.status == FetchStatus.FRESH) r.data?.let { learnHours(stop, it) }
                tick.value = clock.instant()
                r.isOffline()
            }
        }
        val bartJob = s.bart?.let { config ->
            async {
                delay(s.stops.size * STAGGER_MS)
                val r: Fetched<BartEtd> = bart.departures(config.station)
                inputs.update { it.copy(bart = r) }
                tick.value = clock.instant()
                r.isOffline()
            }
        }
        (stopJobs + listOfNotNull(bartJob)).awaitAll().any { it }
    }

    private fun Fetched<*>.isOffline() = status == FetchStatus.FAILED && httpCode == null

    companion object {
        const val TICK_MS = 15_000L
        const val TRANSIT_REFRESH_MS = 60_000L
        const val STAGGER_MS = 200L
        const val WEATHER_CHECK_MS = 5 * 60_000L
        const val WEATHER_MAX_WAIT_MS = 10_000L
        const val ALERTS_CHECK_MS = 5 * 60_000L
        val RETRY_BACKOFF_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L)
    }
}
