package com.example.floodgate.fleet.view

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.theme.*

enum class FleetTab { HOME, DEVICES, ALERTS, SETTINGS }

private enum class Detail { WATER, CAMERA }

private class MainTimer : FleetTimer {
    private val handler = Handler(Looper.getMainLooper())
    private var job: Runnable? = null
    override fun start(tick: () -> Unit) {
        stop()
        job = object : Runnable {
            override fun run() { tick(); if (job === this) handler.postDelayed(this, 1000) }
        }.also { handler.postDelayed(it, 1000) }
    }
    override fun stop() { job?.let(handler::removeCallbacks); job = null }
}

/** The signed-in console: four tabs, plus Water and Camera detail screens opened from Home. */
@Composable
fun FleetDashboard(tab: FleetTab, onTabChange: (FleetTab) -> Unit, repository: FleetRepository, onSignOut: () -> Unit,
                   modifier: Modifier = Modifier) {
    val stateValue = remember { mutableStateOf(FleetUiState()) }
    val state by stateValue
    val presenter = remember(repository) {
        FleetPresenter(repository, object : FleetView {
            override fun render(state: FleetUiState) { stateValue.value = state }
        }, MainTimer())
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(presenter, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) presenter.start()
            if (event == Lifecycle.Event.ON_STOP) presenter.stop()
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) presenter.start()
        onDispose { lifecycle.removeObserver(observer); presenter.stop() }
    }

    val view = LocalView.current
    LaunchedEffect(state.incidentSignal) { if (state.incidentSignal > 0) Haptics.incident(view) }

    val session = state.session
    // No role → no console. Shown until an administrator grants one.
    if (session != null && session.roleLoaded && session.role == null) {
        Column(modifier.fillMaxSize().padding(FloodGateSpacing.S20), verticalArrangement = Arrangement.Center) {
            StateMessage(Icons.Filled.Lock, "No dashboard role", "An administrator must grant this account a dashboard role.",
                "Sign out", onSignOut, modifier = Modifier.testTag("role_required"))
        }
    } else Console(state, presenter, tab, onTabChange, onSignOut, modifier)
}

@Composable
private fun Console(state: FleetUiState, presenter: FleetPresenter, tab: FleetTab, onTabChange: (FleetTab) -> Unit,
                    onSignOut: () -> Unit, modifier: Modifier) {
    val view = LocalView.current
    var switcherOpen by rememberSaveable { mutableStateOf(false) }
    var detailName by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { presenter.select(it); detailName = null; onTabChange(FleetTab.HOME) }
    val send: (Action) -> Unit = { if (presenter.send(it)) Haptics.command(view) }

    val detail = detailName?.let(Detail::valueOf)?.takeIf { tab == FleetTab.HOME }
    when (detail) {
        Detail.WATER -> WaterScreen(state, onBack = { detailName = null }, modifier = modifier)
        Detail.CAMERA -> CameraScreen(state, onBack = { detailName = null }, modifier = modifier)
        null -> Crossfade(tab, modifier, animationSpec = tween(Motion.EXIT_MS + 20), label = "fleetTab") { current ->
            when (current) {
                FleetTab.HOME -> HomeDashboard(state, send, select, onOpenSwitcher = { switcherOpen = true },
                    onOpenAlerts = { onTabChange(FleetTab.ALERTS) },
                    onOpenWater = { detailName = Detail.WATER.name }, onOpenCamera = { detailName = Detail.CAMERA.name },
                    onRetry = presenter::retry, onOpenDevices = { onTabChange(FleetTab.DEVICES) })
                FleetTab.DEVICES -> FloodgatesScreen(state, onOpen = select, onAdd = { adding = true }, onRetry = presenter::retry)
                FleetTab.ALERTS -> ActivityScreen(state, onOpenDevice = select, onRetry = presenter::retry)
                FleetTab.SETTINGS -> SettingsScreen(state, onSelect = presenter::select,
                    onSaveConfig = presenter::saveConfig, onSaveVision = presenter::saveVisionConfig,
                    onSetRole = presenter::setRole, onRevokeRole = presenter::revokeRole, onSignOut = onSignOut)
            }
        }
    }
    BackHandler(enabled = detail == null && tab != FleetTab.HOME) { onTabChange(FleetTab.HOME) }

    if (switcherOpen) DeviceSwitcherSheet(state, onSelect = { presenter.select(it); switcherOpen = false },
        onManage = { switcherOpen = false; onTabChange(FleetTab.DEVICES) }, onDismiss = { switcherOpen = false })
    if (adding && state.isAdmin) AddFloodgateDialog(state.devices.map { it.id }.toSet(),
        onAdd = { info, done -> presenter.addDevice(info) { e -> done(e); if (e == null) presenter.select(info.id) } },
        onDismiss = { adding = false })
}
