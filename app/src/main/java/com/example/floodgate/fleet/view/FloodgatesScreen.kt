package com.example.floodgate.fleet.view

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

private val Gap = FloodGateSpacing

/**
 * Devices tab: the floodgates linked to this account (deviceOwners[id] == uid). Tapping one makes it active and opens Home.
 * The Home Owner also links a floodgate by its device ID, unlinks one, registers a new one, and approves devices
 * that asked to join (deviceRequests). Approving binds the device but adds no owner: linking is always a separate step.
 */
@Composable
fun FloodgatesScreen(state: FleetUiState, onOpen: (String) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier,
                     onRetry: () -> Unit = {}, onLink: (String, (String?) -> Unit) -> Unit = { _, done -> done(null) },
                     onUnlink: (String, (String?) -> Unit) -> Unit = { _, done -> done(null) },
                     onApprove: (DeviceRequest, DeviceInfo, (String?) -> Unit) -> Unit = { _, _, done -> done(null) }) {
    val reduced = rememberReducedMotion()
    var linking by rememberSaveable { mutableStateOf(false) }
    var unlinking by rememberSaveable { mutableStateOf<String?>(null) }
    var approving by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    LazyColumn(modifier.fillMaxSize().testTag("floodgates_screen"), contentPadding = PaddingValues(Gap.S20),
        verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
        item {
            Column(Modifier.padding(bottom = Gap.S4), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Text("Floodgates", style = MaterialTheme.typography.headlineMedium, color = FloodGateNeutral900,
                    modifier = Modifier.semantics { heading() })
                Text(if (state.devices.isEmpty()) "Floodgates linked to this account appear here"
                    else "${state.devices.size} linked · tap one to view it",
                    style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = FloodGateDangerStrong,
                    modifier = Modifier.testTag("floodgates_notice")) }
            }
        }
        when {
            state.error != null && state.devices.isEmpty() -> item {
                StateMessage(AppIcons.Error, "Can't load floodgates", state.error, "Retry", onRetry, danger = true)
            }
            state.loading -> items(3) { SkeletonCard(lines = 3) }
            state.devices.isEmpty() -> item {
                StateMessage(AppIcons.Empty, "No devices linked to this account yet.",
                    if (state.isAdmin) "Link a floodgate you own by entering its device ID." else "Only the Home Owner can link floodgates.",
                    if (state.isAdmin) "Add device to account" else null, ({ linking = true }).takeIf { state.isAdmin },
                    modifier = Modifier.testTag("devices_empty"))
            }
            else -> {
                items(state.devices, key = { it.id }) { d ->
                    DeviceCard(state, d, d.id == state.selected?.id, reduced,
                        onUnlink = ({ unlinking = d.id }).takeIf { state.isAdmin }) { onOpen(d.id) }
                }
                if (state.isAdmin) item(key = "add") { AddCard({ linking = true }, reduced) }
            }
        }
        if (state.isAdmin && !state.loading) {
            item(key = "register") {
                TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("register_floodgate")) {
                    Text("Register a new floodgate", color = FloodGatePrimaryStrong, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (state.data.requests.isNotEmpty()) {
                item(key = "requests_title") {
                    Text("Pending devices", style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900,
                        modifier = Modifier.padding(top = Gap.S8).semantics { heading() })
                }
                items(state.data.requests, key = { "req_" + it.deviceId }) { r -> RequestCard(r) { approving = r.deviceId } }
            }
        }
    }

    if (linking) LinkDeviceDialog(onLink = onLink, onDismiss = { linking = false })
    unlinking?.let { id ->
        val name = state.devices.firstOrNull { it.id == id }?.info?.name ?: id
        ConfirmDialog("Unlink $name?", "It disappears from this account. The floodgate keeps working; link it again with its device ID.",
            "Unlink", "unlink_confirm", onConfirm = { unlinking = null; onUnlink(id) { notice = it } }, onDismiss = { unlinking = null })
    }
    approving?.let { id ->
        state.data.requests.firstOrNull { it.deviceId == id }?.let { r ->
            ApproveDialog(r, state.data.index.firstOrNull { it.id == id }, onApprove) { approving = null }
        } ?: run { approving = null }
    }
}

@Composable
private fun RequestCard(r: DeviceRequest, onApprove: () -> Unit) {
    FleetCard(Modifier.testTag("request_${r.deviceId}")) {
        Text(r.deviceId, style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        Text(r.email, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, maxLines = 1)
        Button(onClick = onApprove, shape = RoundedCornerShape(FloodGateRadius.Card),
            colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
            modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("approve_${r.deviceId}")) {
            Text("Approve", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Writes deviceOwners/{id} = this account, once the id passes the format, existence and ownership checks. */
@Composable
private fun LinkDeviceDialog(onLink: (String, (String?) -> Unit) -> Unit, onDismiss: () -> Unit) {
    var id by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val idError = if (id.isNotEmpty() && !DEVICE_ID.matches(id)) "3–40 lowercase letters, digits or underscores" else null
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
        title = { Text("Add device to account", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
                Text("Enter the device ID printed on your floodgate or shown when it was set up.",
                    style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                OutlinedTextField(id, { id = it.trim().lowercase().take(40); error = null }, label = { Text("Device ID") }, singleLine = true,
                    placeholder = { Text("floodgate_01") }, isError = idError != null || error != null,
                    supportingText = (idError ?: error)?.let { { Text(it, modifier = Modifier.testTag("link_error")) } },
                    shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.testTag("link_id"))
            }
        },
        confirmButton = {
            Button(onClick = { saving = true; onLink(id) { e -> saving = false; if (e == null) onDismiss() else error = e } },
                enabled = id.isNotEmpty() && idError == null && !saving, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("link_confirm")) {
                Text(if (saving) "Adding…" else "Add", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Cancel", color = FloodGateNeutral600, style = MaterialTheme.typography.labelLarge) } })
}

/** Approve a device's request: binding + index entry (existing name and location kept), request removed. No owner. */
@Composable
private fun ApproveDialog(r: DeviceRequest, existing: DeviceInfo?, onApprove: (DeviceRequest, DeviceInfo, (String?) -> Unit) -> Unit,
                          onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
        title = { Text("Approve ${r.deviceId}", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
                Text("Lets this device report to FloodGate. To see it here, add it to your account afterwards.",
                    style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                OutlinedTextField(name, { name = it.take(80); error = null }, label = { Text("Name") }, singleLine = true,
                    shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.testTag("approve_name"))
                OutlinedTextField(location, { location = it.take(120); error = null }, label = { Text("Location") }, singleLine = true,
                    shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.testTag("approve_location"))
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = FloodGateDangerStrong) }
            }
        },
        confirmButton = {
            Button(onClick = { saving = true; onApprove(r, DeviceInfo(r.deviceId, name.trim(), location.trim())) { e -> saving = false
                if (e == null) onDismiss() else error = e } },
                enabled = name.isNotBlank() && !saving, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("approve_confirm")) {
                Text(if (saving) "Approving…" else "Approve", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Cancel", color = FloodGateNeutral600, style = MaterialTheme.typography.labelLarge) } })
}

@Composable
private fun DeviceCard(state: FleetUiState, d: DeviceSnapshot, viewing: Boolean, reduced: Boolean, onUnlink: (() -> Unit)?,
                       onClick: () -> Unit) {
    val s = d.status
    val online = state.online(d)
    val source = remember { MutableInteractionSource() }
    val incident = ConsoleRules.activeIncident(d)
    Surface(onClick = onClick, interactionSource = source, color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(if (viewing) Gap.S4 / 2 else FloodGateSize.Hairline, if (viewing) FloodGatePrimary else FloodGateNeutral200),
        modifier = Modifier.fillMaxWidth().pressScale(source, reduced).testTag("device_card_${d.id}").semantics { selected = viewing }) {
        Column(Modifier.padding(Gap.S16), verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
                Column(Modifier.weight(1f)) {
                    Text(d.info.name ?: d.id, style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
                    Text(listOfNotNull(d.id.takeIf { d.info.name != null }, d.info.location ?: "No location set",
                        if (viewing) "viewing now" else null).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
                }
                FlowRowCompat(Modifier.widthIn(max = Gap.S48 * 3)) {
                    if (incident) ToneChip("Incident", Tone.DANGER, icon = AppIcons.Flood, modifier = Modifier.testTag("incident_${d.id}"))
                    ToneChip(if (online) "Online" else "Offline", if (online) Tone.OK else Tone.NEUTRAL)
                }
            }
            val camera = ConsoleRules.camera(d.vision, state.now)
            val stats: @Composable (Modifier) -> Unit = { m ->
                Stat("Gate", (s?.gatePosition?.label() ?: "Unknown") + (if (online) "" else "?"), if (online) Tone.OK else Tone.NEUTRAL, m,
                    when (s?.gatePosition) { Position.OPEN -> AppIcons.GateOpen; Position.CLOSED -> AppIcons.GateClosed; else -> AppIcons.Inactive })
                Stat("Mode", s?.controlMode ?: "Unknown", if (s?.manual == true) Tone.MANUAL else Tone.NEUTRAL, m,
                    when { s?.manual == true -> AppIcons.Manual; s?.controlMode == "AUTO" -> AppIcons.AutoMode; else -> AppIcons.Inactive })
                Stat("Water", ConsoleRules.water(s), when { s?.sensorFault == true -> Tone.DANGER; s?.waterDetected == true -> Tone.WARN
                    s == null -> Tone.NEUTRAL; else -> Tone.OK }, m)
                Stat("Camera", camera.label(), camera.tone(), m)
            }
            if (isCompact()) Column(verticalArrangement = Arrangement.spacedBy(Gap.S8)) { stats(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(Gap.S8)) { stats(Modifier.weight(1f)) }
            FactRow("Decision", listOfNotNull(d.decision?.state?.name, d.decision?.severity?.name).joinToString(" · ").ifEmpty { "—" },
                tone = d.decision?.severity?.tone())
            if (d.bindings.loaded && d.bindings.device == null) Text("Unbound — no device account linked.",
                style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, modifier = Modifier.testTag("unbound_${d.id}"))
            ConsoleRules.deviceHint(d, state.connected, state.now)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (incident) FloodGateDangerStrong else FloodGateNeutral900,
                    modifier = Modifier.testTag("hint_${d.id}"))
            }
            if (onUnlink != null) TextButton(onClick = onUnlink, contentPadding = PaddingValues(horizontal = Gap.S4),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("unlink_${d.id}")
                    .semantics { contentDescription = "Unlink ${d.info.name ?: d.id} from this account" }) {
                Text("Unlink", color = FloodGateDangerStrong, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, tone: Tone, modifier: Modifier, @DrawableRes icon: Int = tone.icon()) {
    Column(modifier.background(FloodGateNeutral50, RoundedCornerShape(FloodGateRadius.Chip)).padding(Gap.S8),
        verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S4)) {
            StatusIcon(tone, icon = icon)
            Text(value, style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900, maxLines = 2)
        }
    }
}

@Composable
private fun AddCard(onAdd: () -> Unit, reduced: Boolean) {
    val source = remember { MutableInteractionSource() }
    Surface(onClick = onAdd, interactionSource = source, color = Color.Transparent, contentColor = FloodGatePrimaryStrong,
        shape = RoundedCornerShape(FloodGateRadius.Card),
        border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral450),
        modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget + Gap.S16).pressScale(source, reduced)
            .testTag("add_floodgate").semantics { contentDescription = "Add device to account" }) {
        Row(Modifier.padding(Gap.S16), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            AppIcon(AppIcons.Add, null, FloodGateSize.Icon)
            Spacer(Modifier.width(Gap.S8))
            Text("Add device to account", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Bottom sheet opened from Home's switcher. Material's sheet supplies the drag-to-dismiss and fling gestures. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSwitcherSheet(state: FleetUiState, onSelect: (String) -> Unit, onManage: () -> Unit, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reduced = rememberReducedMotion()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = FloodGateNeutral0,
        shape = RoundedCornerShape(topStart = FloodGateRadius.Sheet, topEnd = FloodGateRadius.Sheet),
        tonalElevation = androidx.compose.ui.unit.Dp.Hairline, modifier = Modifier.testTag("switcher_sheet")) {
        Column(Modifier.padding(horizontal = Gap.S16).padding(bottom = Gap.S24).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
            Text("Switch floodgate", style = MaterialTheme.typography.titleLarge, color = FloodGateNeutral900,
                modifier = Modifier.padding(horizontal = Gap.S8).padding(bottom = Gap.S8).semantics { heading() })
            state.devices.forEach { d ->
                val selected = d.id == state.selected?.id
                val online = state.online(d)
                val source = remember { MutableInteractionSource() }
                Surface(onClick = { onSelect(d.id) }, interactionSource = source,
                    color = if (selected) FloodGatePrimarySoft else Color.Transparent, shape = RoundedCornerShape(FloodGateRadius.Card),
                    modifier = Modifier.fillMaxWidth().pressScale(source, reduced).testTag("switch_${d.id}").semantics { this.selected = selected }) {
                    Row(Modifier.heightIn(min = FloodGateSize.TouchTarget + Gap.S8).padding(horizontal = Gap.S12, vertical = Gap.S8),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
                        StatusIcon(if (ConsoleRules.activeIncident(d)) Tone.DANGER else if (online) Tone.OK else Tone.NEUTRAL, FloodGateSize.IconLarge,
                            if (ConsoleRules.activeIncident(d)) AppIcons.Flood else (if (online) Tone.OK else Tone.NEUTRAL).icon())
                        Column(Modifier.weight(1f)) {
                            Text(d.info.name ?: d.id, style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
                            Text(listOfNotNull(d.info.location, if (online) "Online" else "Offline", d.decision?.state?.name).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
                        }
                        if (selected) WithContentColor(FloodGatePrimary) { AppIcon(AppIcons.Selected, "Viewing", FloodGateSize.IconLarge) }
                    }
                }
            }
            TextButton(onClick = onManage, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Manage floodgates", color = FloodGatePrimaryStrong, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val DEVICE_ID = Regex("^[a-z0-9_]{3,40}$")

/** Admin-only: writes deviceIndex/{id} = { name, location }. */
@Composable
fun AddFloodgateDialog(existing: Set<String>, onAdd: (DeviceInfo, (String?) -> Unit) -> Unit, onDismiss: () -> Unit) {
    var id by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val idError = when {
        id.isEmpty() -> null
        !DEVICE_ID.matches(id) -> "3–40 lowercase letters, digits or underscores"
        id in existing -> "Already registered"
        else -> null
    }
    val valid = id.isNotEmpty() && idError == null && name.isNotBlank()
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
        title = { Text("Add floodgate", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
                Text("Registers a new floodgate. It isn't linked to any account; add it to yours afterwards.",
                    style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                OutlinedTextField(id, { id = it.trim().take(40); error = null }, label = { Text("Device id") }, singleLine = true,
                    placeholder = { Text("floodgate_03") }, isError = idError != null,
                    supportingText = idError?.let { { Text(it) } }, shape = RoundedCornerShape(FloodGateRadius.Input),
                    modifier = Modifier.testTag("add_id"))
                OutlinedTextField(name, { name = it.take(60); error = null }, label = { Text("Name") }, singleLine = true,
                    shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.testTag("add_name"))
                OutlinedTextField(location, { location = it.take(60); error = null }, label = { Text("Location") }, singleLine = true,
                    shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.testTag("add_location"))
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = FloodGateDangerStrong) }
            }
        },
        confirmButton = {
            Button(onClick = { saving = true; onAdd(DeviceInfo(id, name.trim(), location.trim())) { e -> saving = false
                if (e == null) onDismiss() else error = e } },
                enabled = valid && !saving, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("add_confirm")) {
                Text(if (saving) "Adding…" else "Add", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Cancel", color = FloodGateNeutral600, style = MaterialTheme.typography.labelLarge) } })
}
