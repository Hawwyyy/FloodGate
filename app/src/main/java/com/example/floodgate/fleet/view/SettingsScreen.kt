package com.example.floodgate.fleet.view

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

private val Gap = FloodGateSpacing

/**
 * Settings tab: account, the selected floodgate's config and visionConfig, and (admins only) users.
 * Forms are visible to everyone; only administrators can edit and save them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: FleetUiState,
    onSelect: (String) -> Unit,
    onSaveConfig: (String, Config, (String?) -> Unit) -> Unit,
    onSaveVision: (String, VisionConfig, (String?) -> Unit) -> Unit,
    onSetRole: (String, Role, (String?) -> Unit) -> Unit,
    onRevokeRole: (String, (String?) -> Unit) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val d = state.selected
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gap.S20).testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(Gap.S16)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = FloodGateNeutral900, modifier = Modifier.semantics { heading() })
        ProfileCard(state.session, onSignOut)
        if (state.devices.size > 1) Column(verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
            Text("Floodgate", style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
            FlowRowCompat {
                state.devices.forEach { dev ->
                    FilterChip(selected = dev.id == d?.id, onClick = { onSelect(dev.id) }, label = { Text(dev.id, style = MaterialTheme.typography.labelLarge) },
                        shape = RoundedCornerShape(FloodGateRadius.Chip),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FloodGatePrimarySoft, selectedLabelColor = FloodGatePrimaryStrong),
                        modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget))
                }
            }
        }
        if (d != null) {
            SectionLabel("Device configuration")
            ConfigForm(d, state.isAdmin, state.connected) { c, done -> onSaveConfig(d.id, c, done) }
            SectionLabel("Vision configuration")
            VisionForm(d, state.isAdmin, state.connected) { v, done -> onSaveVision(d.id, v, done) }
        } else if (!state.loading) Text("No floodgates registered yet.", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
        if (state.isAdmin) {
            SectionLabel("Users")
            UsersCard(state, onSetRole, onRevokeRole)
        }
    }
}

@Composable
private fun ProfileCard(session: Session?, onSignOut: () -> Unit) {
    FleetCard(Modifier.testTag("profile_card")) {
        CardTitleRow("Profile")
        FactRow("Email", session?.email ?: "Unknown")
        FactRow("Role", session?.role?.name ?: if (session?.roleLoaded == true) "None" else "Loading…", tag = "profile_role")
        FactRow("UID", session?.uid ?: "Unknown")
        FactRow("Environment", "Production")
        OutlinedButton(onClick = onSignOut, shape = RoundedCornerShape(FloodGateRadius.Card),
            modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("sign_out")) {
            Text("Sign out", style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral900)
        }
    }
}

@Composable
private fun LockedNote() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8),
        modifier = Modifier.testTag("locked_note")) {
        WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Locked, null, FloodGateSize.IconSmall) }
        Text("Administrator access required to edit.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, error: String?, enabled: Boolean,
                        tag: String, decimal: Boolean = false) {
    OutlinedTextField(value, { v -> onChange(v.filter { it.isDigit() || (decimal && it == '.') }.take(9)) },
        label = { Text(label) }, singleLine = true, enabled = enabled, isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.fillMaxWidth().testTag(tag))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(checkedTrackColor = FloodGatePrimaryStrong))
    }
}

/**
 * Save button and its outcome. The button answers on press (Doherty): the label and a spinner swap in at
 * once while the server decides. A success pulses once; a failure does not, so the two never feel alike.
 */
@Composable
private fun SaveRow(enabled: Boolean, saving: Boolean, result: String?, ok: Boolean, tag: String, connected: Boolean,
                    label: String = "Save", onSave: () -> Unit) {
    val reduced = rememberReducedMotion()
    if (!connected) Text("Firebase offline. Changes can be saved when the connection returns.", style = MaterialTheme.typography.bodySmall,
        color = FloodGateNeutral600)
    result?.let { ResultLine(it, ok, reduced, Modifier.testTag("${tag}_result")) }
    Button(onClick = onSave, enabled = enabled && !saving && connected, shape = RoundedCornerShape(FloodGateRadius.Card),
        colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong, disabledContainerColor = FloodGateNeutral200,
            disabledContentColor = FloodGateNeutral600),
        modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.ButtonHeight).testTag(tag)) {
        SavingLabel(saving, label, reduced)
    }
}

@Composable
private fun SavingLabel(saving: Boolean, label: String, reduced: Boolean) {
    IconSwap(saving, reduced) { busy ->
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(FloodGateSize.IconSmall), color = FloodGateNeutral600, strokeWidth = Gap.S4 / 2)
            Spacer(Modifier.width(Gap.S8))
            Text("Saving…", style = MaterialTheme.typography.labelLarge)
        } else Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** Outcome of a save: a check or a warning beside the message, never colour alone. */
@Composable
private fun ResultLine(text: String, ok: Boolean, reduced: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.confirmPulse(text.takeIf { ok }, reduced), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        StatusIcon(if (ok) Tone.OK else Tone.DANGER)
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (ok) FloodGateChipGreenText else FloodGateDangerStrong)
    }
}

@Composable
private fun ConfigForm(d: DeviceSnapshot, admin: Boolean, connected: Boolean, onSave: (Config, (String?) -> Unit) -> Unit) {
    val initial = d.config ?: Config()
    var threshold by remember(d.id, initial) { mutableStateOf(initial.thresholdRaw.toString()) }
    var hysteresis by remember(d.id, initial) { mutableStateOf(initial.hysteresisRaw.toString()) }
    var confirmation by remember(d.id, initial) { mutableStateOf(initial.confirmationMs.toString()) }
    var openAngle by remember(d.id, initial) { mutableStateOf(initial.openAngle.toString()) }
    var closedAngle by remember(d.id, initial) { mutableStateOf(initial.closedAngle.toString()) }
    var buzzer by remember(d.id, initial) { mutableStateOf(initial.buzzerEnabled) }
    var buzzerMs by remember(d.id, initial) { mutableStateOf(initial.buzzerMs.toString()) }
    var saving by remember { mutableStateOf(false) }
    var result by remember(d.id) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val draft = Config(threshold.toIntOrNull() ?: -1, hysteresis.toIntOrNull() ?: -1, confirmation.toLongOrNull() ?: -1,
        openAngle.toIntOrNull() ?: -1, closedAngle.toIntOrNull() ?: -1, buzzer, buzzerMs.toIntOrNull() ?: -1)
    val errors = ConfigRules.validate(draft)
    val edit = { result = null }
    FleetCard(Modifier.testTag("config_form")) {
        CardTitleRow("Probe and servo · ${d.id}")
        if (d.config == null) Text("No config stored yet. Saving writes these values.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        if (!admin) LockedNote()
        NumberField("Threshold (raw ADC)", threshold, { threshold = it; edit() }, errors["thresholdRaw"], admin, "cfg_threshold")
        NumberField("Hysteresis (raw ADC)", hysteresis, { hysteresis = it; edit() }, errors["hysteresisRaw"], admin, "cfg_hysteresis")
        NumberField("Confirmation (ms)", confirmation, { confirmation = it; edit() }, errors["confirmationMs"], admin, "cfg_confirmation")
        NumberField("Open angle (°)", openAngle, { openAngle = it; edit() }, errors["openAngle"], admin, "cfg_open")
        NumberField("Closed angle (°)", closedAngle, { closedAngle = it; edit() }, errors["closedAngle"], admin, "cfg_closed")
        SwitchRow("Buzzer", buzzer, admin, "cfg_buzzer") { buzzer = it; edit() }
        NumberField("Buzzer duration (ms)", buzzerMs, { buzzerMs = it; edit() }, errors["buzzerMs"], admin, "cfg_buzzer_ms")
        if (admin) SaveRow(errors.isEmpty() && (draft != initial || d.config == null), saving, result?.first, result?.second == true,
            "save_config", connected) {
            saving = true
            onSave(draft) { e -> saving = false; result = (e ?: "Saved. The device applies it on its next config read.") to (e == null) }
        }
    }
}

@Composable
private fun VisionForm(d: DeviceSnapshot, admin: Boolean, connected: Boolean, onSave: (VisionConfig, (String?) -> Unit) -> Unit) {
    val initial = d.visionConfig ?: VisionConfig()
    fun Double.text() = if (this % 1.0 == 0.0) toLong().toString() else toString()
    var minConf by remember(d.id, initial) { mutableStateOf(initial.minConf.text()) }
    var frames by remember(d.id, initial) { mutableStateOf(initial.framesToConfirm.toString()) }
    var band by remember(d.id, initial) { mutableStateOf(initial.agreementBandPct.text()) }
    var stale by remember(d.id, initial) { mutableStateOf(initial.staleAfterMs.toString()) }
    var arm by remember(d.id, initial) { mutableStateOf(initial.armPersistMs.toString()) }
    var low by remember(d.id, initial) { mutableStateOf(initial.lowBand.text()) }
    var moderate by remember(d.id, initial) { mutableStateOf(initial.moderateBand.text()) }
    var high by remember(d.id, initial) { mutableStateOf(initial.highBand.text()) }
    var critical by remember(d.id, initial) { mutableStateOf(initial.criticalBand.text()) }
    var autoClose by remember(d.id, initial) { mutableStateOf(initial.autoCloseEnabled) }
    var tierLow by remember(d.id, initial) { mutableStateOf(initial.tiers["LOW"] ?: "ALERT") }
    var tierModerate by remember(d.id, initial) { mutableStateOf(initial.tiers["MODERATE"] ?: "ARM") }
    var saving by remember { mutableStateOf(false) }
    var result by remember(d.id) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val draft = ConfigRules.normalized(VisionConfig(minConf.toDoubleOrNull() ?: -1.0, frames.toIntOrNull() ?: -1,
        band.toDoubleOrNull() ?: -1.0, stale.toLongOrNull() ?: -1, autoClose, low.toDoubleOrNull() ?: -1.0,
        moderate.toDoubleOrNull() ?: -1.0, high.toDoubleOrNull() ?: -1.0, critical.toDoubleOrNull() ?: -1.0,
        mapOf("LOW" to tierLow, "MODERATE" to tierModerate), arm.toLongOrNull() ?: -1))
    val errors = ConfigRules.validate(draft)
    val edit = { result = null }
    FleetCard(Modifier.testTag("vision_form")) {
        CardTitleRow("Detection · ${d.id}")
        if (!admin) LockedNote()
        NumberField("Minimum confidence (0–1)", minConf, { minConf = it; edit() }, errors["minConf"], admin, "vc_minconf", decimal = true)
        NumberField("Frames to confirm (1–5)", frames, { frames = it; edit() }, errors["framesToConfirm"], admin, "vc_frames")
        NumberField("Agreement band (%)", band, { band = it; edit() }, errors["agreementBandPct"], admin, "vc_band", decimal = true)
        NumberField("Stale after (ms)", stale, { stale = it; edit() }, errors["staleAfterMs"], admin, "vc_stale")
        NumberField("Arm persistence (ms)", arm, { arm = it; edit() }, errors["armPersistMs"], admin, "vc_arm")
        SwitchRow("Automatic close enabled", autoClose, admin, "vc_autoclose") { autoClose = it; edit() }
        // Hick: bands and tiers are rarely changed, so they sit behind one disclosure. A validation error
        // inside keeps it open, so Save is never disabled for a reason the operator can't see.
        val bandErrors = errors.keys.any { it in BAND_KEYS }
        AdvancedToggle(advanced || bandErrors, enabled = !bandErrors) { advanced = it }
        if (advanced || bandErrors) AdvancedSection { Column(verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
        Text("Severity bands (vision level %)", style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        NumberField("Low", low, { low = it; edit() }, errors["lowBand"], admin, "vc_low", decimal = true)
        NumberField("Moderate", moderate, { moderate = it; edit() }, errors["moderateBand"], admin, "vc_moderate", decimal = true)
        NumberField("High", high, { high = it; edit() }, errors["highBand"], admin, "vc_high", decimal = true)
        NumberField("Critical", critical, { critical = it; edit() }, errors["criticalBand"] ?: errors["bands"], admin, "vc_critical", decimal = true)
        Text("Response tiers", style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        TierPicker("LOW", tierLow, admin) { tierLow = it; edit() }
        TierPicker("MODERATE", tierModerate, admin) { tierModerate = it; edit() }
        listOf("NONE" to "NONE", "HIGH" to "AUTO_CLOSE", "CRITICAL" to "AUTO_CLOSE", "UNGRADED" to "AUTO_CLOSE").forEach { (tier, value) ->
            Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
                Text(tier, Modifier.width(Gap.S48 * 2), style = MaterialTheme.typography.labelLarge)
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Locked, "Locked", FloodGateSize.IconSmall) }
            }
        }
        } }
        if (admin) SaveRow(errors.isEmpty() && (draft != ConfigRules.normalized(initial) || d.visionConfig == null), saving,
            result?.first, result?.second == true, "save_vision", connected) {
            saving = true
            onSave(draft) { e -> saving = false; result = (e ?: "Saved. The decision service uses it on its next evaluation.") to (e == null) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TierPicker(tier: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
        Text(tier, Modifier.width(Gap.S48 * 2), style = MaterialTheme.typography.labelLarge)
        ExposedDropdownMenuBox(expanded = open && enabled, onExpandedChange = { if (enabled) open = it }, modifier = Modifier.weight(1f)) {
            OutlinedTextField(value, {}, readOnly = true, singleLine = true, enabled = enabled,
                trailingIcon = { AppIcon(AppIcons.Expand, null, FloodGateSize.IconLarge, Modifier.graphicsLayer { rotationZ = if (open) 180f else 0f }) }, shape = RoundedCornerShape(FloodGateRadius.Input),
                modifier = Modifier.menuAnchor().fillMaxWidth().testTag("tier_$tier"))
            ExposedDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
                ConfigRules.TIER_CHOICES.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onChange(option); open = false })
                }
            }
        }
    }
}

private val BAND_KEYS = setOf("lowBand", "moderateBand", "highBand", "criticalBand", "bands")

@Composable
private fun AdvancedToggle(open: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val reduced = rememberReducedMotion()
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(Motion.ENTER_MS, easing = EaseOut), label = "chevron")
    TextButton(onClick = { onChange(!open) }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget)
        .testTag("vc_advanced").semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
        contentPadding = PaddingValues(horizontal = Gap.S4), colors = ButtonDefaults.textButtonColors(contentColor = FloodGatePrimaryStrong)) {
        Text("Severity bands and response tiers", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        AppIcon(AppIcons.Expand, null, FloodGateSize.Icon,
            Modifier.graphicsLayer { rotationZ = if (reduced) (if (open) 180f else 0f) else turn })
    }
}

/** The opened section wipes down from the toggle, the direction it reads. Layout moves at once; only the clip animates. */
@Composable
private fun AdvancedSection(content: @Composable () -> Unit) {
    val progress = rememberReveal(Unit, rememberReducedMotion(), Motion.ENTER_MS + Motion.EXIT_MS / 2)
    Box(Modifier.revealClip({ progress.value }, RevealFrom.TOP)) { content() }
}

/** Admin only: grant viewer/operator to an existing Auth UID other than your own, or revoke a role. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsersCard(state: FleetUiState, onSetRole: (String, Role, (String?) -> Unit) -> Unit, onRevoke: (String, (String?) -> Unit) -> Unit) {
    val me = state.session?.uid
    var uid by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(Role.viewer) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val done: (String, String?) -> Unit = { ok, e -> busy = false; result = (e ?: ok) to (e == null) }
    FleetCard(Modifier.testTag("users_card")) {
        CardTitleRow("Dashboard roles")
        val error = state.data.usersError
        when {
            !state.isAdmin -> Text("Administrator access required.", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
            error != null -> Text(FleetPresenter.message(error), style = MaterialTheme.typography.bodySmall, color = FloodGateDangerStrong)
            !state.data.usersLoaded -> Skeleton(Modifier.fillMaxWidth().height(Gap.S48))
            state.data.users.isEmpty() -> Text("No roles granted.", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
            else -> state.data.users.toSortedMap().forEach { (id, r) ->
                Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
                    Column(Modifier.weight(1f)) {
                        Text(id, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral900, maxLines = 1)
                        Text(r.name + if (id == me) " · you" else "", style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
                    }
                    if (id != me && r != Role.admin) TextButton(onClick = { busy = true; onRevoke(id) { done("Revoked $id.", it) } }, enabled = !busy,
                        modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("revoke_$id")) {
                        Text("Revoke", style = MaterialTheme.typography.labelLarge, color = FloodGateDangerStrong)
                    }
                }
            }
        }
        Divider(color = FloodGateNeutral200)
        Text("Grant a role", style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        val uidError = when { uid.isEmpty() -> null; uid == me -> "You can't change your own role"; uid.length < 10 -> "Enter a full Auth UID"; else -> null }
        OutlinedTextField(uid, { uid = it.trim().take(128); result = null }, label = { Text("Auth UID") }, singleLine = true,
            isError = uidError != null, supportingText = uidError?.let { { Text(it) } }, shape = RoundedCornerShape(FloodGateRadius.Input),
            modifier = Modifier.fillMaxWidth().testTag("role_uid"))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
            listOf(Role.viewer, Role.operator).forEach { r ->
                FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.name, style = MaterialTheme.typography.labelLarge) },
                    shape = RoundedCornerShape(FloodGateRadius.Chip),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FloodGatePrimarySoft, selectedLabelColor = FloodGatePrimaryStrong),
                    modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("role_${r.name}"))
            }
        }
        result?.let { ResultLine(it.first, it.second, rememberReducedMotion()) }
        Button(onClick = { busy = true; onSetRole(uid, role) { done("Saved ${role.name} for $uid.", it) } },
            enabled = uid.isNotEmpty() && uidError == null && !busy && state.connected, shape = RoundedCornerShape(FloodGateRadius.Card),
            colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
            modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.ButtonHeight).testTag("save_role")) {
            SavingLabel(busy, "Save role", rememberReducedMotion())
        }
    }
}
