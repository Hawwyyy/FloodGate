package com.example.floodgate.fleet.view

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role as A11yRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.example.floodgate.activity.ActivityPrefs
import com.example.floodgate.activity.ActivitySeverity
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

private val Gap = FloodGateSpacing

private enum class Page { MAIN, ADVANCED, LICENCES }

/**
 * Settings, by how often each thing is touched: notifications and the gate's two day-to-day switches first,
 * then account and about. Calibration, detection tuning, roles and raw ids sit behind one Advanced row.
 * Switches save as they flip; only the calibration forms keep a Save button (they drive a live servo and probe).
 */
@Composable
fun SettingsScreen(
    state: FleetUiState,
    onSelect: (String) -> Unit,
    onSaveConfig: (String, Config, (String?) -> Unit) -> Unit,
    onSaveVision: (String, VisionConfig, (String?) -> Unit) -> Unit,
    onAddUser: (String, String, (String?) -> Unit) -> Unit,
    onLinkUser: (String, (String?) -> Unit) -> Unit,
    onRevokeRole: (String, (String?) -> Unit) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    prefs: ActivityPrefs? = null,
    onClearActivity: (() -> Unit)? = null
) {
    var pageName by rememberSaveable { mutableStateOf(Page.MAIN.name) }
    val page = Page.valueOf(pageName)
    val reduced = rememberReducedMotion()
    BackHandler(enabled = page != Page.MAIN) { pageName = Page.MAIN.name }
    // A pushed page slides a short way in from the side it came from and fades; back reverses it. Reduced motion: fade only.
    AnimatedContent(page, modifier.fillMaxSize(), label = "settingsPage", transitionSpec = {
        val forward = targetState.ordinal > initialState.ordinal
        val slide = if (reduced) fadeIn(tween(Motion.ENTER_MS)) else
            slideInHorizontally(tween(Motion.ENTER_MS + Motion.EXIT_MS / 2, easing = EaseOut)) { w -> if (forward) w / 5 else -w / 5 } +
                fadeIn(tween(Motion.ENTER_MS, easing = EaseOut))
        slide togetherWith fadeOut(tween(Motion.EXIT_MS))
    }) { current ->
        when (current) {
            Page.MAIN -> MainPage(state, onSelect, onSaveConfig, onSaveVision, onSignOut, prefs) { pageName = it.name }
            Page.ADVANCED -> AdvancedPage(state, onSelect, onSaveConfig, onSaveVision, onAddUser, onLinkUser, onRevokeRole, onClearActivity) {
                pageName = Page.MAIN.name
            }
            Page.LICENCES -> LicencesPage { pageName = Page.MAIN.name }
        }
    }
}

// ---- main page ----

@Composable
private fun MainPage(state: FleetUiState, onSelect: (String) -> Unit, onSaveConfig: (String, Config, (String?) -> Unit) -> Unit,
                     onSaveVision: (String, VisionConfig, (String?) -> Unit) -> Unit, onSignOut: () -> Unit, prefs: ActivityPrefs?,
                     onOpen: (Page) -> Unit) {
    val d = state.selected
    var confirmSignOut by remember { mutableStateOf(false) }
    PageColumn("settings_screen") {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = FloodGateNeutral900, modifier = Modifier.semantics { heading() })

        if (prefs != null) NotificationsGroup(prefs)

        SettingsGroup("Gates & sensors") {
            if (state.devices.size > 1) FloodgatePickerRow(state, onSelect)
            if (d == null) SettingRow(AppIcons.Floodgates, "No floodgates registered yet", enabled = false)
            else {
                AutoCloseRow(d, state, onSaveVision)
                BuzzerRow(d, state, onSaveConfig)
            }
            if (prefs != null) {
                val percent by prefs.waterPercent.collectAsState()
                SettingRow(AppIcons.WaterLevel, "Water level as a percentage", summary = "Instead of the raw reading",
                    trailing = Trailing.Toggle(percent) { prefs.setWaterPercent(it) }, tag = "pref_percent")
            }
        }

        SettingsGroup("Account") {
            SettingRow(AppIcons.Email, "Email", summary = state.session?.email ?: "Unknown")
            SettingRow(AppIcons.Role, "Role", value = state.session?.role?.label
                ?: if (state.session?.roleLoaded == true) "None" else "Loading…", valueTag = "profile_role")
        }

        SettingsGroup("About") {
            SettingRow(AppIcons.Info, "Version", value = rememberVersion())
            SettingRow(AppIcons.Licences, "Open-source licences", trailing = Trailing.Chevron, tag = "settings_licences") { onOpen(Page.LICENCES) }
        }

        SettingsGroup(null) {
            SettingRow(AppIcons.Advanced, "Advanced",
                summary = if (state.isAdmin) "Calibration, detection, users" else "Calibration, detection, account ID",
                trailing = Trailing.Chevron, tag = "settings_advanced") { onOpen(Page.ADVANCED) }
        }

        // Destructive, so last and behind a confirmation.
        SettingsGroup(null) {
            SettingRow(AppIcons.SignOut, "Sign out", destructive = true, tag = "sign_out") { confirmSignOut = true }
        }
    }
    if (confirmSignOut) ConfirmDialog("Sign out of FloodGate?",
        "This phone stops getting flood notifications until you sign in again.", "Sign out", "sign_out_confirm",
        onConfirm = { confirmSignOut = false; onSignOut() }, onDismiss = { confirmSignOut = false })
}

@Composable
private fun NotificationsGroup(prefs: ActivityPrefs) {
    val access = rememberNotificationAccess(prefs)
    val enabled by prefs.enabled.collectAsState()
    SettingsGroup("Alerts & notifications", Modifier.testTag("notif_settings")) {
        if (access.status != NotificationAccess.Status.ALLOWED) SettingRow(AppIcons.NotificationsOff, "Notifications are off",
            summary = if (access.status == NotificationAccess.Status.ASK) "Allow them to hear about floods while the app is closed"
                else "Blocked in system settings",
            summaryTone = Tone.WARN, trailing = Trailing.Chevron, tag = "notif_settings_allow", onClick = access.request)
        NOTIFICATION_TYPES.forEach { (severity, icon, label, note) ->
            SettingRow(icon, label, summary = note, trailing = Trailing.Toggle(enabled[severity] != false) { prefs.setEnabled(severity, it) },
                tag = "notif_${severity.name.lowercase()}")
        }
    }
}

private data class NotificationType(val severity: ActivitySeverity, @DrawableRes val icon: Int, val label: String, val note: String)

private val NOTIFICATION_TYPES = listOf(
    NotificationType(ActivitySeverity.CRITICAL, AppIcons.Danger, "Critical alerts", "Floods and incidents, with sound"),
    NotificationType(ActivitySeverity.WARNING, AppIcons.Warning, "Warnings", "Rising water, offline gates, faults"),
    NotificationType(ActivitySeverity.INFO, AppIcons.Info, "Updates", "Gate moves and routine events")
)


/**
 * A switch that saves to the floodgate as it flips. It shows the new position at once, says "Saving…" until the
 * server answers, pulses once on success, and springs back with the reason on failure.
 */
private class InstantSave {
    var pending by mutableStateOf<Boolean?>(null)
    var error by mutableStateOf<String?>(null)
    var saved by mutableIntStateOf(0)

    fun run(value: Boolean, save: ((String?) -> Unit) -> Unit) {
        pending = value; error = null
        save { e -> pending = null; if (e == null) saved++ else error = e }
    }
}

@Composable
private fun AutoCloseRow(d: DeviceSnapshot, state: FleetUiState, onSave: (String, VisionConfig, (String?) -> Unit) -> Unit) {
    val save = remember(d.id) { InstantSave() }
    var confirmOff by remember { mutableStateOf(false) }
    val vc = d.visionConfig
    val actual = vc?.autoCloseEnabled ?: false
    val write: (Boolean) -> Unit = { on -> save.run(on) { done -> onSave(d.id, (vc ?: VisionConfig()).copy(autoCloseEnabled = on), done) } }
    SettingRow(AppIcons.AutoMode, "Automatic close",
        summary = gateSummary(state, vc != null, save, "Closes when a flood is confirmed"),
        summaryTone = if (save.error != null) Tone.DANGER else null,
        trailing = Trailing.Toggle(save.pending ?: actual) { on -> if (on) write(true) else confirmOff = true },
        enabled = state.isAdmin && vc != null && state.connected && save.pending == null,
        tag = "vc_autoclose", pulse = save.saved)
    // Turning protection off is the one switch that asks first: the gate would then wait for a person.
    if (confirmOff) ConfirmDialog("Turn off automatic close?",
        "${d.info.name ?: d.id} will no longer close by itself when a flood is confirmed. Someone has to close it from the app.",
        "Turn off", "autoclose_confirm", onConfirm = { confirmOff = false; write(false) }, onDismiss = { confirmOff = false })
}

@Composable
private fun BuzzerRow(d: DeviceSnapshot, state: FleetUiState, onSave: (String, Config, (String?) -> Unit) -> Unit) {
    val save = remember(d.id) { InstantSave() }
    val cfg = d.config
    SettingRow(AppIcons.Buzzer, "Buzzer",
        summary = gateSummary(state, cfg != null, save, "Sounds at the gate during alerts"),
        summaryTone = if (save.error != null) Tone.DANGER else null,
        trailing = Trailing.Toggle(save.pending ?: (cfg?.buzzerEnabled ?: false)) { on ->
            save.run(on) { done -> onSave(d.id, (cfg ?: Config()).copy(buzzerEnabled = on), done) }
        },
        enabled = state.isAdmin && cfg != null && state.connected && save.pending == null,
        tag = "cfg_buzzer", pulse = save.saved)
}

/** One short line under a gate switch: why it can't be changed, its save state, or what it does. */
private fun gateSummary(state: FleetUiState, configured: Boolean, save: InstantSave, normal: String) = when {
    save.error != null -> save.error!!
    save.pending != null -> "Saving…"
    !state.isAdmin -> "Only the Home Owner can change this"
    !configured -> "Not configured yet. Set it up in Advanced."
    !state.connected -> "Offline. You can change this when the connection returns."
    else -> normal
}

@Composable
private fun FloodgatePickerRow(state: FleetUiState, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val d = state.selected
    SettingRow(AppIcons.Floodgates, "Floodgate", value = d?.let { it.info.name ?: it.id } ?: "None",
        trailing = Trailing.Chevron, tag = "settings_floodgate") { open = true }
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = FloodGateNeutral0,
        title = { Text("Floodgate", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                state.devices.forEach { dev ->
                    val selected = dev.id == d?.id
                    Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget)
                        .selectable(selected, role = A11yRole.RadioButton) { onSelect(dev.id); open = false }
                        .testTag("pick_${dev.id}"), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = FloodGatePrimaryStrong))
                        Spacer(Modifier.width(Gap.S12))
                        Column {
                            Text(dev.info.name ?: dev.id, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral900)
                            if (dev.info.name != null) Text(dev.id, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Close", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
            }
        })
}

@Composable
private fun rememberVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "Unknown"
    }
}

// ---- advanced page ----

@Composable
private fun AdvancedPage(state: FleetUiState, onSelect: (String) -> Unit, onSaveConfig: (String, Config, (String?) -> Unit) -> Unit,
                         onSaveVision: (String, VisionConfig, (String?) -> Unit) -> Unit,
                         onAddUser: (String, String, (String?) -> Unit) -> Unit, onLinkUser: (String, (String?) -> Unit) -> Unit,
                         onRevokeRole: (String, (String?) -> Unit) -> Unit,
                         onClearActivity: (() -> Unit)?, onBack: () -> Unit) {
    val d = state.selected
    var confirmClear by remember { mutableStateOf(false) }
    var cleared by remember { mutableIntStateOf(0) }
    PageColumn("settings_advanced_screen") {
        DetailHeader("Advanced", d?.let { it.info.name ?: it.id } ?: "No floodgate", onBack)
        if (state.devices.size > 1) SettingsGroup(null) { FloodgatePickerRow(state, onSelect) }
        // Each form card carries its own title, so no section label repeats it above.
        if (d != null) {
            ConfigForm(d, state.isAdmin, state.connected) { c, done -> onSaveConfig(d.id, c, done) }
            VisionForm(d, state.isAdmin, state.connected) { v, done -> onSaveVision(d.id, v, done) }
        }
        if (state.isAdmin) UsersCard(state, onAddUser, onLinkUser, onRevokeRole)
        SettingsGroup("Account details") { UidRow(state.session?.uid) }
        if (onClearActivity != null) SettingsGroup(null) {
            SettingRow(AppIcons.Dismiss, "Clear saved activity", summary = if (cleared > 0) "Cleared" else null,
                destructive = true, tag = "clear_activity", pulse = cleared) { confirmClear = true }
        }
    }
    if (confirmClear) ConfirmDialog("Clear saved activity?",
        "Removes the activity stored on this phone. Alerts still on the server come back as read on the next sync.",
        "Clear", "clear_activity_confirm", onConfirm = { confirmClear = false; onClearActivity?.invoke(); cleared++ },
        onDismiss = { confirmClear = false })
}

/** The account's raw id: the Home Owner needs it to add this account. Tap to copy. */
@Composable
private fun UidRow(uid: String?) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableIntStateOf(0) }
    SettingRow(AppIcons.Identifier, "User ID", summary = uid ?: "Unknown", trailing = Trailing.Icon(AppIcons.Copy, "Copy user ID"),
        enabled = uid != null, tag = "copy_uid", pulse = copied, value = if (copied > 0) "Copied" else null) {
        clipboard.setText(AnnotatedString(uid ?: return@SettingRow)); copied++
    }
}

@Composable
private fun LicencesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val lucide = remember(context) {
        runCatching { context.assets.open("licenses/lucide.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    PageColumn("settings_licences_screen") {
        DetailHeader("Open-source licences", "Software FloodGate uses", onBack)
        FleetCard {
            Text("Lucide icons · ISC License", style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
            Text(lucide.trim(), style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
    }
}

// ---- building blocks ----

@Composable
private fun PageColumn(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gap.S20).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(Gap.S24), content = content)
}

/** A quiet heading over one white group. Rows inside are separated by space alone: no inner cards, no dividers. */
@Composable
private fun SettingsGroup(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Gap.S8)) {
        if (title != null) Text(title, Modifier.padding(start = Gap.S4).semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral600)
        Surface(color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
            border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = Gap.S4), content = content)
        }
    }
}

private sealed interface Trailing {
    object None : Trailing
    object Chevron : Trailing
    class Toggle(val checked: Boolean, val onChange: (Boolean) -> Unit) : Trailing
    class Icon(@DrawableRes val icon: Int, val description: String) : Trailing
}

/**
 * The one row pattern: icon, title, an optional one-line summary or value, and a trailing switch or chevron.
 * The whole row is the target (at least 48dp tall); a switch row flips when any part of it is tapped, and reads
 * to TalkBack as one switch with its title. [pulse] changing confirms a save with a single 240ms pulse.
 */
@Composable
private fun SettingRow(
    @DrawableRes icon: Int,
    title: String,
    summary: String? = null,
    summaryTone: Tone? = null,
    value: String? = null,
    trailing: Trailing = Trailing.None,
    enabled: Boolean = true,
    destructive: Boolean = false,
    tag: String? = null,
    valueTag: String? = null,
    pulse: Int = 0,
    onClick: (() -> Unit)? = null
) {
    val reduced = rememberReducedMotion()
    val source = remember { MutableInteractionSource() }
    val indication = rememberRipple(color = FloodGateNeutral900)
    val action = when {
        trailing is Trailing.Toggle -> Modifier.toggleable(trailing.checked, source, indication, enabled, A11yRole.Switch, trailing.onChange)
        onClick != null -> Modifier.clickable(source, indication, enabled, role = A11yRole.Button, onClick = onClick)
        else -> Modifier.semantics(mergeDescendants = true) {}
    }
    val titleColor = when { !enabled -> FloodGateNeutral500; destructive -> FloodGateDangerStrong; else -> FloodGateNeutral900 }
    Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget + Gap.S8).then(action)
        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
        .padding(horizontal = Gap.S16, vertical = Gap.S12),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S16)) {
        WithContentColor(when { destructive -> FloodGateDangerStrong; !enabled -> FloodGateNeutral300; else -> FloodGateNeutral600 }) {
            AppIcon(icon, null, FloodGateSize.IconLarge)
        }
        Column(Modifier.weight(1f).confirmPulse(pulse.takeIf { it > 0 }, reduced), verticalArrangement = Arrangement.spacedBy(Gap.S4 / 2)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = titleColor)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = when (summaryTone) { Tone.DANGER -> FloodGateDangerStrong; Tone.WARN -> FloodGateChipAmberText; else -> FloodGateNeutral600 })
        }
        if (value != null) Text(value, Modifier.widthIn(max = Gap.S48 * 2).then(if (valueTag != null) Modifier.testTag(valueTag) else Modifier),
            style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, maxLines = 1, overflow = TextOverflow.Ellipsis)
        when (trailing) {
            Trailing.None -> {}
            Trailing.Chevron -> WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Forward, null, FloodGateSize.Icon) }
            is Trailing.Icon -> WithContentColor(FloodGateNeutral500) { AppIcon(trailing.icon, trailing.description, FloodGateSize.Icon) }
            // The row owns the tap; the switch only shows the state (and animates its thumb).
            is Trailing.Toggle -> Switch(trailing.checked, onCheckedChange = null, enabled = enabled,
                colors = SwitchDefaults.colors(checkedTrackColor = FloodGatePrimaryStrong))
        }
    }
}

@Composable
internal fun ConfirmDialog(title: String, body: String, confirm: String, tag: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = FloodGateNeutral0,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = FloodGateNeutral900) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag(tag)) {
                Text(confirm, style = MaterialTheme.typography.labelLarge, color = FloodGateDangerStrong)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Cancel", style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral600)
            }
        })
}

@Composable
private fun LockedNote() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8),
        modifier = Modifier.testTag("locked_note")) {
        WithContentColor(FloodGateNeutral500) { AppIcon(AppIcons.Locked, null, FloodGateSize.IconSmall) }
        Text("Only the Home Owner can edit this.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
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
    val buzzer = initial.buzzerEnabled // switched on the main page, saved instantly
    var buzzerMs by remember(d.id, initial) { mutableStateOf(initial.buzzerMs.toString()) }
    var saving by remember { mutableStateOf(false) }
    var result by remember(d.id) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val draft = Config(threshold.toIntOrNull() ?: -1, hysteresis.toIntOrNull() ?: -1, confirmation.toLongOrNull() ?: -1,
        openAngle.toIntOrNull() ?: -1, closedAngle.toIntOrNull() ?: -1, buzzer, buzzerMs.toIntOrNull() ?: -1)
    val errors = ConfigRules.validate(draft)
    val edit = { result = null }
    FleetCard(Modifier.testTag("config_form")) {
        CardTitleRow("Calibration")
        if (d.config == null) Text("No config stored yet. Saving writes these values.", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        if (!admin) LockedNote()
        NumberField("Threshold (raw ADC)", threshold, { threshold = it; edit() }, errors["thresholdRaw"], admin, "cfg_threshold")
        NumberField("Hysteresis (raw ADC)", hysteresis, { hysteresis = it; edit() }, errors["hysteresisRaw"], admin, "cfg_hysteresis")
        NumberField("Confirmation (ms)", confirmation, { confirmation = it; edit() }, errors["confirmationMs"], admin, "cfg_confirmation")
        NumberField("Open angle (°)", openAngle, { openAngle = it; edit() }, errors["openAngle"], admin, "cfg_open")
        NumberField("Closed angle (°)", closedAngle, { closedAngle = it; edit() }, errors["closedAngle"], admin, "cfg_closed")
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
    val autoClose = initial.autoCloseEnabled // switched on the main page, saved instantly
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
        CardTitleRow("Detection")
        if (!admin) LockedNote()
        NumberField("Minimum confidence (0–1)", minConf, { minConf = it; edit() }, errors["minConf"], admin, "vc_minconf", decimal = true)
        NumberField("Frames to confirm (1–5)", frames, { frames = it; edit() }, errors["framesToConfirm"], admin, "vc_frames")
        NumberField("Agreement band (%)", band, { band = it; edit() }, errors["agreementBandPct"], admin, "vc_band", decimal = true)
        NumberField("Stale after (ms)", stale, { stale = it; edit() }, errors["staleAfterMs"], admin, "vc_stale")
        NumberField("Arm persistence (ms)", arm, { arm = it; edit() }, errors["armPersistMs"], admin, "vc_arm")
        // Hick: bands and tiers are rarely changed, so they sit behind one disclosure. A validation error
        // inside keeps it open, so Save is never disabled for a reason the user can't see.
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

/**
 * Home Owner only. Adds a User by email and password (their Auth account is made on a second app instance, so the
 * Home Owner stays signed in), links an existing account by user ID, or removes a User's access. Every added
 * account is a read-only User; another Home Owner can't be changed from here.
 */
@Composable
private fun UsersCard(state: FleetUiState, onAddUser: (String, String, (String?) -> Unit) -> Unit,
                      onLinkUser: (String, (String?) -> Unit) -> Unit, onRevoke: (String, (String?) -> Unit) -> Unit) {
    val me = state.session?.uid
    val reduced = rememberReducedMotion()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var uid by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var revoking by remember { mutableStateOf<String?>(null) }
    val done: (String, String?) -> Unit = { ok, e -> busy = false; result = (e ?: ok) to (e == null) }
    FleetCard(Modifier.testTag("users_card")) {
        CardTitleRow("Users")
        val error = state.data.usersError
        when {
            error != null -> Text(FleetPresenter.message(error), style = MaterialTheme.typography.bodySmall, color = FloodGateDangerStrong)
            !state.data.usersLoaded -> Skeleton(Modifier.fillMaxWidth().height(Gap.S48))
            // Other Home Owners belong to other households and can't be changed here, so only you and Users are listed.
            else -> state.data.users.filter { (id, r) -> id == me || r != Role.admin }.toSortedMap().forEach { (id, r) ->
                Row(Modifier.fillMaxWidth().heightIn(min = FloodGateSize.TouchTarget), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
                    Column(Modifier.weight(1f)) {
                        Text(id, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral900, maxLines = 1)
                        Text(r.label + if (id == me) " · you" else "", style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
                    }
                    if (id != me && r != Role.admin) TextButton(onClick = { revoking = id }, enabled = !busy,
                        modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("revoke_$id")) {
                        Text("Remove", style = MaterialTheme.typography.labelLarge, color = FloodGateDangerStrong)
                    }
                }
            }
        }
        Divider(color = FloodGateNeutral200)
        Text("Add a User", style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        Text("Users can see this account's floodgates but can't control them or change settings.",
            style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        val emailError = if (email.isNotEmpty() && !email.contains('@')) "Enter a valid email address" else null
        val passwordError = if (password.isNotEmpty() && password.length < 6) "At least 6 characters" else null
        OutlinedTextField(email, { email = it.trim().take(120); result = null }, label = { Text("Email") }, singleLine = true,
            isError = emailError != null, supportingText = emailError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.fillMaxWidth().testTag("user_email"))
        OutlinedTextField(password, { password = it.take(128); result = null }, label = { Text("Password") }, singleLine = true,
            isError = passwordError != null, supportingText = passwordError?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(FloodGateRadius.Input), modifier = Modifier.fillMaxWidth().testTag("user_password"))
        Button(onClick = { busy = true; val added = email; onAddUser(email, password) { e ->
                if (e == null) { email = ""; password = "" }; done("Added $added as a User.", e) } },
            enabled = email.isNotEmpty() && emailError == null && password.length >= 6 && !busy && state.connected,
            shape = RoundedCornerShape(FloodGateRadius.Card), colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
            modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.ButtonHeight).testTag("add_user")) {
            SavingLabel(busy, "Add User", reduced)
        }
        Divider(color = FloodGateNeutral200)
        Text("Add an existing account", style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900)
        val uidError = when { uid.isEmpty() -> null; uid == me -> "This is your own account"; uid.length < 10 -> "Enter a full user ID"
            state.data.users[uid] == Role.admin -> "This account is a Home Owner"; else -> null }
        OutlinedTextField(uid, { uid = it.trim().take(128); result = null }, label = { Text("User ID") }, singleLine = true,
            isError = uidError != null, supportingText = uidError?.let { { Text(it) } }, shape = RoundedCornerShape(FloodGateRadius.Input),
            modifier = Modifier.fillMaxWidth().testTag("role_uid"))
        OutlinedButton(onClick = { busy = true; val id = uid; onLinkUser(id) { e -> if (e == null) uid = ""; done("Added $id as a User.", e) } },
            enabled = uid.isNotEmpty() && uidError == null && !busy && state.connected, shape = RoundedCornerShape(FloodGateRadius.Card),
            modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.ButtonHeight).testTag("save_role")) {
            Text("Add as User", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
        }
        result?.let { ResultLine(it.first, it.second, reduced) }
    }
    revoking?.let { id ->
        ConfirmDialog("Remove this User?", "$id loses access to FloodGate. Their sign-in still exists; add them again to restore access.",
            "Remove", "revoke_confirm", onConfirm = { revoking = null; busy = true; onRevoke(id) { done("Removed $id.", it) } },
            onDismiss = { revoking = null })
    }
}
