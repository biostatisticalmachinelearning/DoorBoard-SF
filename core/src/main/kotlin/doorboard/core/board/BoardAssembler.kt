package doorboard.core.board

import doorboard.core.alerts.AirQuality
import doorboard.core.alerts.AlertMatcher
import doorboard.core.alerts.NwsAlert
import doorboard.core.alerts.NwsAlerts
import doorboard.core.alerts.BartAdvisories
import doorboard.core.alerts.BartAdvisory
import doorboard.core.alerts.TransitAlert
import doorboard.core.bart.BartEtd
import doorboard.core.model.Banner
import doorboard.core.model.BoardState
import doorboard.core.model.FooterInfo
import doorboard.core.model.Forecast
import doorboard.core.model.Severity
import doorboard.core.model.TransitCard
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.Fetched
import doorboard.core.settings.Settings
import doorboard.core.sf511.StopPrediction
import doorboard.core.transit.BartCardBuilder
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursLearner
import doorboard.core.transit.StopCardBuilder
import doorboard.core.weather.WeatherPanelBuilder
import doorboard.core.weather.WeatherSummary
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The latest result per source; null means "not loaded yet". */
data class BoardInputs(
    val stops: Map<String, Fetched<List<StopPrediction>>>,
    val bart: Fetched<BartEtd>?,
    val quotaUsed: Int,
    val weather: Fetched<Forecast>? = null,
    /** 511 alerts per agency id. */
    val transitAlerts: Map<String, Fetched<List<TransitAlert>>> = emptyMap(),
    val bartAdvisories: Fetched<List<BartAdvisory>>? = null,
    /** What the board has learned about each line's last and first trips. */
    val serviceHours: ServiceHours = ServiceHours(),
    val nwsAlerts: Fetched<List<NwsAlert>>? = null,
    val airQuality: Fetched<AirQuality>? = null,
    /** Today's BART schedule for the configured station. */
    val bartSchedule: doorboard.core.bart.BartStationSchedule? = null,
    /** Published timetables per agency id, cut to the user's stops (current and upcoming). */
    val schedules: Map<String, List<doorboard.core.schedule.StopSchedule>> = emptyMap(),
)

/** Pure: settings + latest fetch results + time → what the board shows. */
object BoardAssembler {
    val STALE_AFTER: Duration = Duration.ofMinutes(3)
    private const val LOADING = "Loading…"

    private val noKeyNotice = Banner(Severity.INFO, "Add your 511 key to see live times", "Long-press ⚙ at the top right for settings. Keys are free at 511.org/open-data/token.")
    private val rejectedKeyNotice = Banner(Severity.INFO, "511 rejected the API key", "Check it in settings (long-press ⚙ at the top right).")

    /** A notice about this card's data (key or 511 limit), shown first behind its ⓘ. */
    private fun statusNotice(f: Fetched<*>?, quotaNotice: Banner?): Banner? = when {
        f == null -> null
        f.status == FetchStatus.NO_KEY -> noKeyNotice
        f.httpCode == 401 || f.httpCode == 403 -> rejectedKeyNotice
        f.status == FetchStatus.QUOTA_LIMITED -> quotaNotice
        else -> null
    }

    /** Why a card has nothing to show yet. */
    private fun noDataNotice(f: Fetched<*>?): String = when (f?.status) {
        null -> LOADING
        FetchStatus.NO_KEY -> "Needs a 511 key"
        FetchStatus.QUOTA_LIMITED -> "Waiting for the 511 hourly limit"
        FetchStatus.FAILED -> if (f.httpCode != null) "Couldn't load (HTTP ${f.httpCode})" else "Couldn't connect"
        else -> LOADING
    }

    fun assemble(settings: Settings, inputs: BoardInputs, now: Instant, zone: ZoneId): BoardState {
        fun stale(f: Fetched<*>?) = f?.fetchedAt?.let { Duration.between(it, now) > STALE_AFTER } ?: false

        // 511's hourly limit: one notice text for every limited card (so merged cards show it once).
        val quotaNotice = inputs.stops.values.filter { it.status == FetchStatus.QUOTA_LIMITED }.mapNotNull { it.retryIn }.maxOrNull()?.let { wait ->
            Banner(
                Severity.INFO,
                "Next update in ${wait.toMinutes().coerceAtLeast(1)} min",
                "511 refused a request (its hourly limit), so DoorBoard is waiting before asking again. These are the last times received; they keep counting down.",
            )
        }
        val stopCards = settings.stops.map { config ->
            val f = inputs.stops[config.id]
            val card = StopCardBuilder.build(
                config, f?.data.orEmpty(), f?.fetchedAt, now, isStale = stale(f),
                hours = { line ->
                    val scheduled = inputs.schedules[config.agency].orEmpty()
                        .firstOrNull { it.covers(now.atZone(zone).toLocalDate()) }
                        ?.state(config.stopCode, line, now, zone)
                    ServiceHoursLearner.status(inputs.serviceHours, ServiceHours.key(config.agency, config.stopCode, line), now, zone, scheduled)
                },
                zone = zone,
            )
            val withNotice = if (f?.data == null) card.copy(notice = noDataNotice(f)) else card
            val advisories = if (settings.transitAlerts) AlertMatcher.forStop(inputs.transitAlerts[config.agency]?.data.orEmpty(), config, now) else emptyList()
            withNotice.copy(alerts = listOfNotNull(statusNotice(f, quotaNotice)) + advisories)
        }
        val bartCard: TransitCard? = settings.bart?.let { config ->
            val f = inputs.bart
            val estimates = f?.data?.estimates.orEmpty()
            val card = BartCardBuilder.build(
                config, f?.data, f?.fetchedAt, now, isStale = stale(f), zone = zone,
                hours = { lineId ->
                    // lineId is "<destination abbreviation>:<colour>"; the live estimates give its platform and name.
                    val est = estimates.firstOrNull { BartCardBuilder.lineIdOf(it) == lineId }
                    val scheduled = est?.let { inputs.bartSchedule?.state(it.platform, it.hexColor, it.destination, now) }
                    ServiceHoursLearner.status(inputs.serviceHours, ServiceHours.key("BART", config.station, lineId), now, zone, scheduled)
                },
            )
            val withNotice = if (f?.data == null) card.copy(notice = noDataNotice(f)) else card
            val alerts = if (settings.transitAlerts) BartAdvisories.forCard(inputs.bartAdvisories?.data.orEmpty(), config) else emptyList()
            withNotice.copy(alerts = alerts, compactBart = settings.compactBart)
        }
        val transit = stopCards + listOfNotNull(bartCard)

        val results = inputs.stops.values.toList()
        val nwsSplit = NwsAlerts.split(inputs.nwsAlerts?.data.orEmpty(), now)
        // Only use a forecast for the configured location and units.
        val forecast = inputs.weather?.data?.takeIf { settings.location != null && it.units == settings.units }
        val banners = buildList {
            // NWS Severe/Extreme alerts and bad air get real banners; the rest sit behind ⓘ icons.
            if (settings.location != null && settings.weatherAlerts) addAll(nwsSplit.banners)
            if (settings.location != null) inputs.airQuality?.data?.banner(settings.aqiThreshold)?.let { add(it) }
            if (settings.location == null) add(Banner(Severity.INFO, "Set a weather location to see the forecast", "Long-press ⚙ in the corner for settings"))
            settings.pinnedNote.trim().takeIf { it.isNotEmpty() }?.let { add(Banner(Severity.INFO, it)) }
        }

        val loaded = (results + listOfNotNull(inputs.bart)).mapNotNull { it.fetchedAt }
        return BoardState(
            now = now,
            zone = zone,
            isDemo = false,
            banners = banners,
            transit = transit,
            weather = forecast?.let { f ->
                val local = now.atZone(runCatching { ZoneId.of(f.timezone) }.getOrDefault(zone)).toLocalDateTime()
                val nowcast = WeatherSummary.nowcast(f.quarterHours, local, f.units)
                val nwsItems = if (settings.weatherAlerts) nwsSplit.cardItems else emptyList()
                WeatherPanelBuilder.build(f, settings, now)?.copy(alerts = nwsItems + listOfNotNull(nowcast?.let { Banner(Severity.INFO, it) }))
            },
            weatherDetail = forecast?.let { f -> doorboard.core.weather.ExpandedWeatherBuilder.build(f, now, settings.windyGust, inputs.airQuality?.data) },
            footer = FooterInfo(
                updatedAt = loaded.minOrNull(),
                isStale = transit.any { it.isStale },
                quotaUsed = inputs.quotaUsed,
                quotaLimit = 60,
                credits = "Data: 511.org · BART · Open-Meteo.com",
            ),
        )
    }
}
