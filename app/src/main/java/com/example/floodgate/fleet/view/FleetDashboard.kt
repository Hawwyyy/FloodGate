package com.example.floodgate.fleet.view

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor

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
            StateMessage(AppIcons.Locked, "No dashboard role", "An administrator must grant this account a dashboard role.",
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

    val reduced = rememberReducedMotion()
    val detail = detailName?.let(Detail::valueOf)?.takeIf { tab == FleetTab.HOME }

    // Water and Camera grow out of the card that opened them and shrink back into it. Home stays composed
    // underneath, so the operator returns to the same scroll position. A restored detail (no card bounds) snaps open.
    var origin by remember { mutableStateOf<Rect?>(null) }
    var host by remember { mutableStateOf(Offset.Zero) }
    var shown by remember { mutableStateOf(detail) }
    val expand = remember { Animatable(if (detail != null) 1f else 0f) }
    LaunchedEffect(detail, tab) {
        when {
            detail != null -> { shown = detail
                if (origin == null) expand.snapTo(1f)
                else expand.animateTo(1f, tween(if (reduced) Motion.ENTER_MS else Motion.EXPAND_MS, easing = EaseOut)) }
            tab != FleetTab.HOME -> { expand.snapTo(0f); shown = null }
            shown != null -> { expand.animateTo(0f, tween(if (reduced) Motion.EXIT_MS else Motion.COLLAPSE_MS, easing = EaseOut)); shown = null }
        }
    }
    val open: (Detail) -> (Rect?) -> Unit = { d -> { bounds -> origin = bounds; detailName = d.name } }

    Box(modifier.fillMaxSize().onGloballyPositioned { host = it.positionInRoot() }) {
        Box(Modifier.fillMaxSize().then(if (shown != null) Modifier.clearAndSetSemantics {} else Modifier)) {
            Crossfade(tab, animationSpec = tween(Motion.EXIT_MS + 20), label = "fleetTab") { current ->
                when (current) {
                    FleetTab.HOME -> HomeDashboard(state, send, select, onOpenSwitcher = { switcherOpen = true },
                        onOpenAlerts = { onTabChange(FleetTab.ALERTS) },
                        onOpenWater = open(Detail.WATER), onOpenCamera = open(Detail.CAMERA),
                        onRetry = presenter::retry, onOpenDevices = { onTabChange(FleetTab.DEVICES) },
                        focused = switcherOpen)
                    FleetTab.DEVICES -> FloodgatesScreen(state, onOpen = select, onAdd = { adding = true }, onRetry = presenter::retry,
                        modifier = Modifier.stagedBehind(adding, reduced))
                    FleetTab.ALERTS -> ActivityScreen(state, onOpenDevice = select, onRetry = presenter::retry)
                    FleetTab.SETTINGS -> SettingsScreen(state, onSelect = presenter::select,
                        onSaveConfig = presenter::saveConfig, onSaveVision = presenter::saveVisionConfig,
                        onSetRole = presenter::setRole, onRevokeRole = presenter::revokeRole, onSignOut = onSignOut)
                }
            }
        }
        shown?.let { d ->
            val from = origin?.translate(-host.x, -host.y)
            Box(Modifier.fillMaxSize().expandFrom(from, { expand.value }, reduced).background(FloodGateDashboardBackground)) {
                when (d) {
                    Detail.WATER -> WaterScreen(state, onBack = { detailName = null })
                    Detail.CAMERA -> CameraScreen(state, onBack = { detailName = null })
                }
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

/**
 * Container transform without a shared-element API (Compose 1.5 has none): the detail screen is clipped to
 * the source card's rectangle and corner radius, then the clip and offset grow to fill the host.
 * Its content fades in over the first third so the card's text never visibly swaps for the header.
 * Only the layer's clip, translation and alpha change, so nothing re-lays out per frame.
 * Reduced motion, or no known card: a plain fade.
 */
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private fun Modifier.expandFrom(from: Rect?, progress: () -> Float, reduced: Boolean): Modifier = graphicsLayer {
    val p = progress()
    if (reduced || from == null) { alpha = p; return@graphicsLayer }
    alpha = (p / 0.33f).coerceIn(0f, 1f)
    translationY = from.top * (1 - p)
    val corner = FloodGateRadius.Card.toPx() * (1 - p)
    val clipRect = Rect(lerp(from.left, 0f, p), 0f, lerp(from.right, size.width, p), lerp(from.height, size.height, p))
    clip = true
    shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Rounded(RoundRect(clipRect, CornerRadius(corner)))
    }
}
