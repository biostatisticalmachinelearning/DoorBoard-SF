package doorboard.app.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.core.model.Severity
import doorboard.core.model.UnitSystem
import doorboard.core.model.WeatherPanel
import doorboard.core.weather.ExpandedWeather
import doorboard.core.weather.WeatherCodes
import doorboard.core.weather.WindInfo
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The weather card, tapped open over the board: now in detail, rain in the next two hours, the next
 * 24 hours, the week, the sun, and any alerts in full. A tap anywhere closes it.
 */
@Composable
fun ExpandedWeatherCard(
    panel: WeatherPanel,
    detail: ExpandedWeather,
    zone: ZoneId,
    use24h: Boolean,
    onDismiss: () -> Unit,
    onAlertsClick: () -> Unit,
) {
    val dismiss = remember { MutableInteractionSource() }
    val u = detail.units
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = dismiss, indication = null, onClick = onDismiss)
            .padding(12.dp),
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(BoardColors.Surface, RoundedCornerShape(14.dp))
                .border(1.dp, BoardColors.SurfaceRaised, RoundedCornerShape(14.dp))
                .verticalScrollbar(scroll, inset = 6.dp, endInset = 5.dp)
                .verticalScroll(scroll)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Now
            Row(verticalAlignment = Alignment.CenterVertically) {
                WeatherGlyph(WeatherCodes.icon(panel.current.weatherCode), panel.current.isDay, Modifier.size(52.dp))
                Text("${panel.current.temperature.roundToInt()}°", style = BoardType.BigTemp, color = BoardColors.TextPrimary, modifier = Modifier.padding(start = 8.dp))
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(panel.conditionText, style = BoardType.Label, color = BoardColors.TextPrimary)
                    Text("H ${panel.high.roundToInt()}° L ${panel.low.roundToInt()}°", style = BoardType.Small, color = BoardColors.TextSecondary)
                }
                if (panel.alerts.any { it.severity != Severity.INFO }) AlertIcon(onClick = onAlertsClick, colors = panel.alerts.alertColors())
            }
            NowGrid(detail, u)

            Section("Rain, next 12 hours") {
                Text(detail.rainSummary, style = BoardType.Label, color = BoardColors.TextPrimary)
                detail.nowcast?.let { Text(it, style = BoardType.Small.copy(fontWeight = FontWeight.SemiBold), color = BoardColors.Rain) }
                // Bars only when some hour has a chance of rain; a dry stretch is just the sentence.
                if (detail.rainHours.any { it.precipProbability > 0 }) RainChanceBars(detail, use24h)
                if (detail.rainTotal > 0.0) Text("About ${amount(detail.rainTotal, u)} expected in total", style = BoardType.Small, color = BoardColors.TextSecondary)
            }

            Section("Next 24 hours") { HourStrip(detail, u, use24h) }

            Section("This week") { WeekList(detail, u) }

            detail.sun?.let { sun ->
                Section("Sun") {
                    Text("Sunrise ${formatClock(sun.sunrise.toLocalTime(), use24h)}  ·  Sunset ${formatClock(sun.sunset.toLocalTime(), use24h)}", style = BoardType.Label, color = BoardColors.TextPrimary)
                    sun.daylight?.let { d ->
                        val change = sun.changeFromYesterday?.let { c ->
                            val m = (abs(c.seconds) / 60.0).roundToInt()
                            when {
                                m == 0 -> ", about the same as yesterday"
                                c.isNegative -> ", $m min shorter than yesterday"
                                else -> ", $m min longer than yesterday"
                            }
                        }.orEmpty()
                        Text("${hm(d)} of daylight$change", style = BoardType.Small, color = BoardColors.TextSecondary)
                    }
                }
            }

            val alerts = panel.alerts.filter { it.severity != Severity.INFO }
            if (alerts.isNotEmpty()) {
                Section("Alerts") {
                    alerts.forEach { a ->
                        Text(a.title, style = BoardType.Label.copy(fontWeight = FontWeight.Bold), color = a.severity.alertColor())
                        a.detail?.takeIf { it.isNotBlank() }?.let { Text(it, style = BoardType.Small, color = BoardColors.TextSecondary) }
                    }
                }
            }
            Text("Tap anywhere to close", style = BoardType.Tiny, color = BoardColors.TextMuted)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Gray like the labels above, so a heading reads as the start of a new section, not as a value.
        Text(title, style = BoardType.Label.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp), color = BoardColors.TextSecondary)
        content()
    }
}

/** Now in detail, as label/value pairs in two columns. */
@Composable
private fun NowGrid(d: ExpandedWeather, u: UnitSystem) {
    val n = d.now
    val items = buildList {
        add("Feels like" to "${n.feelsLike.roundToInt()}°")
        n.humidity?.let { add("Humidity" to "$it%") }
        n.dewPoint?.let { add("Dew point" to "${it.roundToInt()}°") }
        n.cloudCover?.let { add("Cloud cover" to "$it%") }
        n.visibilityMeters?.let { add("Visibility" to (if (n.fog) "Fog · " else "") + distance(it, u)) }
        n.uvIndex?.let { add("UV index" to "${it.roundToInt()}") }
        n.aqi?.let { add("Air quality" to "$it · ${aqiWord(it)}") }
    }
    // Each label sits right above its value, two to a row, so nothing is far from its number.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Text("Wind", style = BoardType.Small, color = BoardColors.TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                WindArrow(n.wind.fromDegrees, Modifier.size(16.dp))
                Text(" " + windText(n.wind, u), style = BoardType.Label, color = BoardColors.TextPrimary)
            }
        }
        items.chunked(2).forEach { pair ->
            Row {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = BoardType.Small, color = BoardColors.TextSecondary)
                        Text(value, style = BoardType.Label, color = if (label == "Visibility" && n.fog) BoardColors.Sun else BoardColors.TextPrimary)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Twelve hourly bars of rain chance (bright from 30%), the chance above each from 10%, a time every 3 hours. */
@Composable
private fun RainChanceBars(d: ExpandedWeather, use24h: Boolean) {
    Row(Modifier.fillMaxWidth().height(86.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        d.rainHours.forEachIndexed { i, h ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (h.precipProbability >= 10) "${h.precipProbability}" else "", style = BoardType.Tiny, color = if (h.precipProbability >= 30) BoardColors.Rain else BoardColors.RainDim, maxLines = 1)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    val f = (h.precipProbability / 100f).coerceIn(0f, 1f)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(if (f > 0f) maxOf(f, 0.04f) else 0.03f)
                            .background(
                                when {
                                    h.precipProbability >= 30 -> BoardColors.Rain
                                    h.precipProbability > 0 -> BoardColors.RainDim
                                    else -> BoardColors.SurfaceRaised
                                },
                                RoundedCornerShape(3.dp),
                            ),
                    )
                }
                Text(if (i % 3 == 0) formatHour(h.time.toLocalTime(), use24h) else "", style = BoardType.Tiny, color = BoardColors.TextMuted, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The next 24 hours, scrolling sideways. */
@Composable
private fun HourStrip(d: ExpandedWeather, u: UnitSystem, use24h: Boolean) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        d.hours.forEach { h ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatHour(h.time.toLocalTime(), use24h), style = BoardType.Tiny, color = BoardColors.TextSecondary)
                WeatherGlyph(WeatherCodes.icon(h.weatherCode), h.isDay, Modifier.padding(vertical = 2.dp).size(26.dp))
                Text("${h.temperature.roundToInt()}°", style = BoardType.HourTemp, color = BoardColors.TextPrimary)
                Text("feels ${h.feelsLike.roundToInt()}°", style = BoardType.Tiny, color = BoardColors.TextMuted)
                Text("${h.precipProbability}%", style = BoardType.Small.copy(fontWeight = if (h.precipProbability >= 30) FontWeight.Bold else FontWeight.Normal), color = if (h.precipProbability >= 30) BoardColors.Rain else BoardColors.RainDim)
                Text(if (h.precipAmount > 0) amount(h.precipAmount, u) else " ", style = BoardType.Tiny, color = BoardColors.Rain)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WindArrow(h.wind.fromDegrees, Modifier.size(11.dp))
                    Text(" ${h.wind.speed.roundToInt()}", style = BoardType.Small, color = BoardColors.WindText)
                }
                Text(h.uvIndex?.takeIf { h.isDay && it >= 1 }?.let { "UV ${it.roundToInt()}" } ?: " ", style = BoardType.Tiny, color = BoardColors.Sun)
            }
        }
    }
}

/** One row per day: name, icon, low–high bar across the week's range, rain, wind. */
@Composable
private fun WeekList(d: ExpandedWeather, u: UnitSystem) {
    val lo = d.days.minOfOrNull { it.low } ?: return
    val hi = d.days.maxOf { it.high }
    val span = (hi - lo).coerceAtLeast(1.0)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        d.days.forEachIndexed { i, day ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dayName(day.date, i), style = BoardType.Label, color = BoardColors.TextPrimary, modifier = Modifier.width(56.dp))
                WeatherGlyph(WeatherCodes.icon(day.weatherCode), true, Modifier.size(24.dp))
                Text("${day.low.roundToInt()}°", style = BoardType.Small, color = BoardColors.TextSecondary, modifier = Modifier.padding(start = 8.dp).width(32.dp))
                Box(Modifier.weight(1f).height(6.dp).background(BoardColors.SurfaceRaised, RoundedCornerShape(3.dp))) {
                    val start = ((day.low - lo) / span).toFloat()
                    val end = ((day.high - lo) / span).toFloat()
                    Row(Modifier.fillMaxSize()) {
                        if (start > 0f) Spacer(Modifier.weight(start))
                        Box(Modifier.weight((end - start).coerceAtLeast(0.02f)).fillMaxHeight().background(BoardColors.Sun, RoundedCornerShape(3.dp)))
                        if (end < 1f) Spacer(Modifier.weight(1f - end))
                    }
                }
                Text("${day.high.roundToInt()}°", style = BoardType.Small, color = BoardColors.TextPrimary, modifier = Modifier.padding(start = 6.dp).width(32.dp))
                Column(Modifier.width(78.dp), horizontalAlignment = Alignment.End) {
                    val p = day.precipProbability ?: 0
                    Text("$p%" + (day.precipSum?.takeIf { it > 0 }?.let { " · ${amount(it, u)}" } ?: ""), style = BoardType.Small, color = if (p >= 30) BoardColors.Rain else BoardColors.RainDim, maxLines = 1)
                    if (day.windy) Text("windy" + (day.windFrom?.let { " $it" } ?: ""), style = BoardType.Tiny, color = BoardColors.Windy)
                }
            }
        }
    }
}

/** An arrow pointing where the wind blows to (it comes from [fromDegrees]). */
@Composable
private fun WindArrow(fromDegrees: Int?, modifier: Modifier) {
    if (fromDegrees == null) return
    Canvas(modifier) {
        rotate(fromDegrees + 180f) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w / 2, 0f)
                lineTo(w * 0.85f, h * 0.55f)
                lineTo(w * 0.58f, h * 0.45f)
                lineTo(w * 0.58f, h)
                lineTo(w * 0.42f, h)
                lineTo(w * 0.42f, h * 0.45f)
                lineTo(w * 0.15f, h * 0.55f)
                close()
            }
            drawPath(p, BoardColors.WindText)
        }
    }
}

private fun windText(w: WindInfo, u: UnitSystem): String {
    val base = "${w.compass ?: ""} ${w.speed.roundToInt()} ${u.speed}".trim()
    val gust = if (w.gust > w.speed + 3) ", gusts ${w.gust.roundToInt()}" else ""
    return base + gust + (w.note?.let { " · $it" } ?: "")
}

private fun distance(meters: Double, u: UnitSystem): String =
    if (u == UnitSystem.IMPERIAL) {
        val mi = meters / 1609.34
        if (mi < 10) "%.1f mi".format(mi) else "${mi.roundToInt()} mi"
    } else {
        val km = meters / 1000
        if (km < 10) "%.1f km".format(km) else "${km.roundToInt()} km"
    }

private fun amount(v: Double, u: UnitSystem): String =
    if (u == UnitSystem.IMPERIAL) "%.2f in".format(v) else "%.1f mm".format(v)

private fun aqiWord(aqi: Int) = when {
    aqi <= 50 -> "good"
    aqi <= 100 -> "moderate"
    aqi <= 150 -> "unhealthy for sensitive groups"
    aqi <= 200 -> "unhealthy"
    aqi <= 300 -> "very unhealthy"
    else -> "hazardous"
}

private fun dayName(date: LocalDate, index: Int) =
    if (index == 0) "Today" else date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

private fun hm(d: Duration) = "${d.toHours()} h ${d.toMinutes() % 60} min"
