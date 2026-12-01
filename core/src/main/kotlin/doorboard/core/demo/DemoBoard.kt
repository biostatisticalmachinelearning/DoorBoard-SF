package doorboard.core.demo

import doorboard.core.model.Arrival
import doorboard.core.model.Banner
import doorboard.core.model.BoardState
import doorboard.core.model.CurrentWeather
import doorboard.core.model.DepartureGroup
import doorboard.core.model.FooterInfo
import doorboard.core.model.HourForecast
import doorboard.core.model.LineDepartures
import doorboard.core.model.Severity
import doorboard.core.model.TimeSource
import doorboard.core.model.TransitCard
import doorboard.core.model.UnitSystem
import doorboard.core.model.WeatherPanel
import doorboard.core.weather.WeatherCodes
import doorboard.core.weather.WeatherSummary
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Realistic, deterministic fake data for every card and banner.
 * Used for "Try demo mode", Compose previews and README screenshots.
 * Stop names are fictional on purpose: never put a real person's home stops here.
 */
object DemoBoard {
    private const val BART_YELLOW = "#FFFF33"
    private const val BART_RED = "#FF0000"
    private const val BART_BLUE = "#0099CC"
    private const val BART_GREEN = "#339933"

    fun build(now: Instant, zone: ZoneId): BoardState {
        fun live(vararg minutes: Long) = minutes.map { Arrival(now.plusSeconds(it * 60 + 20), TimeSource.LIVE) }
        fun sched(vararg minutes: Long) = minutes.map { Arrival(now.plusSeconds(it * 60), TimeSource.SCHEDULED) }

        val resumeAt = now.atZone(zone).toLocalDate().plusDays(1).atTime(LocalTime.of(5, 12)).atZone(zone).toInstant()

        val northbound = TransitCard(
            id = "demo-1",
            title = "Main St & 3rd Ave",
            subtitle = "Northbound",
            walkMinutes = 3,
            groups = listOf(
                DepartureGroup(
                    title = null,
                    lines = listOf(
                        LineDepartures("22", "22", "Downtown", arrivals = live(2, 11, 19)),
                        LineDepartures("5R", "5R", "Ferry Building", arrivals = live(6) + sched(21, 36)),
                    ),
                ),
            ),
            fetchedAt = now,
            alerts = listOf(
                Banner(Severity.WARNING, "22 detour via 5th St between Main & Oak", detail = "Board at Main & 5th until further notice. The stop at Main & 3rd is closed for construction.", badge = "22"),
                Banner(Severity.ADVISORY, "Expect crowding on weekend service", detail = "Agency-wide notice."),
            ),
        )
        val southbound = TransitCard(
            id = "demo-2",
            title = "Main St & 3rd Ave",
            subtitle = "Southbound",
            walkMinutes = 3,
            groups = listOf(
                DepartureGroup(
                    title = null,
                    lines = listOf(
                        LineDepartures("22", "22", "Ocean Beach", arrivals = sched(8, 23, 38)),
                        LineDepartures(
                            "5R", "5R", "Hillside",
                            arrivals = listOf(Arrival(now.plusSeconds(14 * 60 + 20), TimeSource.LIVE, isLastOfDay = true)),
                        ),
                    ),
                ),
            ),
            fetchedAt = now,
        )
        val crosstown = TransitCard(
            id = "demo-3",
            title = "Oak St & Main St",
            subtitle = "Inbound",
            walkMinutes = 5,
            groups = listOf(
                DepartureGroup(
                    title = null,
                    lines = listOf(
                        LineDepartures("8", "8", "Hilltop", arrivals = live(4, 24)),
                        LineDepartures("31", "31", "Civic Center", arrivals = emptyList(), resumesAt = resumeAt, ended = true),
                    ),
                ),
            ),
            fetchedAt = now,
        )
        val bart = TransitCard(
            id = "demo-bart",
            title = "BART · Demo Station",
            walkMinutes = 6,
            groups = listOf(
                DepartureGroup(
                    title = "North",
                    lines = listOf(
                        LineDepartures("ANTC", "", "Antioch", BART_YELLOW, live(3, 18, 33)),
                        LineDepartures("RICH", "", "Richmond", BART_RED, live(9, 29)),
                    ),
                ),
                DepartureGroup(
                    title = "South",
                    lines = listOf(
                        LineDepartures("SFIA", "", "SF Airport", BART_YELLOW, live(5, 20, 35)),
                        LineDepartures("DALY", "", "Daly City", BART_BLUE, live(12, 32)),
                        LineDepartures("BERY", "", "Berryessa", BART_GREEN, live(16)),
                    ),
                ),
            ),
            fetchedAt = now,
            alerts = listOf(Banner(Severity.ADVISORY, "Expect 15-minute delays after 9pm on weeknights for track work.")),
        )

        return BoardState(
            now = now,
            zone = zone,
            isDemo = true,
            banners = emptyList(),
            transit = listOf(northbound, southbound, crosstown, bart),
            weather = weather(now, zone),
            footer = FooterInfo(
                updatedAt = now,
                isStale = false,
                quotaUsed = 12,
                quotaLimit = 60,
                credits = "Demo data",
            ),
        )
    }

    private fun weather(now: Instant, zone: ZoneId): WeatherPanel {
        val firstHour = now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val temps = listOf(54, 55, 57, 59, 61, 62, 61, 60, 58, 57, 56, 55)
        val rain = listOf(0, 5, 10, 15, 30, 55, 70, 60, 35, 15, 10, 5)
        val codes = listOf(2, 2, 3, 3, 3, 61, 95, 80, 3, 2, 1, 0)
        val wind = listOf(6, 7, 9, 12, 15, 18, 22, 20, 16, 12, 9, 7)
        val gust = listOf(10, 12, 15, 18, 24, 29, 34, 30, 24, 18, 14, 11)
        val hours = (0 until 12).map { i ->
            val t = firstHour.plusHours(i.toLong())
            HourForecast(
                time = t,
                temperature = temps[i].toDouble(),
                precipProbability = rain[i],
                precipAmount = if (rain[i] >= 50) 0.04 else 0.0,
                weatherCode = codes[i],
                windSpeed = wind[i].toDouble(),
                windGust = gust[i].toDouble(),
                isDay = t.hour in 7..16,
            )
        }
        val current = CurrentWeather(
            temperature = 54.0,
            apparentTemperature = 50.0,
            weatherCode = 2,
            windSpeed = 6.0,
            windGust = 10.0,
            isDay = firstHour.hour in 7..16,
        )
        val date = firstHour.toLocalDate()
        return WeatherPanel(
            units = UnitSystem.IMPERIAL,
            current = current,
            conditionText = WeatherCodes.description(current.weatherCode, current.isDay),
            high = 62.0,
            low = 51.0,
            precipSummary = WeatherSummary.precip(hours, firstHour),
            windSummary = WeatherSummary.wind(hours, UnitSystem.IMPERIAL, 25.0),
            showRainJacket = WeatherSummary.rainJacket(hours, 30, UnitSystem.IMPERIAL),
            uvAlert = null,
            hours = hours,
            sunrise = date.atTime(7, 1),
            sunset = date.atTime(16, 52),
            windyGustThreshold = 25.0,
            alerts = listOf(
                Banner(Severity.ADVISORY, "Wind Advisory", "Southwest winds 20 to 30 mph with gusts up to 45 mph this afternoon.\n\nSecure outdoor objects."),
                Banner(Severity.INFO, "Rain starting in ~20 min"),
            ),
        )
    }
}
