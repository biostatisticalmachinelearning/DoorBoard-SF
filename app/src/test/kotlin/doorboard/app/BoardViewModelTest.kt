package doorboard.app

import doorboard.core.model.StopConfig
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.repo.AlertsRepository
import doorboard.core.repo.BartRepository
import doorboard.core.repo.InMemoryBodyCache
import doorboard.core.repo.TransitRepository
import doorboard.core.repo.WeatherRepository
import doorboard.core.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock driven by the test scheduler's virtual time. */
private class SchedulerClock(private val scope: TestScope, private val start: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = start.plusMillis(scope.testScheduler.currentTime)
}

private class CountingFetcher : HttpFetcher {
    val requests = mutableListOf<HttpRequest>()
    override suspend fun get(request: HttpRequest): HttpResult {
        requests += request
        return HttpResult.Ok(200, EMPTY_STOP)
    }
}

/** Records when each request starts and finishes; transit responses take [transitMs] of virtual time. */
private class SlowFetcher(private val scope: TestScope, private val transitMs: Long) : HttpFetcher {
    data class Call(val source: String, val startedAt: Long, var finishedAt: Long = -1, val url: String = "")
    val calls = mutableListOf<Call>()
    override suspend fun get(request: HttpRequest): HttpResult {
        val call = Call(request.source, scope.testScheduler.currentTime, url = request.url).also { calls += it }
        if (request.source != "weather" && "servicealerts" !in request.url && "bsa.aspx" !in request.url) kotlinx.coroutines.delay(transitMs)
        call.finishedAt = scope.testScheduler.currentTime
        return HttpResult.Ok(200, if (request.source == "bart") EMPTY_BART else EMPTY_STOP)
    }
}

/** A tiny valid Open-Meteo response (UTC) covering the test's virtual morning. */
private const val FORECAST = """{"timezone":"UTC","current":{"temperature_2m":55,"apparent_temperature":54,"weather_code":2,"wind_speed_10m":5,"wind_gusts_10m":9,"is_day":1},
  "hourly":{"time":["2026-12-01T16:00","2026-12-01T17:00","2026-12-01T18:00"],"temperature_2m":[55,56,57],"precipitation_probability":[0,0,0],"precipitation":[0,0,0],
  "weather_code":[2,2,3],"wind_speed_10m":[5,6,7],"wind_gusts_10m":[9,10,11],"is_day":[1,1,1]}}"""

/** Answers every source with a valid body. */
private class AllGoodFetcher : HttpFetcher {
    override suspend fun get(request: HttpRequest): HttpResult = HttpResult.Ok(200, when (request.source) {
        "weather" -> FORECAST
        "bart" -> EMPTY_BART
        else -> EMPTY_STOP
    })
}

private fun SlowFetcher.Call.isAlert() = "servicealerts" in url || "bsa.aspx" in url

private const val EMPTY_BART = """{"root":{"station":[{"name":"Embarcadero","abbr":"EMBR"}]}}"""

private const val EMPTY_STOP = """{"ServiceDelivery":{"StopMonitoringDelivery":{"MonitoredStopVisit":[]}}}"""

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelTest {
    private val start = Instant.parse("2026-12-01T16:00:00Z")

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(settings: Settings, http: HttpFetcher): BoardViewModel {
        val clock = SchedulerClock(this, start)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val cache = InMemoryBodyCache()
        return BoardViewModel(
            MutableStateFlow(settings),
            TransitRepository(http, limiter, cache, clock, apiKey = { settings.sf511Key }),
            BartRepository(http, cache, clock, apiKey = { settings.bartKey }),
            limiter, WeatherRepository(http, cache, clock),
            AlertsRepository(http, limiter, cache, clock, sf511Key = { settings.sf511Key }, bartKey = { settings.bartKey }), clock, zone = { ZoneOffset.UTC },
        )
    }

    private val live = Settings(sf511Key = "k", stops = listOf(StopConfig("a", "SF", "15643", "Market & 4th")), setupComplete = true)

    @Test fun `demo mode shows the demo board without any requests`() = runTest {
        val http = CountingFetcher()
        val vm = vm(Settings(demoMode = true), http)
        val job = launch { vm.runWhileResumed() }
        runCurrent()
        assertTrue(vm.state.value!!.isDemo)
        advanceTimeBy(120_000)
        assertTrue(http.requests.isEmpty())
        job.cancel()
    }

    @Test fun `while resumed, stops refresh every minute`() = runTest {
        val http = CountingFetcher()
        val vm = vm(live, http)
        val job = launch { vm.runWhileResumed() }
        runCurrent()
        assertEquals(1, http.requests.count { "StopMonitoring" in it.url })
        assertEquals("Market & 4th", vm.state.value!!.transit.single().title)
        advanceTimeBy(60_500)
        assertEquals(2, http.requests.count { "StopMonitoring" in it.url })
        job.cancel()
    }

    private val withWeather = live.copy(
        stops = listOf(StopConfig("a", "SF", "1", "A"), StopConfig("b", "SF", "2", "B"), StopConfig("c", "SF", "3", "C")),
        bart = doorboard.core.model.BartConfig("EMBR", "Embarcadero"),
        location = doorboard.core.settings.WeatherLocation(37.79, -122.40, "Downtown"),
    )

    @Test fun `on wake, transit is fetched before any weather download`() = runTest {
        val http = SlowFetcher(this, transitMs = 3_000)
        val vm = vm(withWeather, http)
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(15_000)
        val weather = http.calls.first { it.source == "weather" }
        val transit = http.calls.filter { it.source != "weather" && !it.isAlert() }.take(4)
        assertEquals(4, transit.size)
        assertTrue("weather started at ${weather.startedAt}, transit finished at ${transit.maxOf { it.finishedAt }}",
            weather.startedAt >= transit.maxOf { it.finishedAt })
        job.cancel()
    }

    @Test fun `stops are requested in parallel, not one after another`() = runTest {
        val http = SlowFetcher(this, transitMs = 3_000)
        val vm = vm(withWeather, http)
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(1_000)
        // All three stops and BART have started within the 200 ms stagger, despite 3 s responses.
        assertEquals(4, http.calls.count { it.source != "weather" && !it.isAlert() })
        job.cancel()
    }

    @Test fun `alerts are fetched only after transit has loaded`() = runTest {
        val http = SlowFetcher(this, transitMs = 3_000)
        val vm = vm(withWeather, http)
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(15_000)
        val alertCalls = http.calls.filter { it.isAlert() }
        val transitDone = http.calls.filter { it.source != "weather" && !it.isAlert() }.take(4).maxOf { it.finishedAt }
        assertTrue("511 alerts and BART advisories requested", alertCalls.size >= 2)
        assertTrue(alertCalls.all { it.startedAt >= transitDone })
        job.cancel()
    }

    @Test fun `weather is not held back forever by a hung transit request`() = runTest {
        val http = SlowFetcher(this, transitMs = 60_000)
        val vm = vm(withWeather, http)
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(11_000)
        assertTrue(http.calls.any { it.source == "weather" })
        job.cancel()
    }

    @Test fun `weather survives a transit settings change such as a new key`() = runTest {
        val settings = MutableStateFlow(withWeather)
        val clock = SchedulerClock(this, start)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val cache = InMemoryBodyCache()
        val http = AllGoodFetcher()
        val vm = BoardViewModel(
            settings,
            TransitRepository(http, limiter, cache, clock, apiKey = { settings.value.sf511Key }),
            BartRepository(http, cache, clock, apiKey = { settings.value.bartKey }),
            limiter, WeatherRepository(http, cache, clock),
            AlertsRepository(http, limiter, cache, clock, sf511Key = { settings.value.sf511Key }, bartKey = { settings.value.bartKey }), clock, zone = { ZoneOffset.UTC },
        )
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(5_000)
        assertTrue("weather shown after wake", vm.state.value!!.weather != null)
        settings.value = settings.value.copy(sf511Key = "new-key")
        advanceTimeBy(2_000)
        assertTrue("weather still shown after the key changed", vm.state.value!!.weather != null)
        job.cancel()
    }

    @Test fun `a fresh stop fetch is recorded for learning last and first trips`() = runTest {
        val storage = doorboard.core.transit.InMemoryServiceHoursStorage()
        val clock = SchedulerClock(this, start)
        val limiter = Sf511Throttle(InMemoryThrottleStore(), clock)
        val cache = InMemoryBodyCache()
        val http = CountingFetcher()
        val settings = live.copy(stops = listOf(StopConfig("a", "SF", "40001", "Oak St", lines = listOf("12", "27"))))
        val vm = BoardViewModel(
            MutableStateFlow(settings),
            TransitRepository(http, limiter, cache, clock, apiKey = { "k" }),
            BartRepository(http, cache, clock, apiKey = { "p" }),
            limiter, WeatherRepository(http, cache, clock),
            AlertsRepository(http, limiter, cache, clock, sf511Key = { "k" }, bartKey = { "p" }), clock,
            zone = { ZoneOffset.UTC }, hoursStore = storage,
        )
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(2_000)
        assertEquals(setOf("SF:40001:12", "SF:40001:27"), storage.load().lines.keys)
        job.cancel()
    }

    @Test fun `a low remaining count from 511 slows refreshes to every three minutes`() = runTest {
        val http = object : HttpFetcher {
            val stopRequests = mutableListOf<Long>()
            override suspend fun get(request: HttpRequest): HttpResult {
                if ("StopMonitoring" in request.url) stopRequests += testScheduler.currentTime
                return HttpResult.Ok(200, EMPTY_STOP, rateLimitRemaining = 15)
            }
        }
        val vm = vm(live, http)
        val job = launch { vm.runWhileResumed() }
        advanceTimeBy(7 * 60_000 + 500)
        // Fetched at 0, 3 and 6 minutes rather than every minute.
        assertEquals(3, http.stopRequests.size)
        job.cancel()
    }

    @Test fun `nothing is fetched after the screen turns off`() = runTest {
        val http = CountingFetcher()
        val vm = vm(live, http)
        val job = launch { vm.runWhileResumed() }
        runCurrent()
        job.cancel() // repeatOnLifecycle cancels this when the Activity pauses.
        val before = http.requests.size
        advanceTimeBy(10 * 60_000)
        assertEquals(before, http.requests.size)
    }
}
