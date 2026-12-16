package com.example.floodgate.fleet.view

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.example.floodgate.fleet.model.DeviceSnapshot
import com.example.floodgate.fleet.presenter.CameraState
import com.example.floodgate.fleet.presenter.ConsoleRules
import com.example.floodgate.fleet.presenter.FleetUiState
import com.example.floodgate.fleet.presenter.Tone
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

private val Gap = FloodGateSpacing
private const val ADC_MAX = 4095f

/** Header shared by the detail screens: back, title, the floodgate it belongs to. */
@Composable
internal fun DetailHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
        IconButton(onClick = onBack, modifier = Modifier.size(FloodGateSize.TouchTarget),
            colors = IconButtonDefaults.iconButtonColors(contentColor = FloodGateNeutral900)) {
            AppIcon(AppIcons.Back, "Back", FloodGateSize.IconLarge)
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = FloodGateNeutral900, modifier = Modifier.semantics { heading() })
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
    }
}

/** Water: telemetry history (last 120 readings), unit toggle, and the confirmation metrics. */
@Composable
fun WaterScreen(state: FleetUiState, onBack: () -> Unit, modifier: Modifier = Modifier, percentByDefault: Boolean = false) {
    BackHandler(onBack = onBack)
    val d = state.selected
    // Starts in the unit chosen in Settings; the toggle here still switches it for this visit.
    var percentMode by rememberSaveable { mutableStateOf(percentByDefault) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gap.S20).testTag("water_screen"),
        verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        DetailHeader("Water", d?.let { it.info.name ?: it.id } ?: "No floodgate", onBack)
        if (d == null) StateMessage(AppIcons.Empty, "No floodgates registered yet.", "Water readings appear once a floodgate is added.")
        else WaterBody(state, d, percentMode) { percentMode = it }
    }
}

@Composable
private fun WaterBody(state: FleetUiState, d: DeviceSnapshot, percentMode: Boolean, onUnit: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        ConnectionChips(state, d)
        // The full "What is happening" panel; Home shows its first line only.
        val e = ConsoleRules.explanation(d, state.connected, state.now)
        FleetCard(Modifier.testTag("explanation")) {
            CardTitleRow("What is happening")
            Text(e.situation, style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900, modifier = Modifier.testTag("situation"))
            ExplanationFact("Effect", e.effect)
            ExplanationFact("Next step", e.next)
        }
        FleetCard(Modifier.testTag("water_chart_card")) {
            CardTitleRow("History") { UnitToggle(percentMode, onUnit) }
            if (d.history.isEmpty()) Text("No readings yet.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
            WaterChart(d, percentMode, FloodGateSize.ChartHeight * 2)
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.S16)) {
                Legend(FloodGatePrimary, false, if (percentMode) "Probe %" else "Probe ADC")
                if (percentMode) Legend(FloodGateNeutral500, true, "Vision level")
                else Legend(FloodGateDanger, true, "Threshold")
            }
        }
        val s = d.status
        FleetCard {
            CardTitleRow("Readings")
            FactRow("Current ADC", (d.latest?.raw ?: s?.waterLevelRaw)?.toString() ?: "Unknown")
            FactRow("Water level", percent(d.latest?.percentage ?: s?.waterLevelPercent))
            FactRow("Configured threshold", d.config?.thresholdRaw?.toString() ?: "Unknown")
            FactRow("Continuous confirmation", ConsoleRules.confirmation(s, d.config, state.now), tag = "confirmation")
            FactRow("Vision level", percent(d.vision?.cvLevel))
            FactRow("Vision severity", d.vision?.severity?.name ?: "—", tone = d.vision?.severity?.tone())
        }
        // The last command in full: Home only mentions it while it is pending or went wrong.
        FleetCard(Modifier.testTag("command_card")) {
            CardTitleRow("Last command")
            FactRow("Operating mode", s?.controlMode ?: "Unknown")
            FactRow("Requested action", d.pending?.action?.name ?: "—")
            FactRow("Requested by", ConsoleRules.requestedBy(d.pending?.issuedBy, d, state.session?.uid))
            val ackTone = when {
                d.ack != null -> if (d.ack.result == "APPLIED") Tone.OK else Tone.DANGER
                ConsoleRules.pendingExpired(d, state.now) -> Tone.WARN
                else -> null
            }
            FactRow("Acknowledgement", ConsoleRules.ackLabel(d, state.now), tag = "ack_detail", tone = ackTone)
        }
    }
}

@Composable
private fun ExplanationFact(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitToggle(percent: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        listOf(false to "Raw ADC", true to "Percent").forEach { (value, label) ->
            FilterChip(selected = percent == value, onClick = { onChange(value) }, label = { Text(label, style = MaterialTheme.typography.labelLarge) },
                shape = RoundedCornerShape(FloodGateRadius.Chip),
                leadingIcon = if (percent == value) { { AppIcon(AppIcons.Selected, null, FloodGateSize.IconSmall) } } else null,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FloodGatePrimarySoft,
                    selectedLabelColor = FloodGatePrimaryStrong, selectedLeadingIconColor = FloodGatePrimaryStrong, labelColor = FloodGateNeutral600),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag(if (value) "unit_percent" else "unit_raw")
                    .semantics { selected = percent == value })
        }
    }
}

@Composable
internal fun Legend(color: Color, dashed: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
        Canvas(Modifier.size(Gap.S16, Gap.S4)) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height / 1.5f,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6f, 4f)) else null)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
    }
}

/**
 * Probe history on a time axis. Raw mode plots ADC 0–4095 with the configured threshold;
 * percent mode plots 0–100 and overlays the last 10 minutes of vision cvLevel.
 */
@Composable
internal fun WaterChart(d: DeviceSnapshot, percentMode: Boolean, height: Dp) {
    val points = d.history.mapNotNull { r -> (if (percentMode) r.percentage?.toFloat() else r.raw?.toFloat())?.let { r.timestamp to it } }
    val vision = if (percentMode) d.visionTrail.mapNotNull { v -> v.cvLevel?.let { v.observedAt to it.toFloat() } } else emptyList()
    val max = if (percentMode) 100f else ADC_MAX
    val threshold = if (percentMode) null else d.config?.thresholdRaw?.toFloat()
    val latest = points.lastOrNull()?.second
    // The series draws in left to right, the direction time flows, once per floodgate. Live readings
    // arriving afterwards extend the line without replaying it. The threshold is a reference, so it never animates.
    val reveal = rememberReveal(d.id, rememberReducedMotion())
    val dangerColor = FloodGateDanger
    val visionColor = FloodGateNeutral500
    val probeColor = FloodGatePrimary
    val description = "Water history, ${points.size} readings. Latest ${latest?.let { if (percentMode) "%.1f percent".format(it) else "ADC ${it.toInt()}" } ?: "unknown"}." +
        (threshold?.let { " Dashed red line is the threshold, ADC ${it.toInt()}." } ?: "")
    Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(FloodGateRadius.Chip)).background(FloodGateNeutral50)
        .testTag("water_chart").semantics { contentDescription = description }) {
        val pad = Gap.S8.toPx()
        val times = points.map { it.first } + vision.map { it.first }
        val t0 = times.minOrNull() ?: 0L
        val t1 = (times.maxOrNull() ?: 1L).coerceAtLeast(t0 + 1)
        fun x(t: Long) = pad + (t - t0).toFloat() / (t1 - t0) * (size.width - pad * 2)
        fun y(v: Float) = size.height - pad - (v.coerceIn(0f, max) / max) * (size.height - pad * 2)
        threshold?.let { val ty = y(it)
            drawLine(dangerColor, Offset(0f, ty), Offset(size.width, ty), FloodGateSize.Hairline.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))) }
        fun line(series: List<Pair<Long, Float>>, color: Color, width: Float, dashed: Boolean) {
            if (series.size < 2) return
            val path = Path().apply { series.forEachIndexed { i, (t, v) -> if (i == 0) moveTo(x(t), y(v)) else lineTo(x(t), y(v)) } }
            drawPath(path, color, style = Stroke(width, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null))
        }
        clipRect(right = size.width * reveal.value) {
            line(vision, visionColor, (Gap.S4 / 2).toPx(), true)
            vision.forEach { (t, v) -> drawCircle(visionColor, (Gap.S4 / 2).toPx(), Offset(x(t), y(v))) }
            line(points, probeColor, (Gap.S4 / 2).toPx() * 1.25f, false)
        }
    }
}

/** Camera: the latest vision observation. The contract has no snapshot URL, so this shows the observation state. */
@Composable
fun CameraScreen(state: FleetUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val d = state.selected
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gap.S20).testTag("camera_screen"),
        verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        DetailHeader("Camera", d?.let { it.info.name ?: it.id } ?: "No floodgate", onBack)
        val v = d?.vision
        val camera = ConsoleRules.camera(v, state.now)
        if (d != null) ConnectionChips(state, d)
        if (d == null) StateMessage(AppIcons.Empty, "No floodgates registered yet.", "Camera observations appear once a floodgate is added.")
        else if (v == null) StateMessage(AppIcons.Empty, "No vision observations.", "The vision bridge hasn't reported for this floodgate yet.")
        else FleetCard(Modifier.testTag("camera_card")) {
            CardTitleRow("Latest observation") { ToneChip(camera.label(), camera.tone()) }
            if (camera == CameraState.STALE) Hint("Stale: no observation for more than 10 seconds. Values below are the last known.")
            FactRow("Camera id", v.cameraId ?: "Unknown")
            FactRow("Observation age", if (v.observedAt <= 0) "—" else ago(v.observedAt, state.now), tag = "observation_age")
            FactRow("Vision level", percent(v.cvLevel))
            FactRow("Severity", v.severity?.name ?: "—", tone = v.severity?.tone())
            FactRow("Confidence", v.conf?.let { "%.2f".format(it) } ?: "—")
            FactRow("Frames in agreement", v.framesAgree?.toString() ?: "—")
            FactRow("Agreement with probe", ConsoleRules.agreement(d, state.now))
        }
        if (d != null) FleetCard(Modifier.testTag("decision_card")) {
            CardTitleRow("Decision")
            FactRow("Decision state", d.decision?.state?.name ?: "—", tag = "decision_state")
            FactRow("Decision severity", d.decision?.severity?.name ?: "—", tone = d.decision?.severity?.tone())
            FactRow("Incident", d.decision?.incidentId?.takeIf { ConsoleRules.activeIncident(d) } ?: "None")
        }
    }
}
