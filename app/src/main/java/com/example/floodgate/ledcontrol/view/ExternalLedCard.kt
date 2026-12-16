package com.example.floodgate.ledcontrol.view

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.floodgate.ledcontrol.model.*
import com.example.floodgate.ledcontrol.presenter.*
import com.example.floodgate.ui.dashboard.DashboardTokens
import java.text.DateFormat
import java.util.Date
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import com.example.floodgate.fleet.view.pressScale
import com.example.floodgate.fleet.view.rememberReducedMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment

private class MainThreadLedScheduler : LedScheduler {
    private val handler = Handler(Looper.getMainLooper())
    private var job: Runnable? = null
    override fun repeat(action: () -> Unit) {
        stop()
        job = object : Runnable {
            override fun run() { action(); handler.postDelayed(this, 1000) }
        }.also { handler.postDelayed(it, 1000) }
    }
    override fun stop() { job?.let(handler::removeCallbacks); job = null }
}

@Composable
fun ExternalLedCard(onAuthLost: () -> Unit, gate: GateDevice = GateDevice.Existing,
                    collapsible: Boolean = false) {
    var expanded by androidx.compose.runtime.saveable.rememberSaveable(gate.id) { mutableStateOf(false) }
    var state by remember(gate.id) { mutableStateOf(LedUiState()) }
    val context = LocalContext.current
    val currentAuthLost by rememberUpdatedState(onAuthLost)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val presenter = remember(gate.id) {
        LedControlPresenter(FirebaseLedControlRepository(gate), object : LedControlView {
            override fun render(stateValue: LedUiState) { state = stateValue }
            override fun showSuccess(message: String) { Toast.makeText(context, "${gate.name}: $message", Toast.LENGTH_SHORT).show() }
            override fun returnToSignIn() { currentAuthLost() }
        }, MainThreadLedScheduler())
    }
    DisposableEffect(lifecycle, presenter) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> presenter.start()
                Lifecycle.Event.ON_STOP -> presenter.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) presenter.start()
        onDispose { lifecycle.removeObserver(observer); presenter.stop() }
    }
    Column(Modifier.fillMaxWidth().background(DashboardTokens.Card, RoundedCornerShape(DashboardTokens.CardRadius))
        .border(FloodGateSize.Hairline, FloodGateNeutral200, RoundedCornerShape(DashboardTokens.CardRadius))
        .padding(FloodGateSpacing.S16),
        verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S12)) {
        Text(gate.name, style = MaterialTheme.typography.headlineSmall, color = FloodGateNeutral900)
        Text("External LED · ${gate.id}", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        Text("ESP32 · ${state.device.name}", style = MaterialTheme.typography.bodySmall,
            color = FloodGateNeutral600,
            modifier = Modifier.background(FloodGateNeutral100Ramp,
                RoundedCornerShape(FloodGateRadius.Chip)).padding(horizontal = FloodGateSpacing.S8, vertical = FloodGateSpacing.S4))
        if (collapsible) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text(if (expanded) "Hide details" else "View ${gate.name} details", color = FloodGatePrimaryStrong,
                style = MaterialTheme.typography.labelLarge)
        }
        if (!collapsible || expanded) {
        Divider(color = FloodGateNeutral200)
        Text("LED status", style = FloodGateSectionHeading)
        LedStatusRow("Requested setting", state.data.command ?: "UNKNOWN")
        val actual = when (state.data.actualState) { true -> "ON"; false -> "OFF"; null -> "UNKNOWN" }
        LedStatusRow(if (state.device == DeviceStatus.ONLINE) "Device-reported LED" else "Last known LED", actual)
        Text("Last update: " + (state.data.lastUpdate?.let {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(it))
        } ?: "Unavailable"), style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        if (state.loading) {
            Text("Loading LED status…", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
            com.example.floodgate.fleet.view.Skeleton(Modifier.fillMaxWidth().height(FloodGateSpacing.S48))
        }
        state.error?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(FloodGateSpacing.S8), verticalAlignment = Alignment.CenterVertically) {
                WithContentColor(FloodGateNeutral600) { AppIcon(AppIcons.Error, null, FloodGateSize.IconSmall) }
                Text(it, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral900)
            }
            if (!state.sending) OutlinedButton(onClick = { presenter.stop(); presenter.start() },
                shape = RoundedCornerShape(FloodGateRadius.Card), border = BorderStroke(FloodGateSize.Hairline, FloodGateNeutral450),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Retry", color = FloodGatePrimaryStrong, style = MaterialTheme.typography.labelLarge) }
        }
        Divider(color = FloodGateNeutral200)
        Text("LED controls", style = FloodGateSectionHeading)
        // Full-width buttons remain readable on small phones and with larger text.
        // Only fresh telemetry confirms the state. Allow reversing an unconfirmed request.
        val confirmedOn = state.device == DeviceStatus.ONLINE && state.data.actualState == true && state.data.command != "OFF"
        val confirmedOff = state.device == DeviceStatus.ONLINE && state.data.actualState == false && state.data.command != "ON"
        LedCommandButton(if (confirmedOn) "LED is on" else "Turn on", true,
            !state.loading && !state.sending && !confirmedOn,
            state.sending && state.sendingCommand == "ON", presenter::onTurnOnClicked)
        LedCommandButton(if (confirmedOff) "LED is off" else "Turn off", true,
            !state.loading && !state.sending && !confirmedOff,
            state.sending && state.sendingCommand == "OFF", presenter::onTurnOffClicked)
        if (state.sending) {
            Text("Sending ${state.sendingCommand.orEmpty()} command…", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        } else if ((state.data.command == "ON" && state.data.actualState != true) ||
            (state.data.command == "OFF" && state.data.actualState != false)) {
            Text("Waiting for ESP32 confirmation", style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        }
        }
    }
}

@Composable
private fun LedCommandButton(label: String, filled: Boolean, enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    val active = enabled || loading
    val container by animateColorAsState(
        if (!active) FloodGateNeutral200 else if (filled) FloodGatePrimaryStrong else FloodGatePrimarySoft,
        animationSpec = tween(180), label = "LED button background")
    val foreground = if (!active) FloodGateNeutral600 else if (filled) FloodGateNeutral0 else FloodGatePrimaryStrong
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = source,
        modifier = Modifier.fillMaxWidth().heightIn(min = FloodGateSize.ButtonHeight)
            .pressScale(source, rememberReducedMotion()),
        shape = RoundedCornerShape(FloodGateRadius.Card),
        colors = ButtonDefaults.buttonColors(
            containerColor = container, contentColor = foreground,
            disabledContainerColor = container, disabledContentColor = foreground
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = FloodGateSpacing.S16, vertical = FloodGateSpacing.S12)
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(FloodGateSize.Icon), color = foreground, strokeWidth = FloodGateSpacing.S4 / 2)
        else Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LedStatusRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FloodGateSpacing.S16)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = FloodGateNeutral600)
        Text(value, style = MaterialTheme.typography.bodyMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = FloodGateNeutral900)
    }
}
