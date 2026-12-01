package doorboard.app.ui.board

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import doorboard.app.DeviceStatus
import doorboard.app.ui.theme.BoardColors
import doorboard.app.ui.theme.BoardType
import doorboard.app.ui.theme.DoorBoardTheme
import doorboard.core.demo.DemoBoard
import doorboard.core.model.Banner
import doorboard.core.model.BoardState
import doorboard.core.model.FooterInfo
import doorboard.core.model.Severity
import doorboard.core.model.TransitCard
import doorboard.core.transit.CardLayout
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_BANNERS = 3

@Composable
fun BoardScreen(
    state: BoardState,
    device: DeviceStatus,
    use24h: Boolean,
    onOpenSettings: () -> Unit,
) {
    var openAlerts by remember { mutableStateOf<TransitCard?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(BoardColors.Background)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Header(state, device, use24h)
            BannerStack(state.banners)
            val scroll = rememberScrollState()
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val cards = remember(state.transit) { CardLayout.mergeSameTitle(state.transit) }
                    cards.forEach { card -> TransitCardView(card, state.now, state.zone, use24h, onAlertsClick = { openAlerts = card }) }
                }
                if (scroll.value < scroll.maxValue) MoreBelowHint(Modifier.align(Alignment.BottomCenter))
            }
            state.weather?.let { WeatherSection(it, use24h) }
            Footer(state.footer, state.zone, use24h, onOpenSettings)
        }
        openAlerts?.let { card -> AdvisoryPopup(card, onDismiss = { openAlerts = null }) }
    }
}

/**
 * A card's service advisories in a red box over the board: the most pertinent first, then
 * system-wide notices. A tap anywhere closes it.
 */
@Composable
private fun AdvisoryPopup(card: TransitCard, onDismiss: () -> Unit) {
    val dismiss = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = dismiss, indication = null, onClick = onDismiss)
            .padding(16.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(BoardColors.AlertBoxBg, RoundedCornerShape(14.dp))
                .border(2.dp, BoardColors.AlertRed, RoundedCornerShape(14.dp))
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(card.title, style = BoardType.CardTitle.copy(fontSize = 20.sp), color = Color.White)
            val (pertinent, systemWide) = card.alerts.partition { it.severity == Severity.WARNING }
            pertinent.forEach { AdvisoryItem(it) }
            if (systemWide.isNotEmpty()) {
                if (pertinent.isNotEmpty()) Text("System-wide", style = BoardType.Small.copy(fontWeight = FontWeight.Bold), color = Color.White.copy(alpha = 0.7f))
                systemWide.forEach { AdvisoryItem(it) }
            }
            Text("Tap anywhere to close", style = BoardType.Small, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun AdvisoryItem(alert: Banner) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            alert.badge?.let {
                Pill(it, Color.Black.copy(alpha = 0.35f), Color.White)
                Spacer(Modifier.width(8.dp))
            }
            Text(alert.title, style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
        }
        alert.detail?.let { Text(it, style = BoardType.Small.copy(fontSize = 15.sp, lineHeight = 20.sp), color = Color.White.copy(alpha = 0.9f), modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** Fades the bottom of the transit area and says there is more, when cards overflow. */
@Composable
private fun MoreBelowHint(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, BoardColors.Background))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text("more ↓", style = BoardType.Small, color = BoardColors.TextSecondary)
    }
}

@Composable
private fun Header(state: BoardState, device: DeviceStatus, use24h: Boolean) {
    val local = state.now.atZone(state.zone)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (use24h) local.format(DateTimeFormatter.ofPattern("HH:mm")) else local.format(DateTimeFormatter.ofPattern("h:mm", Locale.US)),
            style = BoardType.Clock,
            color = BoardColors.TextPrimary,
        )
        Text(
            local.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.getDefault())),
            style = BoardType.Small.copy(fontSize = 15.sp),
            color = BoardColors.TextSecondary,
            modifier = Modifier.padding(start = 10.dp),
        )
        Spacer(Modifier.weight(1f))
        if (state.isDemo) {
            Pill("DEMO", BoardColors.AdvisoryBg, BoardColors.AdvisoryText)
            Spacer(Modifier.width(10.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (device.wifiConnected) "Wi-Fi" else "No Wi-Fi",
                style = BoardType.Small,
                color = if (device.wifiConnected) BoardColors.TextMuted else BoardColors.Stale,
            )
            device.batteryPercent?.let { pct ->
                val low = pct < 20 && !device.charging
                Text(
                    "  " + (if (device.charging) "⚡" else "") + "$pct%",
                    style = BoardType.Small.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = if (low) BoardColors.Stale else BoardColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun BannerStack(banners: List<Banner>) {
    if (banners.isEmpty()) return
    val sorted = banners.sortedBy { it.severity.ordinal }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sorted.take(MAX_BANNERS).forEach { BannerView(it) }
        if (sorted.size > MAX_BANNERS) {
            Text("+${sorted.size - MAX_BANNERS} more", style = BoardType.Small, color = BoardColors.TextSecondary)
        }
    }
}

@Composable
private fun BannerView(banner: Banner) {
    val (bg, fg) = when (banner.severity) {
        Severity.WARNING -> BoardColors.WarningBg to BoardColors.WarningText
        Severity.ADVISORY -> BoardColors.AdvisoryBg to BoardColors.AdvisoryText
        Severity.INFO -> BoardColors.InfoBg to BoardColors.InfoText
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        banner.badge?.let {
            Pill(it, Color.Black.copy(alpha = 0.35f), fg)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(banner.title, style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
            banner.detail?.let { Text(it, style = BoardType.Small, color = fg.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Footer(footer: FooterInfo, zone: ZoneId, use24h: Boolean, onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    footer.updatedAt?.let { "Updated ${formatClock(it, zone, use24h)}" } ?: "Not updated yet",
                    style = BoardType.Small,
                    color = if (footer.isStale) BoardColors.Stale else BoardColors.TextSecondary,
                )
                Text("  ·  511: ${footer.quotaUsed}/${footer.quotaLimit}  ·  ", style = BoardType.Small, color = BoardColors.TextMuted)
                LiveGlyph(Modifier.size(9.dp))
                Text(" live  ", style = BoardType.Small, color = BoardColors.Live)
                ScheduledGlyph(Modifier.size(10.dp))
                Text(" sched", style = BoardType.Small.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = BoardColors.Scheduled)
            }
            Text(footer.credits, style = BoardType.Tiny, color = BoardColors.TextMuted)
        }
        // Long-press only, so a passing tap can't open settings.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .combinedClickable(onClick = {}, onLongClick = onOpenSettings),
        ) {
            Text("⚙", style = BoardType.Label, color = BoardColors.TextMuted)
        }
    }
}

@Preview(widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF0B0D10)
@Composable
private fun BoardPreview() {
    val zone = ZoneId.of("America/Los_Angeles")
    DoorBoardTheme {
        BoardScreen(
            state = DemoBoard.build(Instant.parse("2026-11-30T16:07:30Z"), zone),
            device = DeviceStatus(batteryPercent = 82, charging = false, wifiConnected = true),
            use24h = false,
            onOpenSettings = {},
        )
    }
}
