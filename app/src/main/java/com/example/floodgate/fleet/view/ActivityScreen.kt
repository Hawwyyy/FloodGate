package com.example.floodgate.fleet.view

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

private val Gap = FloodGateSpacing
private const val ALL = "All"

/** Alerts (last 50) and events (last 200) across every floodgate, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(state: FleetUiState, onOpenDevice: (String) -> Unit, modifier: Modifier = Modifier, onRetry: () -> Unit = {}) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var device by rememberSaveable { mutableStateOf(ALL) }
    var source by rememberSaveable { mutableStateOf(ALL) }
    Column(modifier.fillMaxSize().testTag("activity_screen")) {
        Column(Modifier.padding(start = Gap.S20, end = Gap.S20, top = Gap.S20), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
            Text("Activity", style = MaterialTheme.typography.headlineMedium, color = FloodGateNeutral900, modifier = Modifier.semantics { heading() })
            Text("All floodgates", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = FloodGatePrimaryStrong,
            modifier = Modifier.padding(top = Gap.S8),
            indicator = { pos -> TabRowDefaults.Indicator(Modifier.tabIndicatorOffset(pos[tab]), color = FloodGatePrimary) },
            divider = { Divider(color = FloodGateNeutral200) }) {
            listOf("Alerts", "Events").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("tab_$label"),
                    text = { Text(label, style = MaterialTheme.typography.labelLarge) }, unselectedContentColor = FloodGateNeutral600)
            }
        }
        val devices = listOf(ALL) + (state.devices.map { it.id } + state.data.alerts.map { it.deviceId } +
            state.data.events.map { it.deviceId }).filter { it.isNotEmpty() }.distinct().sorted()
        if (tab == 0) AlertsList(state, device, devices, { device = it }, onOpenDevice, onRetry)
        else EventsList(state, device, devices, { device = it }, source, { source = it }, onRetry)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(options: List<String>, selected: String, tagPrefix: String, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        items(options) { f ->
            FilterChip(selected = f == selected, onClick = { onSelect(f) }, label = { Text(f, style = MaterialTheme.typography.labelLarge) },
                shape = RoundedCornerShape(FloodGateRadius.Chip),
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FloodGatePrimarySoft,
                    selectedLabelColor = FloodGatePrimaryStrong, selectedLeadingIconColor = FloodGatePrimaryStrong, labelColor = FloodGateNeutral600),
                leadingIcon = if (f == selected) { { AppIcon(AppIcons.Selected, null, FloodGateSize.IconSmall) } } else null,
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("${tagPrefix}_$f").semantics { this.selected = f == selected })
        }
    }
}

@Composable
private fun AlertsList(state: FleetUiState, device: String, devices: List<String>, onDevice: (String) -> Unit,
                       onOpenDevice: (String) -> Unit, onRetry: () -> Unit) {
    val alerts = state.data.alerts.filter { device == ALL || it.deviceId == device }.sortedByDescending { it.timestamp }
    LazyColumn(contentPadding = PaddingValues(Gap.S20), verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
        item { Filters(devices, device, "alert_device", onDevice) }
        val error = state.data.alertsError
        when {
            error != null -> item { StateMessage(AppIcons.Error, "Can't load alerts", FleetPresenter.message(error), "Retry", onRetry, danger = true) }
            !state.data.alertsLoaded -> items(3) { SkeletonCard(lines = 2) }
            alerts.isEmpty() -> item { StateMessage(AppIcons.Ok, "No alerts.",
                if (device == ALL) "Alerts from the decision service appear here." else "Nothing for $device.",
                if (device != ALL) "Show all floodgates" else null, { onDevice(ALL) }) }
            else -> items(alerts, key = { "${it.incidentId}${it.timestamp}" }) { AlertRow(it, state.now, onOpenDevice) }
        }
    }
}

@Composable
private fun AlertRow(alert: Alert, now: Long, onOpenDevice: (String) -> Unit) {
    FleetCard(Modifier.testTag("alert_${alert.incidentId}")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
            ToneChip("${alert.severity?.name ?: "UNKNOWN"} · ${alert.state}", if (alert.active) alert.severity.tone() else Tone.NEUTRAL)
            Spacer(Modifier.weight(1f))
            Text(ago(alert.timestamp, now), style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
        Text(alert.message, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
        Text("${alert.deviceId} · ${alert.incidentId} · ${clock(alert.timestamp)}", style = MaterialTheme.typography.labelMedium,
            color = FloodGateNeutral600)
        if (alert.active) TextButton(onClick = { onOpenDevice(alert.deviceId) }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget),
            contentPadding = PaddingValues(horizontal = Gap.S4)) {
            Text("View ${alert.deviceId}", color = FloodGatePrimaryStrong, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private val SOURCES = listOf(ALL, "Vision", "Decision", "Operator", "Device")

@Composable
private fun EventsList(state: FleetUiState, device: String, devices: List<String>, onDevice: (String) -> Unit,
                       source: String, onSource: (String) -> Unit, onRetry: () -> Unit) {
    val events = state.data.events.filter { e ->
        (device == ALL || e.deviceId == device) &&
            (source == ALL || ConsoleRules.source(e.type).name.equals(source, ignoreCase = true))
    }
    val groups = ConsoleRules.groupEvents(events)
    LazyColumn(contentPadding = PaddingValues(horizontal = Gap.S20, vertical = Gap.S12), verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
        item { Filters(SOURCES, source, "event_source", onSource) }
        item { Filters(devices, device, "event_device", onDevice) }
        val error = state.data.eventsError
        when {
            error != null -> item { StateMessage(AppIcons.Error, "Can't load events", FleetPresenter.message(error), "Retry", onRetry, danger = true) }
            !state.data.eventsLoaded -> item { SkeletonCard(lines = 4) }
            events.isEmpty() -> item { StateMessage(AppIcons.Empty, "No events.",
                if (source == ALL && device == ALL) "Device, decision and vision events appear here." else "Nothing matches these filters.",
                if (source != ALL || device != ALL) "Clear filters" else null, { onSource(ALL); onDevice(ALL) }) }
            else -> groups.forEach { (group, rows) ->
                item(key = "g_$group") {
                    Text(if (group == ConsoleRules.DEVICE_EVENTS) group else "Incident $group",
                        Modifier.padding(top = Gap.S12).semantics { heading() }.testTag("event_group"),
                        style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral600)
                }
                items(rows, key = { it.key }) { e -> EventRow(e) }
            }
        }
    }
}

@Composable
private fun EventRow(e: Log) {
    Row(Modifier.fillMaxWidth().padding(vertical = Gap.S8), horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
        Text(clock(e.timestamp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = FloodGateNeutral600, modifier = Modifier.width(Gap.S40 * 2))
        Box(Modifier.padding(top = Gap.S4 / 2)) {
            // Each source has its own glyph; the tone colour stays as before.
            val source = ConsoleRules.source(e.type)
            StatusIcon(when (source) { EventSource.VISION -> Tone.INFO; EventSource.DECISION -> Tone.WARN
                EventSource.OPERATOR -> Tone.MANUAL; EventSource.DEVICE -> Tone.NEUTRAL },
                icon = when (source) { EventSource.VISION -> AppIcons.Vision; EventSource.DECISION -> AppIcons.Decision
                    EventSource.OPERATOR -> AppIcons.Operator; EventSource.DEVICE -> AppIcons.Device })
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.S8), verticalAlignment = Alignment.CenterVertically) {
                Text(e.type, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Medium, color = FloodGateNeutral900, modifier = Modifier.weight(1f, fill = false))
                Text(e.deviceId, Modifier.background(FloodGateNeutral100Ramp, RoundedCornerShape(FloodGateRadius.Chip))
                    .padding(horizontal = Gap.S8, vertical = Gap.S4), style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
            }
            Text(e.message, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
    }
    Divider(color = FloodGateNeutral200)
}
