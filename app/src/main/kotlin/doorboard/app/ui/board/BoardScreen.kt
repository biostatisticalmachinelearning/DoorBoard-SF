package doorboard.app.ui.board

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import doorboard.core.display.BoardScale
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.BoxWithConstraints
import doorboard.core.display.CutoutSplit
import androidx.core.view.ViewCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.DisposableEffect
import android.view.View
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import doorboard.app.MoreTimesState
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

/**
 * The board, zoomed uniformly to fill the screen (see [BoardScale]): exactly 1× on a 360 × 780 dp
 * phone such as the Galaxy A20e, bigger on large phones and tablets, never with less room per row.
 */
@Composable
fun BoardScreen(
    state: BoardState,
    device: DeviceStatus,
    use24h: Boolean,
    onOpenSettings: () -> Unit,
    moreTimes: MoreTimesState? = null,
    onExpand: (String) -> Unit = {},
) {
    val split = rememberCutoutSplit()
    // A cutout we can't put the status line beside (corner punch-hole): keep the board below it.
    val safeTop = if (split == null) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().background(BoardColors.Background).then(safeTop)) {
        val base = LocalDensity.current
        val reference = split?.let { BoardScale.referenceHeightForStrip(it.height / base.density) } ?: BoardScale.REFERENCE_HEIGHT_NO_NOTCH_DP
        val scale = BoardScale.factor(maxWidth.value, maxHeight.value, reference)
        CompositionLocalProvider(LocalDensity provides Density(base.density * scale, base.fontScale)) {
            BoardContent(state, device, use24h, onOpenSettings, split, moreTimes, onExpand)
        }
    }
}

@Composable
private fun BoardContent(
    state: BoardState,
    device: DeviceStatus,
    use24h: Boolean,
    onOpenSettings: () -> Unit,
    split: CutoutSplit?,
    moreTimes: MoreTimesState?,
    onExpand: (String) -> Unit,
) {
    var popup by remember { mutableStateOf<Popup?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize().background(BoardColors.Background)) {
        Column(Modifier.fillMaxSize()) {
        // With a camera notch, the status line sits in the strip beside it; otherwise it gets a row.
        split?.let { NotchStatusLine(it, state, device, use24h, onOpenSettings) }
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (split == null) Header(state, device, use24h, onOpenSettings)
            BannerStack(state.banners, onOpen = { b -> popup = Popup(b.title, listOf(b)) })
            val scroll = rememberScrollState()
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val cards = remember(state.transit) { CardLayout.mergeSameTitle(state.transit) }
                    cards.forEach { card ->
                        TransitCardView(
                            card, state.now, state.zone, use24h,
                            onAlertsClick = { popup = Popup(card.title, card.alerts) },
                            onExpand = { expandedId = card.id; onExpand(card.id) },
                        )
                    }
                }
                if (scroll.value < scroll.maxValue) MoreBelowHint(Modifier.align(Alignment.BottomCenter))
            }
            state.weather?.let { w ->
                WeatherSection(
                    w, use24h,
                    onAlertsClick = { popup = Popup("Weather", w.alerts) },
                    onExpand = if (state.weatherDetail != null) ({ expandedId = WEATHER_ID }) else null,
                )
            }
        }
        }
        // The expanded card follows live data: look it up by id on every update. If it's briefly
        // missing during an update, draw nothing but stay open, rather than closing on its own.
        if (expandedId == WEATHER_ID) {
            val w = state.weather
            val d = state.weatherDetail
            if (w != null && d != null) {
                ExpandedWeatherCard(w, d, state.zone, use24h, onDismiss = { expandedId = null }, onAlertsClick = { popup = Popup("Weather", w.alerts) })
            }
        }
        expandedId?.takeIf { it != WEATHER_ID }?.let { id ->
            CardLayout.mergeSameTitle(state.transit).firstOrNull { it.id == id }?.let { card ->
                ExpandedCard(
                    card, state.now, state.zone, use24h, moreTimes?.takeIf { m -> m.cardId == id },
                    onDismiss = { expandedId = null },
                    onAlertsClick = { popup = Popup(card.title, card.alerts) },
                )
            }
        }
        popup?.let { p -> AdvisoryPopup(p, onDismiss = { popup = null }) }
    }
}

private data class Popup(val title: String, val alerts: List<Banner>)

private const val WEATHER_ID = "weather" 

/**
 * Alerts over the board, each in its own bubble coloured by kind (red warning, orange advisory,
 * blue info). Long text scrolls inside its bubble; the list scrolls if there are many.
 * A tap anywhere closes it.
 */
@Composable
private fun AdvisoryPopup(popup: Popup, onDismiss: () -> Unit) {
    val dismiss = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = dismiss, indication = null, onClick = onDismiss)
            .padding(16.dp),
    ) {
        val listScroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScrollbar(listScroll)
                .verticalScroll(listScroll)
                .padding(end = if (listScroll.maxValue > 0) 10.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(popup.title, style = BoardType.CardTitle.copy(fontSize = 20.sp), color = Color.White)
            // Update notices, then pertinent warnings, then advisories / system-wide notices.
            val ordered = popup.alerts.filter { it.severity == Severity.INFO } +
                popup.alerts.filter { it.severity == Severity.WARNING } +
                popup.alerts.filter { it.severity == Severity.ADVISORY }
            // One alert (e.g. opened from its banner) gets three times the room; several stay compact.
            val detailMax = if (ordered.size == 1) BUBBLE_DETAIL_MAX * 3 else BUBBLE_DETAIL_MAX
            ordered.forEach { AlertBubble(it, detailMax) }
            Text("Tap anywhere to close", style = BoardType.Small, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** About five lines of detail show at once when several alerts are listed; more scrolls inside the bubble. */
private val BUBBLE_DETAIL_MAX = 104.dp

@Composable
private fun AlertBubble(alert: Banner, detailMax: androidx.compose.ui.unit.Dp = BUBBLE_DETAIL_MAX) {
    val color = alert.severity.alertColor()
    Column(
        Modifier
            .fillMaxWidth()
            .background(alert.severity.bubbleBackground(), RoundedCornerShape(14.dp))
            .border(2.dp, color, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            alert.badge?.let {
                Pill(it, Color.Black.copy(alpha = 0.35f), Color.White)
                Spacer(Modifier.width(8.dp))
            }
            Text(alert.title, style = BoardType.Label.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
        }
        alert.detail?.let {
            val detailScroll = rememberScrollState()
            Text(
                it,
                style = BoardType.Small.copy(fontSize = 15.sp, lineHeight = 20.sp),
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .heightIn(max = detailMax)
                    .verticalScrollbar(detailScroll)
                    .verticalScroll(detailScroll)
                    .padding(end = if (detailScroll.maxValue > 0) 10.dp else 0.dp),
            )
        }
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

/** Finds a camera cutout at the top of the screen and how to split the status line around it. */
@Composable
internal fun rememberCutoutSplit(): CutoutSplit? {
    val view = LocalView.current
    var split by remember { mutableStateOf<CutoutSplit?>(null) }
    DisposableEffect(view) {
        fun update() {
            val cutout = ViewCompat.getRootWindowInsets(view)?.displayCutout
            val rect = cutout?.boundingRects?.firstOrNull { it.top == 0 }
            split = CutoutSplit.compute(view.rootView.width, rect?.left, rect?.right, rect?.top, rect?.bottom)
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        view.addOnLayoutChangeListener(listener)
        update()
        onDispose { view.removeOnLayoutChangeListener(listener) }
    }
    return split
}

/** The status line in the strip beside the notch: time and date left; updated, battery, ⚙ right. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotchStatusLine(split: CutoutSplit, state: BoardState, device: DeviceStatus, use24h: Boolean, onOpenSettings: () -> Unit) {
    val density = LocalDensity.current
    val local = state.now.atZone(state.zone)
    with(density) {
        Row(Modifier.fillMaxWidth().height(split.height.toDp()), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(split.leftWidth.toDp()).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (use24h) local.format(DateTimeFormatter.ofPattern("HH:mm")) else local.format(DateTimeFormatter.ofPattern("h:mm", Locale.US)),
                    style = BoardType.Clock.copy(fontSize = 20.sp, lineHeight = 22.sp),
                    color = BoardColors.TextPrimary,
                    maxLines = 1,
                )
                Text(
                    local.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault())),
                    style = BoardType.Small.copy(fontSize = 13.sp),
                    color = BoardColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Spacer(Modifier.width(split.gap.toDp()))
            Row(
                Modifier.width(split.rightWidth.toDp()).padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                if (state.isDemo) {
                    Pill("DEMO", BoardColors.AdvisoryBg, BoardColors.AdvisoryText)
                } else {
                    Text(
                        state.footer.updatedAt?.let { "↻ ${formatClock(it, state.zone, use24h)}" } ?: "↻ …",
                        style = BoardType.Small.copy(fontSize = 12.sp),
                        color = if (state.footer.isStale) BoardColors.Stale else BoardColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                device.batteryPercent?.let { pct ->
                    val low = pct < 20 && !device.charging
                    Text(
                        (if (device.charging) " ⚡" else "  ") + "$pct%",
                        style = BoardType.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = if (low) BoardColors.Stale else BoardColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                GearButton(split.height.toDp(), 16.sp, onOpenSettings, LocalWorkouts.current)
            }
        }
    }
}

/**
 * One short line: time · date · "Updated 9:13p" (red when stale) … battery · ⚙.
 * The 511 request count is in Settings.
 * Data credits live in Settings → About.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Header(state: BoardState, device: DeviceStatus, use24h: Boolean, onOpenSettings: () -> Unit) {
    val local = state.now.atZone(state.zone)
    val footer = state.footer
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (use24h) local.format(DateTimeFormatter.ofPattern("HH:mm")) else local.format(DateTimeFormatter.ofPattern("h:mm", Locale.US)),
            style = BoardType.Clock,
            color = BoardColors.TextPrimary,
        )
        Text(
            local.format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.getDefault())),
            style = BoardType.Small.copy(fontSize = 14.sp),
            color = BoardColors.TextSecondary,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp),
        )
        Box(Modifier.weight(1f)) {
            if (!state.isDemo) {
                Text(
                    footer.updatedAt?.let { "Updated ${formatClock(it, state.zone, use24h)}" } ?: "Updating…",
                    style = BoardType.Small.copy(fontSize = 13.sp),
                    color = if (footer.isStale) BoardColors.Stale else BoardColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, end = 6.dp),
                )
            }
        }
        if (state.isDemo) {
            Pill("DEMO", BoardColors.AdvisoryBg, BoardColors.AdvisoryText)
            Spacer(Modifier.width(8.dp))
        }
        device.batteryPercent?.let { pct ->
            val low = pct < 20 && !device.charging
            Text(
                (if (device.charging) "⚡" else "") + "$pct%",
                style = BoardType.Small.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = if (low) BoardColors.Stale else BoardColors.TextSecondary,
                maxLines = 1,
            )
        }
        GearButton(34.dp, BoardType.Label.fontSize, onOpenSettings, LocalWorkouts.current)
    }
}

@Composable
private fun BannerStack(banners: List<Banner>, onOpen: (Banner) -> Unit) {
    if (banners.isEmpty()) return
    val sorted = banners.sortedBy { it.severity.ordinal }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        sorted.take(MAX_BANNERS).forEach { BannerView(it, onOpen) }
        if (sorted.size > MAX_BANNERS) {
            Text("+${sorted.size - MAX_BANNERS} more", style = BoardType.Small, color = BoardColors.TextSecondary)
        }
    }
}

/** One slim line; tap to read the whole thing. */
@Composable
private fun BannerView(banner: Banner, onOpen: (Banner) -> Unit) {
    val (bg, fg) = when (banner.severity) {
        Severity.WARNING -> BoardColors.WarningBg to BoardColors.WarningText
        Severity.ADVISORY -> BoardColors.AdvisoryBg to BoardColors.AdvisoryText
        Severity.INFO -> BoardColors.InfoBg to BoardColors.InfoText
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(8.dp))
            .clickable(enabled = banner.detail != null) { onOpen(banner) }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        banner.badge?.let {
            Pill(it, Color.Black.copy(alpha = 0.35f), fg)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            banner.title,
            style = BoardType.Small.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (banner.detail != null) Text("  ›", style = BoardType.Small.copy(fontSize = 15.sp), color = fg.copy(alpha = 0.8f))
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


/** Opens the workout screen from a long hold on ⚙ (null: no workout screen). */
val LocalWorkouts = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

private const val SETTINGS_HOLD_MS = 500L
private const val WORKOUTS_HOLD_MS = 3000L

/**
 * ⚙: hold half a second and let go for Settings (a passing tap does nothing). Keep holding and a ring
 * fills around it; at three seconds the workout screen opens (with a buzz).
 */
@Composable
private fun GearButton(size: androidx.compose.ui.unit.Dp, glyph: androidx.compose.ui.unit.TextUnit, onOpenSettings: () -> Unit, onOpenWorkouts: (() -> Unit)?) {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val settings by androidx.compose.runtime.rememberUpdatedState(onOpenSettings)
    val workouts by androidx.compose.runtime.rememberUpdatedState(onOpenWorkouts)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val start = System.currentTimeMillis()
                    var opened = false
                    val ring = scope.launch {
                        val w = workouts ?: return@launch
                        kotlinx.coroutines.delay(SETTINGS_HOLD_MS)
                        progress.snapTo(0f)
                        progress.animateTo(1f, androidx.compose.animation.core.tween((WORKOUTS_HOLD_MS - SETTINGS_HOLD_MS).toInt(), easing = androidx.compose.animation.core.LinearEasing))
                        opened = true
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        w()
                    }
                    val up = waitForUpOrCancellation()
                    ring.cancel()
                    scope.launch { progress.snapTo(0f) }
                    if (!opened && up != null && System.currentTimeMillis() - start >= SETTINGS_HOLD_MS) settings()
                }
            }
            .drawBehind {
                if (progress.value > 0f) {
                    val stroke = 3.dp.toPx()
                    drawArc(
                        color = BoardColors.Live, startAngle = -90f, sweepAngle = 360f * progress.value, useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                        size = androidx.compose.ui.geometry.Size(this.size.width - stroke, this.size.height - stroke),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
                    )
                }
            },
    ) {
        Text("⚙", style = BoardType.Label.copy(fontSize = glyph), color = BoardColors.TextMuted)
    }
}
