package doorboard.app.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.core.model.HourForecast
import doorboard.core.model.WeatherPanel
import doorboard.core.weather.WeatherCodes
import kotlin.math.roundToInt

@Composable
fun WeatherSection(panel: WeatherPanel, use24h: Boolean, modifier: Modifier = Modifier, onAlertsClick: () -> Unit = {}, onExpand: (() -> Unit)? = null) {
    val hasAlerts = panel.alerts.isNotEmpty()
    // One colour per kind of alert: orange for NWS advisories, blue for rain; striped when both.
    val alertColors = panel.alerts.alertColors()
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onExpand != null) Modifier.clickable(onClick = onExpand) else Modifier)
            .background(BoardColors.Surface, RoundedCornerShape(12.dp))
            // Rain soon: a blue outline and a blue ⓘ, so it's noticed without a banner.
            .stripedBorder(alertColors, width = 2.dp, corner = 12.dp, segment = 28.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        // Line 1: now.
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeatherGlyph(WeatherCodes.icon(panel.current.weatherCode), panel.current.isDay, Modifier.size(44.dp))
            Text("${panel.current.temperature.roundToInt()}°", style = BoardType.BigTemp, color = BoardColors.TextPrimary, modifier = Modifier.padding(start = 6.dp))
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(panel.conditionText, style = BoardType.Label, color = BoardColors.TextPrimary)
                Text(
                    "Feels ${panel.current.apparentTemperature.roundToInt()}° · H ${panel.high.roundToInt()}° L ${panel.low.roundToInt()}°",
                    style = BoardType.Small,
                    color = BoardColors.TextSecondary,
                )
            }
            if (hasAlerts) AlertIcon(onClick = onAlertsClick, colors = alertColors)
        }
        // Line 2: summaries, with the rain jacket chip when it's needed.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(panel.precipSummary, style = BoardType.Small.copy(fontWeight = FontWeight.Medium), color = BoardColors.TextPrimary)
                Text(panel.windSummary, style = BoardType.Small, color = BoardColors.TextSecondary)
            }
            // Chips stack on the right of the summaries, so they never squeeze the lines above or below.
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (panel.showRainJacket) Pill("Bring a rain jacket", BoardColors.Rain, Color.Black)
                panel.uvAlert?.let { Pill("UV $it", BoardColors.Sun, Color.Black) }
            }
        }

        // Hourly strip.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            panel.hours.forEach { hour ->
                HourColumn(hour, panel.windyGustThreshold, use24h, Modifier.weight(1f))
            }
        }

        // Sun times and UV.
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val sun = listOfNotNull(
                panel.sunrise?.let { "Sunrise ${formatClock(it.toLocalTime(), use24h)}" },
                panel.sunset?.let { "Sunset ${formatClock(it.toLocalTime(), use24h)}" },
            ).joinToString("  ·  ")
            Text(sun, style = BoardType.Tiny, color = BoardColors.TextMuted, maxLines = 1, modifier = Modifier.weight(1f))
            Text("% chance of rain", style = BoardType.Tiny, color = BoardColors.Rain)
            Text("  ·  ", style = BoardType.Tiny, color = BoardColors.TextMuted)
            Text("wind ${panel.units.speed}", style = BoardType.Tiny, color = BoardColors.WindText)
        }
    }
}

@Composable
private fun HourColumn(hour: HourForecast, windyThreshold: Double, use24h: Boolean, modifier: Modifier) {
    val windy = hour.windGust >= windyThreshold
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatHour(hour.time.toLocalTime(), use24h), style = BoardType.Tiny, color = BoardColors.TextSecondary)
        WeatherGlyph(WeatherCodes.icon(hour.weatherCode), hour.isDay, Modifier.padding(vertical = 2.dp).size(24.dp))
        Text("${hour.temperature.roundToInt()}°", style = BoardType.HourTemp, color = BoardColors.TextPrimary)
        // Rain chance first (it matters more), then wind; colours match the key below the strip.
        Text(
            "${hour.precipProbability}",
            style = BoardType.Small.copy(fontWeight = if (hour.precipProbability >= 30) FontWeight.Bold else FontWeight.Normal),
            color = if (hour.precipProbability >= 30) BoardColors.Rain else BoardColors.RainDim,
        )
        Text(
            hour.windSpeed.roundToInt().toString(),
            style = BoardType.Small.copy(fontWeight = if (windy) FontWeight.Bold else FontWeight.Normal),
            color = if (windy) BoardColors.Windy else BoardColors.WindText,
        )
    }
}
