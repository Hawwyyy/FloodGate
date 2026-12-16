package com.example.floodgate.ledcontrol.view

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.floodgate.ledcontrol.model.*

@Composable
fun GateDevicesScreen(onAuthLost: () -> Unit, modifier: Modifier = Modifier,
                      deviceDetails: (@Composable () -> Unit)? = null) {
    val repository = remember { GateDirectoryRepository() }
    var gates by remember { mutableStateOf(listOf(GateDevice.Existing)) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(repository, lifecycle, retry) {
        fun start() {
            loading = true; error = false
            repository.observe({ gates = it; loading = false }, { error = true; loading = false })
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) start()
            if (event == Lifecycle.Event.ON_STOP) repository.stop()
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
        onDispose { lifecycle.removeObserver(observer); repository.stop() }
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(FloodGateSpacing.S20),
        verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S16)) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S8)) {
            Text("Devices", style = MaterialTheme.typography.headlineLarge, color = FloodGateNeutral900)
            Text("Your gates and their live connection status", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
            OutlinedButton(onClick = { adding = true }, shape = RoundedCornerShape(FloodGateRadius.Card),
                border = androidx.compose.foundation.BorderStroke(FloodGateSize.Hairline, FloodGateNeutral450),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                Text("Add gate", color = FloodGatePrimaryStrong, style = MaterialTheme.typography.labelLarge) }
            if (loading) com.example.floodgate.fleet.view.SkeletonCard(lines = 2)
            if (error) com.example.floodgate.fleet.view.StateMessage(AppIcons.Error,
                "Can't load additional gates", "Check your connection and database permissions.", "Retry", { retry++ }, danger = true)
          }
        }
        if (deviceDetails != null) item(key = "floodgate_details") {
            var expanded by rememberSaveable { mutableStateOf(false) }
            Surface(color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
                border = androidx.compose.foundation.BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200)) {
                Column(Modifier.fillMaxWidth().padding(FloodGateSpacing.S16)) {
                    Text("FloodGate 01", style = MaterialTheme.typography.titleLarge, color = FloodGateNeutral900)
                    Text("Flood barrier · Main Entrance", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600)
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
                        Text(if (expanded) "Hide details" else "View FloodGate 01 details", color = FloodGatePrimaryStrong,
                            style = MaterialTheme.typography.labelLarge)
                    }
                    if (expanded) deviceDetails()
                }
            }
        }
        items(gates, key = { it.id }) { gate -> ExternalLedCard(onAuthLost, gate, collapsible = true) }
    }
    if (adding) {
        var id by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { if (!busy) adding = false },
            shape = RoundedCornerShape(FloodGateRadius.Sheet), containerColor = FloodGateNeutral0,
            title = { Text("Add gate", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S12)) {
                    Text("Give each ESP32 a unique ID and configure its firmware to use the matching path.")
                    OutlinedTextField(id, { id = it; message = null }, label = { Text("Device ID (e.g. gate2)") }, singleLine = true, enabled = !busy)
                    OutlinedTextField(name, { name = it; message = null }, label = { Text("Name (e.g. Back gate)") }, singleLine = true, enabled = !busy)
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                val deviceId = id.trim()
                if (!GateDevice.validId(deviceId) || deviceId == "gate1" || name.trim().isEmpty() || name.trim().length > 60) {
                    message = "Use a unique lowercase ID (letters, digits, - or _) and a name of 1–60 characters. gate1 is reserved."
                } else {
                    busy = true
                    repository.add(deviceId, name.trim()) { success ->
                        busy = false
                        if (success) adding = false else message = "Could not add gate. The ID may already exist, or access was denied."
                    }
                }
            }) { Text("Add") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { adding = false }) { Text("Cancel") } })
    }
}
