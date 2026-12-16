package com.example.floodgate.fleet.view

import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private val Gap = FloodGateSpacing

/**
 * Home answers "Am I safe right now?" for the selected floodgate, top to bottom:
 * status (risk, water against the alarm line, trend) > the active alert, if any > the gate and its one main
 * command > recent water level > camera. Everything else lives in the Water and Camera details, which each
 * card expands into. Pull down to re-sync.
 */
@Composable
fun HomeDashboard(
    state: FleetUiState,
    onSend: (Action) -> Unit,
    onSelect: (String) -> Unit,
    onOpenSwitcher: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenWater: (Rect?) -> Unit,
    onOpenCamera: (Rect?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDevices: () -> Unit = {},
    focused: Boolean = false,
    unread: Int = 0,
    onRefresh: () -> Unit = onRetry
) {
    val reduced = rememberReducedMotion()
    val selected = state.selected
    var confirm by remember { mutableStateOf<Action?>(null) }
    val scroll = rememberScrollState()

    // A new incident brings the status into view: attention goes to the top of Home, where it pulses once.
    // No modal: the gate command must stay one tap away.
    LaunchedEffect(state.incidentSignal) {
        if (state.incidentSignal > 0) { if (reduced) scroll.scrollTo(0) else scroll.animateScrollTo(0) }
    }

    // Refreshing lasts until fresh data lands (at least half a second, so the spinner reads as an answer, at most 4 s).
    var refreshing by remember { mutableStateOf(false) }
    val latestData by rememberUpdatedState(state.data)
    LaunchedEffect(refreshing) {
        if (!refreshing) return@LaunchedEffect
        delay(500)
        withTimeoutOrNull(4_000) { snapshotFlow { latestData }.drop(1).first() }
        refreshing = false
    }
    val refresh = { if (!refreshing) { refreshing = true; onRefresh() } }

    PullToRefresh(refreshing, refresh, reduced, modifier.fillMaxSize().stagedBehind(confirm != null || focused, reduced)) { pull ->
        Column(Modifier.fillMaxSize().nestedScroll(pull).verticalScroll(scroll)
            .padding(horizontal = Gap.S20, vertical = Gap.S16).testTag("fleet_home")
            .semantics { customActions = listOf(CustomAccessibilityAction("Refresh") { refresh(); true }) },
            verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
            TopBar(state, selected, onOpenSwitcher, onOpenAlerts, reduced, unread)
            when {
                state.error != null && selected == null -> StateMessage(AppIcons.Error, "Can't load your floodgates",
                    state.error, "Retry", onRetry, danger = true, modifier = Modifier.testTag("home_error"))
                state.loading -> HomeSkeleton()
                selected == null -> StateMessage(AppIcons.Empty, "No devices linked to this account yet.",
                    if (state.isAdmin) "Add a floodgate you own from the Floodgates tab." else "Only the Home Owner can link floodgates.",
                    "Open Floodgates", onOpenDevices,
                    modifier = Modifier.testTag("home_empty"))
                else -> {
                    state.error?.let { ErrorNotice(it, onRetry) }
                    elsewhere(state)?.let { other -> ElsewhereStrip(other, reduced) { onSelect(other.id) } }
                    // Switching floodgates slides in the direction of the list; reduced motion crossfades only.
                    AnimatedContent(targetState = selected.id, label = "device",
                        transitionSpec = {
                            val forward = state.devices.indexOfFirst { it.id == targetState } > state.devices.indexOfFirst { it.id == initialState }
                            val distance = if (reduced) 0 else Gap.S48.value.toInt()
                            (fadeIn(tween(Motion.ENTER_MS, easing = EaseOut)) +
                                slideInHorizontally(tween(Motion.ENTER_MS, easing = EaseOut)) { if (forward) distance else -distance }) togetherWith
                                (fadeOut(tween(Motion.EXIT_MS)) +
                                    slideOutHorizontally(tween(Motion.EXIT_MS, easing = EaseOut)) { if (forward) -distance / 2 else distance / 2 })
                        }) { id ->
                        val device = state.devices.firstOrNull { it.id == id } ?: selected
                        DeviceBody(state, device, { confirm = it }, onSelect, onOpenAlerts, onOpenWater, onOpenCamera, reduced)
                    }
                }
            }
        }
    }

    confirm?.let { action -> ConfirmCommandDialog(selected?.let { it.info.name ?: it.id }.orEmpty(), action,
        onConfirm = { confirm = null; onSend(action) }, onDismiss = { confirm = null }) }
}

/** Most recent active incident on another floodgate. */
private fun elsewhere(state: FleetUiState) = state.devices
    .filter { it.id != state.selected?.id && ConsoleRules.activeIncident(it) }
    .maxByOrNull { it.decision?.timestamp ?: 0L }

@Composable
private fun DeviceBody(state: FleetUiState, d: DeviceSnapshot, request: (Action) -> Unit, onSelect: (String) -> Unit,
                       onOpenAlerts: () -> Unit, onOpenWater: (Rect?) -> Unit, onOpenCamera: (Rect?) -> Unit, reduced: Boolean) {
    val alerts = state.alertsFor(d.id)
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        StatusHero(state, d, alerts, onOpenWater, reduced)
        if (alerts.isNotEmpty()) AlertCard(alerts, state.now, onOpenAlerts, reduced)
        GateCard(state, d, request, onSelect, reduced)
        TrendCard(d, onOpenWater, reduced)
        CameraRow(state, d, onOpenCamera, reduced)
    }
}

// ---- top bar ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(state: FleetUiState, selected: DeviceSnapshot?, onSwitcher: () -> Unit, onAlerts: () -> Unit, reduced: Boolean,
                   unread: Int) {
    val source = remember { MutableInteractionSource() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onSwitcher, enabled = state.devices.isNotEmpty(), interactionSource = source, color = Color.Transparent,
            shape = RoundedCornerShape(FloodGateRadius.Card),
            modifier = Modifier.weight(1f).pressScale(source, reduced).testTag("device_switcher")
                .semantics { contentDescription = "Switch floodgate. Viewing ${selected?.let { it.info.name ?: it.id } ?: "none"}" }) {
            Row(Modifier.heightIn(min = FloodGateSize.TouchTarget).padding(vertical = Gap.S4),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(selected?.info?.name ?: selected?.id ?: "FloodGate", style = MaterialTheme.typography.titleLarge,
                        color = FloodGateNeutral900, maxLines = 1)
                    // The place, in words. The raw device id lives on the Floodgates tab.
                    selected?.info?.location?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, maxLines = 1,
                            modifier = Modifier.testTag("switcher_position"))
                    }
                }
                if (state.devices.size > 1) WithContentColor(FloodGateNeutral900) { AppIcon(AppIcons.Expand, null, FloodGateSize.Icon) }
            }
        }
        // Same unread count and badge as the Activity tab, so the two always agree. The badge sits outside the
        // button, whose round ripple would otherwise clip it, over the bell's top-right corner.
        Box(Modifier.size(FloodGateSize.TouchTarget)) {
            IconButton(onClick = onAlerts, modifier = Modifier.fillMaxSize().testTag("home_alerts"),
                colors = IconButtonDefaults.iconButtonColors(contentColor = FloodGateNeutral900)) {
                AppIcon(AppIcons.Alerts, if (unread > 0) "Activity, $unread unread" else "Activity", FloodGateSize.IconLarge)
            }
            if (unread > 0) Badge(containerColor = FloodGatePrimaryStrong, contentColor = FloodGateNeutral0,
                modifier = Modifier.align(Alignment.TopStart).offset(x = Gap.S24 + Gap.S4, y = Gap.S4)
                    .testTag("home_badge").clearAndSetSemantics {}) { Text(if (unread > 99) "99+" else "$unread") }
        }
    }
}

// ---- status hero ----

/**
 * The two-second answer. Risk in one word with its icon, what is happening in one sentence, the water against
 * the alarm line with its trend, and when we last heard from the floodgate. Red only for Critical.
 * Tapping it expands into Water details.
 */
@Composable
private fun StatusHero(state: FleetUiState, d: DeviceSnapshot, alerts: List<Alert>, onOpen: (Rect?) -> Unit, reduced: Boolean) {
    val risk = HomeRules.risk(d, alerts, state.connected, state.now)
    val explanation = ConsoleRules.explanation(d, state.connected, state.now)
    val heard = HomeRules.lastHeard(d)
    val name = d.info.name ?: d.id
    val banner = ConsoleRules.banner(d, state.connected, state.now)
    // An alert can raise the risk while the probe itself reads clear: then say so, rather than "All clear".
    val alertOnly = banner == null && alerts.isNotEmpty() && risk in setOf(Risk.WARNING, Risk.CRITICAL)
    val headline = when {
        alertOnly -> "${alerts.maxBy { it.timestamp }.severity.word() ?: "An"} alert is active at $name."
        risk != Risk.OFFLINE -> banner?.text ?: explanation.situation
        !state.connected -> "You're offline. Showing the last readings saved on this phone."
        heard > 0 -> "No signal from $name since ${clock(heard, state.now)}."
        else -> "$name hasn't reported yet."
    }
    val critical = risk == Risk.CRITICAL
    val level = HomeRules.level(d)
    val trend = HomeRules.trend(d.history)
    val live = risk != Risk.OFFLINE
    ExpandableCard("status_hero", reduced, onOpen,
        surface = if (critical) FloodGateDangerSoft else FloodGateNeutral0,
        border = if (critical) FloodGateDangerBorder else FloodGateNeutral200,
        pulse = d.decision?.incidentId?.takeIf { ConsoleRules.activeIncident(d) },
        description = "Status ${risk.label}. $headline Opens water details.") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            IconSwap(risk, reduced) { StatusIcon(it.tone, FloodGateSize.IconLarge) }
            Text(risk.label, Modifier.weight(1f).testTag("risk_label").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineMedium, color = if (critical) FloodGateDangerStrong else FloodGateNeutral900)
            WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Forward, null, FloodGateSize.Icon) }
        }
        Text(headline, style = MaterialTheme.typography.bodyLarge, color = FloodGateNeutral900, modifier = Modifier.testTag("hero_situation"))
        // The console's banners already carry their own next step; only the plain situation needs one added.
        if (risk != Risk.SAFE && (banner == null || risk == Risk.OFFLINE)) Text(if (alertOnly) "The probe reads clear. Check the alert below." else explanation.next, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600,
            modifier = Modifier.testTag("hero_next"))
        val countdown = HomeRules.closeCountdown(d, state.connected, state.now)
        AnimatedVisibility(countdown != null,
            enter = if (reduced) fadeIn(tween(Motion.ENTER_MS)) else fadeIn(tween(Motion.ENTER_MS, easing = EaseOut)) +
                expandVertically(tween(Motion.ENTER_MS, easing = EaseOut), expandFrom = Alignment.Top),
            exit = if (reduced) fadeOut(tween(Motion.EXIT_MS)) else fadeOut(tween(Motion.EXIT_MS)) +
                shrinkVertically(tween(Motion.EXIT_MS, easing = EaseOut), shrinkTowards = Alignment.Top)) {
            // Keep the last value while it animates out, so the strip doesn't go blank as it leaves.
            var last by remember { mutableStateOf(countdown) }
            if (countdown != null) last = countdown
            last?.let { CloseCountdownStrip(it, reduced) }
        }
        WaterMeter(level, trend, live, reduced)
        // Offline, the headline already says when we last heard from it.
        if (live || heard <= 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
            WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Updated, null, FloodGateSize.IconSmall) }
            Text(if (heard > 0) "Updated ${clock(heard, state.now)}" else "Not updated yet",
                style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("last_updated"))
        }
    }
}

/**
 * Water level and trend, then a bar showing how far the water has come towards the alarm line (the tick sits at
 * 80% of the bar, leaving room to show "over the line"). The number eases to new values in 240 ms with tabular
 * figures, so nothing beside it shifts; reduced motion sets it at once. Red only once the line is reached.
 */
@Composable
private fun WaterMeter(level: Level, trend: Trend, live: Boolean, reduced: Boolean) {
    val spec = if (reduced) snap<Float>() else tween(Motion.COLOR_MS, easing = EaseOut)
    val shown by animateFloatAsState((level.percent ?: 0.0).toFloat(), spec, label = "level")
    val fill by animateFloatAsState(((level.toAlarm ?: 0f) * ALARM_AT).coerceIn(0f, 1f), spec, label = "fill")
    val where = when {
        level.toAlarm == null -> if (level.percent == null) "No reading yet" else "No alarm line set"
        level.aboveAlarm -> "At or above the alarm line"
        else -> "${(level.toAlarm * 100).toInt()}% of the way to the alarm line"
    }
    val trendText = if (live) trend.label else "Last known"
    val spoken = "Water level ${level.percent?.let { "%.0f percent".format(it) } ?: "unknown"}. $where. $trendText."
    val track = FloodGateNeutral200
    val bar = when { !live -> FloodGateNeutral450; level.aboveAlarm -> FloodGateDanger; else -> FloodGatePrimary }
    val tick = FloodGateNeutral900
    Column(Modifier.fillMaxWidth().testTag("water_meter").clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
        FlowRowCompat {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
                Text(level.percent?.let { "%.0f%%".format(shown) } ?: "—", style = MaterialTheme.typography.titleLarge.tabular(),
                    color = FloodGateNeutral900, modifier = Modifier.testTag("water_level"))
                Text("water level", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600,
                    modifier = Modifier.padding(bottom = Gap.S4 / 2))
            }
            Row(Modifier.heightIn(min = Gap.S32), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
                WithContentColor(FloodGateNeutral600) {
                    AppIcon(when { !live -> AppIcons.Inactive; trend == Trend.RISING -> AppIcons.Rising
                        trend == Trend.FALLING -> AppIcons.Falling; else -> AppIcons.Steady }, null, FloodGateSize.IconSmall)
                }
                Text(trendText, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("water_trend"))
            }
        }
        // Track, fill and the alarm tick: one 8dp bar, so the level reads as distance to the line.
        Canvas(Modifier.fillMaxWidth().height(Gap.S16)) {
            val h = Gap.S8.toPx()
            val top = (size.height - h) / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(track, Offset(0f, top), Size(size.width, h), r)
            if (level.toAlarm != null) {
                drawRoundRect(bar, Offset(0f, top), Size((size.width * fill).coerceAtLeast(h), h), r)
                val x = size.width * ALARM_AT
                drawLine(tick, Offset(x, 0f), Offset(x, size.height), (Gap.S4 / 2).toPx())
            }
        }
        Text(where, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("water_where"))
    }
}

/**
 * "Gate closes in 4 s": the seconds left before an automatic close, and a bar that drains to zero. While the gate is
 * already moving there is no duration to count, so it says so with a sweeping bar instead (static with reduced motion).
 * The bar drains linearly between the once-a-second updates; the number steps up one line per second.
 */
@Composable
private fun CloseCountdownStrip(c: CloseCountdown, reduced: Boolean) {
    val label = when (c.phase) {
        CloseCountdown.Phase.CONFIRMING -> "Gate closes in"
        CloseCountdown.Phase.ARMED -> "Auto-close in"
        CloseCountdown.Phase.CLOSING -> "Gate closing now"
    }
    val note = when (c.phase) {
        CloseCountdown.Phase.CONFIRMING -> "Water is on the probe. Checking it isn't a splash."
        CloseCountdown.Phase.ARMED -> "If the camera still sees water by then."
        CloseCountdown.Phase.CLOSING -> "Keep the doorway clear."
    }
    val seconds = c.seconds
    val due = seconds == 0L
    val spoken = when {
        c.phase == CloseCountdown.Phase.CLOSING -> "Gate closing now. $note"
        due -> "Gate closing any moment."
        else -> "$label $seconds ${if (seconds == 1L) "second" else "seconds"}. $note"
    }
    val danger = FloodGateDanger
    val track = FloodGateNeutral200
    val drained by animateFloatAsState(c.left ?: 1f, if (reduced) snap() else tween(1_000, easing = LinearEasing), label = "countdown")
    val sweep = if (c.phase == CloseCountdown.Phase.CLOSING && !reduced) {
        rememberInfiniteTransition(label = "closing").animateFloat(0f, 1f,
            infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "sweep").value
    } else null
    Column(Modifier.fillMaxWidth().background(FloodGateNeutral0, RoundedCornerShape(FloodGateRadius.Chip))
        .border(FloodGateSize.Hairline, FloodGateDangerBorder, RoundedCornerShape(FloodGateRadius.Chip))
        .padding(Gap.S12).testTag("close_countdown").clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
            WithContentColor(FloodGateDangerStrong) {
                AppIcon(if (c.phase == CloseCountdown.Phase.CLOSING) AppIcons.GateClosed else AppIcons.Updated, null, FloodGateSize.Icon)
            }
            Text(if (due) "Closing any moment" else label, Modifier.weight(1f).testTag("countdown_label"),
                style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
            if (seconds != null && !due) {
                // Each new second slides up into place; reduced motion just swaps the number.
                AnimatedContent(seconds, label = "seconds", transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None
                    else (slideInVertically(tween(Motion.EXIT_MS, easing = EaseOut)) { it / 2 } + fadeIn(tween(Motion.EXIT_MS))) togetherWith
                        (slideOutVertically(tween(Motion.EXIT_MS, easing = EaseOut)) { -it / 2 } + fadeOut(tween(Motion.EXIT_MS)))
                }) { n ->
                    Text("$n s", style = MaterialTheme.typography.headlineMedium.tabular(), color = FloodGateDangerStrong,
                        modifier = Modifier.testTag("countdown_seconds"))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(Gap.S8)) {
            val h = size.height
            val r = CornerRadius(h / 2)
            drawRoundRect(track, Offset.Zero, size, r)
            if (sweep != null) {
                // A third of the track travels across, entering and leaving at the edges.
                val w = size.width / 3
                val x = -w + (size.width + w) * sweep
                clipRect { drawRoundRect(danger, Offset(x, 0f), Size(w, h), r) }
            } else {
                drawRoundRect(danger, Offset.Zero, Size((size.width * drained).coerceAtLeast(if (drained > 0f) h else 0f), h), r)
            }
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
    }
}

/** Where the alarm tick sits along the bar. */
private const val ALARM_AT = 0.8f

private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

/** "3:40 PM" today, "12 Dec, 3:40 PM" before that. */
internal fun clock(at: Long, now: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
    return if (day.get(Calendar.YEAR) == today.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) time
        else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at)) + ", " + time
}

// ---- active alert ----

private fun Alert.key() = "$incidentId$timestamp"

/** Only when an alert is active: the newest one, how many more, and one way to look at them. New ones wipe down. */
@Composable
private fun AlertCard(alerts: List<Alert>, now: Long, onView: () -> Unit, reduced: Boolean) {
    val alert = alerts.maxBy { it.timestamp }
    val tone = alert.severity.tone()
    val danger = tone == Tone.DANGER
    val known = remember { alerts.map { it.key() }.toSet() }
    val progress = rememberReveal(alert.key(), reduced || alert.key() in known, Motion.ENTER_MS + Motion.EXIT_MS)
    Surface(color = if (danger) FloodGateDangerSoft else FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, if (danger) FloodGateDangerBorder else FloodGateNeutral200),
        modifier = Modifier.fillMaxWidth().revealClip({ progress.value }, RevealFrom.TOP).testTag("active_alert")) {
        Column(Modifier.padding(Gap.S16), verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Gap.S12),
                verticalAlignment = Alignment.Top) {
                StatusIcon(tone, FloodGateSize.IconLarge)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                    Text(alert.message, style = MaterialTheme.typography.bodyLarge, color = FloodGateNeutral900)
                    Text(listOfNotNull(alert.severity.word(), ago(alert.timestamp, now),
                        (alerts.size - 1).takeIf { it > 0 }?.let { "$it more active" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = if (danger) FloodGateDangerStrong else FloodGateNeutral600)
                }
            }
            OutlinedButton(onClick = onView, shape = RoundedCornerShape(FloodGateRadius.Card),
                border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral450),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = FloodGateNeutral0, contentColor = FloodGateNeutral900),
                modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget).testTag("alert_view")) {
                Text(if (alerts.size > 1) "View alerts" else "View alert", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Severity in words, for people: "Critical", not "CRITICAL". */
internal fun Severity?.word() = when (this) {
    null, Severity.NONE -> null
    Severity.LOW -> "Low"
    Severity.MODERATE -> "Moderate"
    Severity.HIGH -> "High"
    Severity.CRITICAL -> "Critical"
    Severity.UNGRADED -> "Ungraded"
}

// ---- gate ----

internal fun Position.label() = when (this) { Position.OPEN -> "Open"; Position.CLOSED -> "Closed"; Position.UNKNOWN -> "Unknown" }

private fun Action.label() = when (this) { Action.OPEN -> "Open gate"; Action.CLOSE -> "Close gate"; Action.AUTO -> "Switch to automatic" }
private fun Action.icon() = when (this) { Action.OPEN -> AppIcons.GateOpen; Action.CLOSE -> AppIcons.GateClosed; Action.AUTO -> AppIcons.AutoMode }

/**
 * The gate at a glance, and the one command that matters now as a full-width 56dp button low on the card,
 * where a thumb lands. The other commands sit in the overflow menu; every command still asks to confirm.
 * With several floodgates, the others are listed below as one-line rows.
 */
@Composable
private fun GateCard(state: FleetUiState, d: DeviceSnapshot, request: (Action) -> Unit, onSelect: (String) -> Unit, reduced: Boolean) {
    val s = d.status
    val online = state.online(d)
    val enabled = state.canCommand(d)
    val inFlight = state.inFlight[d.id]
    val live = d.pending?.takeIf { ConsoleRules.pendingLive(d, state.now) }
    val pendingAction = inFlight ?: live?.action
    val primary = HomeRules.primaryAction(d)
    fun current(a: Action) = when (a) { Action.OPEN -> s?.gatePosition == Position.OPEN
        Action.CLOSE -> s?.gatePosition == Position.CLOSED; Action.AUTO -> s?.controlMode == "AUTO" }
    FleetCard(Modifier.testTag("gate_card")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            WithContentColor(FloodGateNeutral600) {
                AppIcon(when (s?.gatePosition) { Position.OPEN -> AppIcons.GateOpen; Position.CLOSED -> AppIcons.GateClosed
                    else -> AppIcons.Inactive }, null, FloodGateSize.IconLarge)
            }
            // One pulse when the device applies a command: the physical result, confirmed where the eye already is.
            Column(Modifier.weight(1f).confirmPulse(d.ack?.takeIf { it.result == "APPLIED" }?.commandId, reduced)
                .semantics(mergeDescendants = true) {}) {
                Text("Gate ${(s?.gatePosition ?: Position.UNKNOWN).label().lowercase()}", style = MaterialTheme.typography.titleMedium,
                    color = FloodGateNeutral900, modifier = Modifier.testTag("gate_position"))
                Text(when { !online -> "Last known position"; s?.manual == true -> "Manual control"
                    s?.controlMode == "AUTO" -> "Automatic control"; else -> "Control mode unknown" },
                    style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("gate_mode"))
            }
            GateMenu(Action.values().filter { it != primary }, ::current, pendingAction, enabled, request)
        }
        if (primary != null) PrimaryCommand(primary, pendingAction == primary, enabled && !current(primary), request, reduced)
        GateStatusLine(state, d, pendingAction)
        ConsoleRules.gateHints(d, state.role, state.connected, state.now).firstOrNull()?.let { Hint(it) }
        val others = state.devices.filter { it.id != d.id }
        if (others.isNotEmpty()) Column {
            Text("Other floodgates", style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600,
                modifier = Modifier.padding(top = Gap.S8).semantics { heading() })
            others.forEach { other -> OtherGateRow(state, other) { onSelect(other.id) } }
        }
    }
}

@Composable
private fun PrimaryCommand(action: Action, pending: Boolean, enabled: Boolean, request: (Action) -> Unit, reduced: Boolean) {
    val source = remember { MutableInteractionSource() }
    Button(onClick = { request(action) }, enabled = enabled && !pending, interactionSource = source,
        shape = RoundedCornerShape(FloodGateRadius.Card),
        colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong, contentColor = FloodGateNeutral0,
            disabledContainerColor = FloodGateNeutral100Ramp, disabledContentColor = FloodGateNeutral600),
        modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.CommandHeight).pressScale(source, reduced)
            .testTag("gate_${action.name.lowercase()}")
            .semantics { if (pending) stateDescription = "Waiting for the gate" }) {
        // Spinner ↔ icon crossfades with a blur instead of snapping.
        IconSwap(pending, reduced) { p ->
            if (p) CircularProgressIndicator(Modifier.size(FloodGateSize.Icon), color = LocalContentColor.current, strokeWidth = Gap.S4 / 2)
            else AppIcon(action.icon(), null, FloodGateSize.Icon)
        }
        Spacer(Modifier.width(Gap.S8))
        Text(action.label(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Secondary commands. Current ones show a check and are disabled, as in the old button row. */
@Composable
private fun GateMenu(actions: List<Action>, current: (Action) -> Boolean, pending: Action?, enabled: Boolean, request: (Action) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(FloodGateSize.TouchTarget).testTag("gate_more"),
            colors = IconButtonDefaults.iconButtonColors(contentColor = FloodGateNeutral900)) {
            AppIcon(AppIcons.More, "More gate commands", FloodGateSize.IconLarge)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.background(FloodGateNeutral0)) {
            actions.forEach { a ->
                val isCurrent = current(a)
                DropdownMenuItem(
                    text = { Text(a.label(), style = MaterialTheme.typography.bodyMedium) },
                    onClick = { open = false; request(a) },
                    enabled = enabled && !isCurrent && pending == null,
                    leadingIcon = { AppIcon(a.icon(), null, FloodGateSize.Icon) },
                    trailingIcon = if (isCurrent) { { AppIcon(AppIcons.Selected, "Current", FloodGateSize.Icon) } } else null,
                    colors = MenuDefaults.itemColors(textColor = FloodGateNeutral900, leadingIconColor = FloodGateNeutral600,
                        trailingIconColor = FloodGatePrimaryStrong, disabledTextColor = FloodGateNeutral500,
                        disabledLeadingIconColor = FloodGateNeutral300, disabledTrailingIconColor = FloodGatePrimaryStrong),
                    modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("gate_${a.name.lowercase()}"))
            }
        }
    }
}

/** One line about the last command, only while it matters: sending, waiting, refused, or timed out. */
@Composable
private fun GateStatusLine(state: FleetUiState, d: DeviceSnapshot, pending: Action?) {
    val feedback = state.feedback?.takeIf { state.selected?.id == d.id }
    val (text, tone) = when {
        feedback != null && state.feedbackIsError -> feedback to Tone.DANGER
        pending != null -> "${pending.label()}: waiting for the gate to respond…" to Tone.INFO
        d.ack != null && d.ack.result != "APPLIED" -> ConsoleRules.ackLabel(d, state.now) to Tone.DANGER
        ConsoleRules.pendingExpired(d, state.now) -> ConsoleRules.ackLabel(d, state.now) to Tone.WARN
        else -> null to null
    }
    if (text != null && tone != null) Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        Box(Modifier.padding(top = Gap.S4 / 2)) { StatusIcon(tone) }
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (tone == Tone.DANGER) FloodGateDangerStrong else FloodGateNeutral900,
            modifier = Modifier.testTag(if (feedback != null && state.feedbackIsError) "command_feedback" else "ack_line"))
    }
}

@Composable
private fun OtherGateRow(state: FleetUiState, d: DeviceSnapshot, onSelect: () -> Unit) {
    val risk = HomeRules.risk(d, state.alertsFor(d.id), state.connected, state.now)
    val position = d.status?.gatePosition ?: Position.UNKNOWN
    Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget).clip(RoundedCornerShape(FloodGateRadius.Chip))
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Show this floodgate", onClick = onSelect).testTag("gate_row_${d.id}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        Text(d.info.name ?: d.id, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900, maxLines = 1)
        Text(position.label(), style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        ToneChip(risk.label, risk.tone)
    }
}

@Composable
internal fun Hint(text: String) {
    Row(Modifier.fillMaxWidth().background(FloodGateNeutral50, RoundedCornerShape(FloodGateRadius.Chip))
        .padding(horizontal = Gap.S12, vertical = Gap.S8), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        Box(Modifier.padding(top = Gap.S4 / 2)) { StatusIcon(Tone.INFO) }
        Text(text, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral900, modifier = Modifier.testTag("gate_hint"))
    }
}

@Composable
private fun ConfirmCommandDialog(name: String, action: Action, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val (title, body, button) = when (action) {
        Action.OPEN -> Triple("Open $name?", "The device opens the gate and switches to MANUAL mode. Automatic close stays suspended until AUTO is re-armed.", "Open gate")
        Action.CLOSE -> Triple("Close $name?", "The device closes the gate and switches to MANUAL mode. Automatic close stays suspended until AUTO is re-armed.", "Close gate")
        Action.AUTO -> Triple("Switch $name to automatic?", "The decision service takes control again and can close the gate on confirmed water.", "Switch to automatic")
    }
    AlertDialog(onDismissRequest = onDismiss, shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
        iconContentColor = FloodGateNeutral900, titleContentColor = FloodGateNeutral900,
        icon = { AppIcon(action.icon(), null, FloodGateSize.IconLarge) },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600) },
        confirmButton = {
            Button(onClick = onConfirm, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong, contentColor = FloodGateNeutral0),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("fleet_confirm")) {
                Text(button, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Cancel", style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral600) } })
}

// ---- trend and camera ----

@Composable
private fun TrendCard(d: DeviceSnapshot, onOpen: (Rect?) -> Unit, reduced: Boolean) {
    val times = d.history.map { it.timestamp }.filter { it > 0 }
    val span = if (times.size < 2) null else span(times.max() - times.min())
    ExpandableCard("water_card", reduced, onOpen, description = "Recent water level. Opens water details.") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Water level", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
            if (span != null) Text(span, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
        if (d.history.isEmpty()) Text("No readings yet.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        else {
            WaterChart(d, percentMode = false, height = FloodGateSize.ChartHeight)
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.S16)) {
                Legend(FloodGatePrimary, false, "Water")
                if (d.config != null) Legend(FloodGateDanger, true, "Alarm line")
            }
        }
    }
}

/** "Last 45 min", "Last 2 h", "Last 3 days": how much history the chart actually holds. */
private fun span(ms: Long): String {
    val min = (ms / 60_000).coerceAtLeast(1)
    return when {
        min < 90 -> "Last $min min"
        min < 48 * 60 -> "Last ${(min + 30) / 60} h"
        else -> "Last ${min / (24 * 60)} days"
    }
}

/** The camera in one line. Confidence, agreement and the decision live in Camera details. */
@Composable
private fun CameraRow(state: FleetUiState, d: DeviceSnapshot, onOpen: (Rect?) -> Unit, reduced: Boolean) {
    val v = d.vision
    val camera = ConsoleRules.camera(v, state.now)
    val sees = v?.severity != null && v.severity != Severity.NONE
    val summary = when (camera) {
        CameraState.LIVE -> if (sees) "Sees water · ${v?.severity.word()}" else "Live · no water seen"
        CameraState.STALE -> "No new picture for over 10 seconds"
        CameraState.OFF -> "Off"
    }
    ExpandableCard("vision_card", reduced, onOpen, description = "Camera, $summary. Opens camera details.") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            WithContentColor(FloodGateNeutral600) { AppIcon(AppIcons.Vision, null, FloodGateSize.IconLarge) }
            Column(Modifier.weight(1f)) {
                Text("Camera", style = MaterialTheme.typography.bodyLarge, color = FloodGateNeutral900)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("camera_summary"))
            }
            if (camera == CameraState.LIVE && sees) ToneChip("Water", v?.severity.tone())
            WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Forward, null, FloodGateSize.Icon) }
        }
    }
}

internal fun CameraState.label() = when (this) { CameraState.LIVE -> "Live"; CameraState.STALE -> "Stale"; CameraState.OFF -> "Off" }
internal fun CameraState.tone() = when (this) { CameraState.LIVE -> Tone.OK; CameraState.STALE -> Tone.WARN; CameraState.OFF -> Tone.NEUTRAL }

internal fun percent(value: Double?) = value?.let { "%.1f%%".format(it) } ?: "Unknown"

// ---- shared pieces ----

/**
 * A card whose whole surface opens its detail (Fitts). Its bounds are reported so the detail grows out of
 * exactly this card and shrinks back into it. TalkBack reads it as one button with [description].
 */
@Composable
private fun ExpandableCard(tag: String, reduced: Boolean, onOpen: (Rect?) -> Unit, surface: Color = FloodGateNeutral0,
                           border: Color = FloodGateNeutral200, pulse: Any? = null, description: String? = null,
                           content: @Composable ColumnScope.() -> Unit) {
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val source = remember { MutableInteractionSource() }
    Surface(onClick = { onOpen(bounds) }, interactionSource = source, color = surface, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, border),
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { bounds = it.boundsInRoot() }.pressScale(source, reduced)
            .confirmPulse(pulse, reduced).testTag(tag)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        Column(Modifier.padding(Gap.S16), verticalArrangement = Arrangement.spacedBy(Gap.S12), content = content)
    }
}

/** Label/value pair used in detail panels. Values wrap below labels when space is tight. */
@Composable
internal fun FactRow(label: String, value: String, tag: String? = null, tone: Tone? = null) {
    val v: @Composable (Modifier) -> Unit = { m ->
        Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
            tone?.let { StatusIcon(it) }
            Text(value, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900,
                modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
        }
    }
    if (isCompact()) Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600); v(Modifier)
    } else Row(Modifier.fillMaxWidth().heightIn(min = Gap.S24).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
        v(Modifier)
    }
}

/** "Device online/offline", "Vision live/stale/offline" and "Firebase offline". Detail screens only. */
@Composable
internal fun ConnectionChips(state: FleetUiState, device: DeviceSnapshot?) {
    FlowRowCompat(Modifier.testTag("connection_chips")) {
        if (!state.connected) ToneChip("Firebase offline", Tone.NEUTRAL, icon = null, modifier = Modifier.testTag("chip_firebase"))
        if (device != null) {
            val online = state.online(device)
            ToneChip(if (online) "Device online" else "Device offline", if (online) Tone.OK else Tone.NEUTRAL,
                modifier = Modifier.testTag("chip_device"))
            when (ConsoleRules.camera(device.vision, state.now)) {
                CameraState.LIVE -> ToneChip("Vision live", Tone.OK)
                CameraState.STALE -> ToneChip("Vision stale", Tone.WARN)
                CameraState.OFF -> ToneChip("Vision offline", Tone.NEUTRAL)
            }
        }
    }
}

/** Chips wrap onto a second line on narrow phones instead of clipping. */
@Composable
internal fun FlowRowCompat(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val gap = Gap.S8.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        var x = 0; var y = 0; var rowHeight = 0
        val positions = placeables.map { p ->
            if (x > 0 && x + p.width > constraints.maxWidth) { x = 0; y += rowHeight + gap; rowHeight = 0 }
            val at = x to y
            x += p.width + gap; rowHeight = maxOf(rowHeight, p.height)
            at
        }
        layout(constraints.maxWidth, if (placeables.isEmpty()) 0 else y + rowHeight) {
            placeables.forEachIndexed { i, p -> p.place(positions[i].first, positions[i].second) }
        }
    }
}

@Composable
private fun ElsewhereStrip(other: DeviceSnapshot, reduced: Boolean, onSwitch: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val name = other.info.name ?: other.id
    val what = other.decision?.severity.word()?.let { "$it flood risk" } ?: "Active incident"
    Surface(onClick = onSwitch, interactionSource = source, color = FloodGateNeutral900, shape = RoundedCornerShape(FloodGateRadius.Card),
        modifier = Modifier.fillMaxWidth().pressScale(source, reduced).testTag("elsewhere_strip")
            .semantics { contentDescription = "$what at $name. Switch to it." }) {
        Row(Modifier.heightIn(min = FloodGateSize.TouchTarget).padding(horizontal = Gap.S16, vertical = Gap.S12),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            WithContentColor(FloodGateDangerBorder) { AppIcon(AppIcons.Flood, null, FloodGateSize.IconLarge) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Text(name, color = FloodGateNeutral0, style = MaterialTheme.typography.titleSmall)
                Text(what, color = FloodGateStripSecondaryText, style = MaterialTheme.typography.bodySmall)
            }
            Text("Switch", color = FloodGateStripAction, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Shaped like the screen it stands in for: a tall status card, the gate, the chart. */
@Composable
private fun HomeSkeleton() {
    Column(Modifier.testTag("home_skeleton"), verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        SkeletonCard(lines = 4)
        SkeletonCard(lines = 2)
        SkeletonCard(lines = 3)
    }
}

@Composable
internal fun ErrorNotice(message: String, onRetry: () -> Unit) {
    Surface(color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Gap.S16, end = Gap.S4, top = Gap.S4, bottom = Gap.S4),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
            WithContentColor(FloodGateNeutral600) { AppIcon(AppIcons.Error, null, FloodGateSize.IconLarge) }
            Text(message, Modifier.weight(1f), color = FloodGateNeutral900, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Retry", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
            }
        }
    }
}

/**
 * Pull to refresh for a scrolling column. The content follows the finger with growing resistance (it never
 * hard-stops); past the threshold, release refreshes and the spinner holds until fresh data arrives.
 * Below the threshold it springs back. Reduced motion: the same tracking, but it settles without animating.
 * TalkBack users get a "Refresh" action on the page instead of the gesture.
 */
@Composable
private fun PullToRefresh(refreshing: Boolean, onRefresh: () -> Unit, reduced: Boolean, modifier: Modifier,
                          content: @Composable (NestedScrollConnection) -> Unit) {
    val threshold = with(LocalDensity.current) { (Gap.S48 + Gap.S24).toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val latestRefreshing by rememberUpdatedState(refreshing)
    val connection = remember(threshold, reduced) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull <= 0f || available.y >= 0f) return Offset.Zero
                val used = maxOf(available.y, -pull)
                pull += used
                return Offset(0f, used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.Drag || available.y <= 0f || latestRefreshing) return Offset.Zero
                pull += available.y * 0.5f
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (pull >= threshold) onRefresh()
                if (reduced) pull = 0f else animate(pull, 0f, animationSpec = tween(Motion.EXIT_MS + Motion.EXIT_MS / 2, easing = EaseOut)) { v, _ -> pull = v }
                return available
            }
        }
    }
    // Rubber band: the further past the threshold, the less it follows.
    val offset = threshold * (1f - 1f / (1f + pull / threshold))
    val shown = if (refreshing) maxOf(offset, threshold * 0.5f) else offset
    Box(modifier) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = offset }) { content(connection) }
        if (shown > 0f) Surface(shape = CircleShape, color = FloodGateNeutral0, shadowElevation = 2.dp,
            border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200),
            modifier = Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = shown - size.height / 2; alpha = (shown / (threshold * 0.5f)).coerceIn(0f, 1f) }
                .size(Gap.S40).testTag("refresh_indicator").semantics { contentDescription = if (refreshing) "Refreshing" else "Pull to refresh" }) {
            Box(contentAlignment = Alignment.Center) {
                if (refreshing) CircularProgressIndicator(Modifier.size(FloodGateSize.Icon), color = FloodGatePrimary, strokeWidth = Gap.S4 / 2)
                else CircularProgressIndicator(progress = (pull / threshold).coerceIn(0f, 1f), modifier = Modifier.size(FloodGateSize.Icon)
                    .graphicsLayer { rotationZ = pull / threshold * 180f }, color = FloodGatePrimary, strokeWidth = Gap.S4 / 2)
            }
        }
    }
}
