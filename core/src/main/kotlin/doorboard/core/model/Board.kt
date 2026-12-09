package doorboard.core.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Banner colours, most severe first. */
enum class Severity {
    /** Red: a transit alert on your line, an NWS warning. */
    WARNING,

    /** Amber: advisories, bad air, rain starting soon. */
    ADVISORY,

    /** Neutral: reminders and the pinned note. */
    INFO,
}

data class Banner(
    val severity: Severity,
    val title: String,
    val detail: String? = null,
    /** Optional route badge shown at the start, e.g. "14". */
    val badge: String? = null,
)

/** Everything the weather section needs, already summarised for display. */
data class WeatherPanel(
    val units: UnitSystem,
    val current: CurrentWeather,
    val conditionText: String,
    val high: Double,
    val low: Double,
    /** e.g. "Chance of rain 3–6p" or "No rain expected". */
    val precipSummary: String,
    /** e.g. "Wind 8–22 mph, gusts to 30 around 4p". */
    val windSummary: String,
    val showRainJacket: Boolean,
    /** Today's max UV when it is at or over the threshold and still daylight, else null. */
    val uvAlert: Int?,
    val hours: List<HourForecast>,
    val sunrise: LocalDateTime?,
    val sunset: LocalDateTime?,
    val windyGustThreshold: Double,
    /** Shown behind a blue ⓘ on the weather card, e.g. "Rain starting in ~20 min". */
    val alerts: List<Banner> = emptyList(),
)

data class BikeShareCard(
    val stationName: String,
    val classicBikes: Int,
    val eBikes: Int,
    val openDocks: Int,
)

data class FooterInfo(
    val updatedAt: Instant?,
    val isStale: Boolean,
    val quotaUsed: Int,
    val quotaLimit: Int,
    val credits: String,
)

/** The complete, display-ready state of the board. */
data class BoardState(
    val now: Instant,
    val zone: ZoneId,
    val isDemo: Boolean,
    val banners: List<Banner>,
    val transit: List<TransitCard>,
    val bikeShare: BikeShareCard? = null,
    val weather: WeatherPanel?,
    val footer: FooterInfo,
    /** Everything the expanded weather card shows (tap the weather card). */
    val weatherDetail: doorboard.core.weather.ExpandedWeather? = null,
)
