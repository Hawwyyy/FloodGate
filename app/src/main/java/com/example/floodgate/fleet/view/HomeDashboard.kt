package com.example.floodgate.fleet.view

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import com.example.floodgate.R
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*

private val Gap = FloodGateSpacing

/**
 * The Home tab for the selected floodgate.
 * Hierarchy: status banner and active alerts > what is happening > gate control > water and camera.
 */
@Composable
fun HomeDashboard(
    state: FleetUiState,
    onSend: (Action) -> Unit,
    onSelect: (String) -> Unit,
    onOpenSwitcher: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenWater: () -> Unit,
    onOpenCamera: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDevices: () -> Unit = {}
) {
    val reduced = rememberReducedMotion()
    val selected = state.selected
    var confirm by remember { mutableStateOf<Action?>(null) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = Gap.S20, vertical = Gap.S16).testTag("fleet_home"),
        verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        TopBar(state, selected, onOpenSwitcher, onOpenAlerts, reduced)
        when {
            state.error != null && selected == null -> StateMessage(Icons.Filled.Warning, "Can't load your floodgates",
                state.error, "Retry", onRetry, danger = true, modifier = Modifier.testTag("home_error"))
            state.loading -> HomeSkeleton()
            selected == null -> StateMessage(Icons.Filled.Add, "No floodgates registered yet.",
                "An administrator adds floodgates from the Floodgates tab.", "Open Floodgates", onOpenDevices,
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
                    DeviceBody(state, device, { confirm = it }, onOpenWater, onOpenCamera, reduced)
                }
            }
        }
    }

    confirm?.let { action -> ConfirmCommandDialog(selected?.id.orEmpty(), action, onConfirm = { confirm = null; onSend(action) },
        onDismiss = { confirm = null }) }
}

/** Most recent active incident on another floodgate. */
private fun elsewhere(state: FleetUiState) = state.devices
    .filter { it.id != state.selected?.id && ConsoleRules.activeIncident(it) }
    .maxByOrNull { it.decision?.timestamp ?: 0L }

@Composable
private fun ConfirmCommandDialog(id: String, action: Action, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val (title, body, button) = when (action) {
        Action.OPEN -> Triple("Open $id?", "The device opens the gate and switches to MANUAL mode. Automatic close stays suspended until AUTO is re-armed.", "Send OPEN")
        Action.CLOSE -> Triple("Close $id?", "The device closes the gate and switches to MANUAL mode. Automatic close stays suspended until AUTO is re-armed.", "Send CLOSE")
        Action.AUTO -> Triple("Re-arm AUTO on $id?", "The decision service takes control again and can close the gate on confirmed water.", "Send AUTO")
    }
    AlertDialog(onDismissRequest = onDismiss, shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
        icon = { Icon(when (action) { Action.CLOSE -> Icons.Filled.Lock; Action.OPEN -> Icons.Filled.KeyboardArrowUp
            Action.AUTO -> Icons.Filled.Refresh }, null, tint = FloodGateNeutral900) },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600) },
        confirmButton = {
            Button(onClick = onConfirm, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("fleet_confirm")) {
                Text(button, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Cancel", style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral600) } })
}

@Composable
private fun TopBar(state: FleetUiState, selected: DeviceSnapshot?, onSwitcher: () -> Unit, onAlerts: () -> Unit, reduced: Boolean) {
    val source = remember { MutableInteractionSource() }
    val activeAlerts = state.data.alerts.count { it.active }
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onSwitcher, enabled = state.devices.isNotEmpty(), interactionSource = source, color = Color.Transparent,
                shape = RoundedCornerShape(FloodGateRadius.Card),
                modifier = Modifier.weight(1f).pressScale(source, reduced).testTag("device_switcher")
                    .semantics { contentDescription = "Switch floodgate. Viewing ${selected?.id ?: "none"}" }) {
                Row(Modifier.heightIn(min = FloodGateSize.TouchTarget).padding(vertical = Gap.S4),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(selected?.info?.name ?: selected?.id ?: "FloodGate", style = MaterialTheme.typography.titleLarge,
                            color = FloodGateNeutral900, maxLines = 1)
                        if (selected != null) Text(listOfNotNull(selected.id.takeIf { selected.info.name != null }, selected.info.location)
                            .joinToString(" · ").ifEmpty { "No location set" },
                            style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, maxLines = 1,
                            modifier = Modifier.testTag("switcher_position"))
                    }
                    if (state.devices.size > 1) Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(FloodGateSize.IconLarge), tint = FloodGateNeutral900)
                }
            }
            Box {
                IconButton(onClick = onAlerts, modifier = Modifier.size(FloodGateSize.TouchTarget)) {
                    Icon(painterResource(R.drawable.dashboard_notification),
                        if (activeAlerts > 0) "Alerts, $activeAlerts active" else "Alerts",
                        Modifier.size(FloodGateSize.IconLarge), tint = FloodGateNeutral900)
                }
                if (activeAlerts > 0) Text("$activeAlerts", Modifier.align(Alignment.TopEnd)
                    .background(FloodGateDanger, RoundedCornerShape(FloodGateRadius.Chip))
                    .padding(horizontal = Gap.S4).clearAndSetSemantics {},
                    color = FloodGateNeutral0, style = MaterialTheme.typography.labelSmall)
            }
        }
        ConnectionChips(state, selected)
    }
}

/** "Device online/offline", "Vision live/stale/offline" and "Firebase offline". */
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
    val label = "${other.info.name ?: other.id} · ${other.decision?.state?.name ?: "Incident"}"
    Surface(onClick = onSwitch, interactionSource = source, color = FloodGateNeutral900, shape = RoundedCornerShape(FloodGateRadius.Card),
        modifier = Modifier.fillMaxWidth().pressScale(source, reduced).testTag("elsewhere_strip")
            .semantics { contentDescription = "Incident on $label. Switch to it." }) {
        Row(Modifier.heightIn(min = FloodGateSize.TouchTarget).padding(horizontal = Gap.S16, vertical = Gap.S12),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            Icon(Icons.Filled.Warning, null, Modifier.size(FloodGateSize.Icon), tint = FloodGateDangerBorder)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Text(label, color = FloodGateNeutral0, style = MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(other.decision?.severity?.name, other.decision?.incidentId).joinToString(" · "),
                    color = FloodGateStripSecondaryText, style = MaterialTheme.typography.bodySmall)
            }
            Text("Switch", color = FloodGateStripAction, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DeviceBody(state: FleetUiState, d: DeviceSnapshot, request: (Action) -> Unit,
                       onOpenWater: () -> Unit, onOpenCamera: () -> Unit, reduced: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        ConsoleRules.banner(d, state.connected, state.now)?.let { StatusBanner(it) }
        state.alertsFor(d.id).forEach { AlertNotice(it, state.now) }
        ExplanationCard(ConsoleRules.explanation(d, state.connected, state.now))
        GateCard(state, d, request, reduced)
        SectionLabel("Conditions")
        WaterSummary(state, d, onOpenWater)
        VisionSummary(state, d, onOpenCamera)
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, Modifier.padding(top = Gap.S8).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
        color = FloodGateNeutral600)
}

@Composable
private fun StatusBanner(banner: Banner) {
    val c = banner.tone.bannerColors()
    val danger = banner.tone == Tone.DANGER
    Surface(color = c.surface, contentColor = c.content, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, c.border),
        modifier = Modifier.fillMaxWidth().testTag("state_banner").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(Gap.S16), horizontalArrangement = Arrangement.spacedBy(Gap.S12), verticalAlignment = Alignment.Top) {
            StatusIcon(banner.tone, FloodGateSize.IconLarge)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
                Text(banner.text, style = MaterialTheme.typography.titleMedium,
                    color = FloodGateNeutral900, modifier = Modifier.testTag("banner_title"))
                if (banner.severity != null && banner.severity != Severity.NONE)
                    ToneChip("Severity ${banner.severity.name}", banner.severity.tone(), onTint = danger)
            }
        }
    }
}

@Composable
private fun AlertNotice(alert: Alert, now: Long) {
    Surface(color = FloodGateDangerSoft, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, FloodGateDangerBorder), modifier = Modifier.fillMaxWidth().testTag("active_alert")) {
        Row(Modifier.padding(Gap.S12), horizontalArrangement = Arrangement.spacedBy(Gap.S8), verticalAlignment = Alignment.Top) {
            Icon(painterResource(R.drawable.dashboard_notification), null, Modifier.size(FloodGateSize.Icon), tint = FloodGateDangerStrong)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Text("${alert.severity?.name ?: "UNKNOWN"} · ${alert.state} · ${ago(alert.timestamp, now)}",
                    style = MaterialTheme.typography.labelMedium, color = FloodGateDangerStrong)
                Text(alert.message, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
            }
        }
    }
}

@Composable
private fun ExplanationCard(e: Explanation) {
    FleetCard(Modifier.testTag("explanation")) {
        CardTitleRow("What is happening")
        Text(e.situation, style = MaterialTheme.typography.titleLarge, color = FloodGateNeutral900, modifier = Modifier.testTag("situation"))
        Fact("Effect", e.effect)
        Fact("Next step", e.next)
    }
}

@Composable
private fun Fact(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
    }
}

/** Label/value pair used in facts panels. Values wrap below labels when space is tight. */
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

internal fun Position.label() = when (this) { Position.OPEN -> "Open"; Position.CLOSED -> "Closed"; Position.UNKNOWN -> "Unknown" }

@Composable
private fun GateCard(state: FleetUiState, d: DeviceSnapshot, request: (Action) -> Unit, reduced: Boolean) {
    val s = d.status
    val online = state.online(d)
    val enabled = state.canCommand(d)
    val inFlight = state.inFlight[d.id]
    val live = d.pending?.takeIf { ConsoleRules.pendingLive(d, state.now) }
    FleetCard(Modifier.testTag("gate_card")) {
        CardTitleRow("Gate control")
        ValueWithNote(s?.gatePosition?.label() ?: "Unknown", if (online) "${s?.controlMode ?: "Unknown"} mode" else "last known",
            valueTag = "gate_position")
        val buttons: @Composable (Modifier) -> Unit = { m ->
            Action.values().forEach { a ->
                CommandButton(a, current = when (a) { Action.OPEN -> s?.gatePosition == Position.OPEN
                    Action.CLOSE -> s?.gatePosition == Position.CLOSED; Action.AUTO -> s?.controlMode == "AUTO" },
                    pending = live?.action == a || inFlight == a, enabled = enabled, request = request, modifier = m, reduced = reduced)
            }
        }
        if (isCompact()) Column(verticalArrangement = Arrangement.spacedBy(Gap.S8)) { buttons(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap.S8)) { buttons(Modifier.weight(1f)) }
        Divider(color = FloodGateNeutral200)
        FactRow("Operating mode", s?.controlMode ?: "Unknown")
        FactRow("Requested action", d.pending?.action?.name ?: "—")
        FactRow("Requested by", ConsoleRules.requestedBy(d.pending?.issuedBy, d, state.session?.uid))
        val ackTone = when {
            d.ack != null -> if (d.ack.result == "APPLIED") Tone.OK else Tone.DANGER
            ConsoleRules.pendingExpired(d, state.now) -> Tone.WARN
            else -> null
        }
        FactRow("Acknowledgement", ConsoleRules.ackLabel(d, state.now), tag = "ack_line", tone = ackTone)
        ConsoleRules.gateHints(d, state.role, state.connected, state.now).forEach { Hint(it) }
        state.feedback?.takeIf { state.selected?.id == d.id }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (state.feedbackIsError) FloodGateDangerStrong else FloodGateNeutral900,
                modifier = Modifier.testTag("command_feedback").semantics { liveRegion = LiveRegionMode.Polite })
        }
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
private fun CommandButton(action: Action, current: Boolean, pending: Boolean, enabled: Boolean, request: (Action) -> Unit,
                          modifier: Modifier, reduced: Boolean) {
    val source = remember { MutableInteractionSource() }
    val clickable = enabled && !pending
    OutlinedButton(onClick = { request(action) }, enabled = clickable, shape = RoundedCornerShape(FloodGateRadius.Card),
        interactionSource = source, contentPadding = PaddingValues(horizontal = Gap.S12),
        border = BorderStroke(if (current) Gap.S4 / 2 else FloodGateSize.Hairline, when {
            current -> FloodGatePrimary; clickable -> FloodGateNeutral450; else -> FloodGateNeutral300 }),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (current) FloodGatePrimarySoft else FloodGateNeutral0, contentColor = FloodGateNeutral900,
            disabledContainerColor = if (current) FloodGatePrimarySoft else FloodGateNeutral0,
            disabledContentColor = if (current) FloodGatePrimaryStrong else FloodGateNeutral500),
        modifier = modifier.heightIn(min = FloodGateSize.TouchTarget).pressScale(source, reduced)
            .testTag("gate_${action.name.lowercase()}")
            .semantics { selected = current; stateDescription = when { pending -> "Pending"; current -> "Current"
                !enabled -> "Unavailable"; else -> "" } }) {
        when {
            pending -> { CircularProgressIndicator(Modifier.size(FloodGateSize.IconSmall), color = FloodGatePrimary, strokeWidth = Gap.S4 / 2)
                Spacer(Modifier.width(Gap.S8)) }
            current -> { Icon(Icons.Filled.Check, null, Modifier.size(FloodGateSize.IconSmall)); Spacer(Modifier.width(Gap.S4)) }
        }
        Text(action.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun WaterSummary(state: FleetUiState, d: DeviceSnapshot, onOpen: () -> Unit) {
    val s = d.status
    val online = state.online(d)
    FleetCard(Modifier.testTag("water_card")) {
        CardTitleRow("Water") { DetailsButton("Water details", onOpen, "open_water") }
        ValueWithNote(percent(d.latest?.percentage ?: s?.waterLevelPercent), if (online) "water level" else "last known",
            style = MaterialTheme.typography.titleLarge)
        FactRow("Detection", ConsoleRules.water(s), tone = when { s?.sensorFault == true -> Tone.DANGER
            s?.waterDetected == true -> Tone.WARN; s == null -> Tone.NEUTRAL; else -> Tone.OK })
        FactRow("Current ADC", (d.latest?.raw ?: s?.waterLevelRaw)?.toString() ?: "Unknown")
        WaterChart(d, percentMode = false, height = FloodGateSize.ChartHeight)
    }
}

@Composable
private fun VisionSummary(state: FleetUiState, d: DeviceSnapshot, onOpen: () -> Unit) {
    val v = d.vision
    val camera = ConsoleRules.camera(v, state.now)
    FleetCard(Modifier.testTag("vision_card")) {
        CardTitleRow("Camera and decision") { DetailsButton("Camera details", onOpen, "open_camera") }
        FactRow("Camera", camera.label(), tone = camera.tone())
        FactRow("Observation age", if (v == null || v.observedAt <= 0) "—" else ago(v.observedAt, state.now))
        FactRow("Vision level", percent(v?.cvLevel))
        FactRow("Vision severity", v?.severity?.name ?: "—", tone = v?.severity?.tone())
        FactRow("Confidence", v?.conf?.let { "%.2f".format(it) } ?: "—")
        FactRow("Agreement", ConsoleRules.agreement(d, state.now))
        Divider(color = FloodGateNeutral200)
        FactRow("Decision state", d.decision?.state?.name ?: "—", tag = "decision_state")
        FactRow("Decision severity", d.decision?.severity?.name ?: "—", tone = d.decision?.severity?.tone())
        FactRow("Incident", d.decision?.incidentId?.takeIf { ConsoleRules.activeIncident(d) } ?: "None")
    }
}

@Composable
internal fun DetailsButton(description: String, onClick: () -> Unit, tag: String) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag(tag)
        .semantics { contentDescription = description }) {
        Text("Details", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
        Icon(Icons.Filled.KeyboardArrowRight, null, Modifier.size(FloodGateSize.Icon), tint = FloodGatePrimaryStrong)
    }
}

internal fun CameraState.label() = when (this) { CameraState.LIVE -> "Live"; CameraState.STALE -> "Stale"; CameraState.OFF -> "Off" }
internal fun CameraState.tone() = when (this) { CameraState.LIVE -> Tone.OK; CameraState.STALE -> Tone.WARN; CameraState.OFF -> Tone.NEUTRAL }

internal fun percent(value: Double?) = value?.let { "%.1f%%".format(it) } ?: "Unknown"

@Composable
private fun HomeSkeleton() {
    Column(Modifier.testTag("home_skeleton"), verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        SkeletonCard(lines = 2)
        SkeletonCard(lines = 3)
        SkeletonCard(lines = 4)
    }
}

@Composable
internal fun ErrorNotice(message: String, onRetry: () -> Unit) {
    Surface(color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Gap.S16, end = Gap.S4, top = Gap.S4, bottom = Gap.S4),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
            Icon(Icons.Filled.Warning, null, Modifier.size(FloodGateSize.Icon), tint = FloodGateNeutral600)
            Text(message, Modifier.weight(1f), color = FloodGateNeutral900, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Retry", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
            }
        }
    }
}
