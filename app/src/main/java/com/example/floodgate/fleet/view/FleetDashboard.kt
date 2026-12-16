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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.floodgate.activity.ActivityDeepLink
import com.example.floodgate.activity.ActivityEvent
import com.example.floodgate.activity.ActivityRepository
import com.example.floodgate.activity.ActivityType
import com.example.floodgate.activity.ActivityViewModel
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

/** The Activity feed's view model, over the app's real store unless a test supplies one. */
@Composable
fun rememberActivityViewModel(repository: ActivityRepository? = null): ActivityViewModel {
    val context = LocalContext.current
    val repo = repository ?: remember { ActivityRepository.get(context) }
    return viewModel(key = "activity-${System.identityHashCode(repo)}", factory = ActivityViewModel.Factory(repo))
}

/** The signed-in console: four tabs, plus Water and Camera detail screens opened from Home. */
@Composable
fun FleetDashboard(tab: FleetTab, onTabChange: (FleetTab) -> Unit, repository: FleetRepository, onSignOut: () -> Unit,
                   modifier: Modifier = Modifier, activity: ActivityViewModel = rememberActivityViewModel(),
                   askForNotifications: Boolean = true) {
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

    // Mirror the live data into the Activity feed: on every change, and every few seconds so a heartbeat that
    // stops arriving still turns into "Floodgate offline".
    LaunchedEffect(state.data, state.now / 5_000) { activity.ingest(state.data, state.now) }
    LaunchedEffect(state.role) { if (state.role != null) activity.repository.signedIn() }
    val signOut = { activity.repository.signOut(); onSignOut() }

    val session = state.session
    // No role → no console. Sign-up always grants one, so this is an account the Home Owner hasn't added.
    if (session != null && session.roleLoaded && session.role == null) {
        Column(modifier.fillMaxSize().padding(FloodGateSpacing.S20), verticalArrangement = Arrangement.Center) {
            StateMessage(AppIcons.Locked, "No access yet", "Ask the Home Owner to add this account.",
                "Sign out", signOut, modifier = Modifier.testTag("role_required"))
        }
    } else Console(state, presenter, tab, onTabChange, signOut, modifier, activity, askForNotifications)
}

@Composable
private fun Console(state: FleetUiState, presenter: FleetPresenter, tab: FleetTab, onTabChange: (FleetTab) -> Unit,
                    onSignOut: () -> Unit, modifier: Modifier, activity: ActivityViewModel, askForNotifications: Boolean) {
    val view = LocalView.current
    var switcherOpen by rememberSaveable { mutableStateOf(false) }
    var detailName by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { presenter.select(it); detailName = null; onTabChange(FleetTab.HOME) }
    val send: (Action) -> Unit = { if (presenter.send(it)) Haptics.command(view) }

    val reduced = rememberReducedMotion()
    val detail = detailName?.let(Detail::valueOf)?.takeIf { tab == FleetTab.HOME }

    // Water and Camera grow out of the card that opened them and shrink back into it. Home stays composed
    // underneath, so the user returns to the same scroll position. A restored detail (no card bounds) snaps open.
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

    // A notification tap lands on Activity; the screen scrolls to the row and consumes the link.
    val link by ActivityDeepLink.pending.collectAsState()
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        detailName = null; onTabChange(FleetTab.ALERTS)
        if (link?.eventId == null) ActivityDeepLink.consume()
    }
    val feed by activity.state.collectAsState()
    val prefs = activity.repository.prefs
    val promptDismissed by prefs.promptDismissed.collectAsState()
    val waterPercent by prefs.waterPercent.collectAsState()
    val access = if (askForNotifications) rememberNotificationAccess(prefs) else null
    // A row opens what it is about: water and alerts → Water, camera → Camera, anything else → that gate's Home.
    val actions = ActivityActions(
            open = { e ->
                activity.setRead(e.id)
                val id = e.deviceId
                if (id != null && state.devices.any { it.id == id }) {
                    presenter.select(id); origin = null
                    detailName = e.destination()?.name
                    onTabChange(FleetTab.HOME)
                }
            },
            setRead = { id, read -> activity.setRead(id, read) },
            markAllRead = { activity.markAllRead() },
            dismiss = { activity.dismiss(it) },
            restore = { activity.restore(it) },
            retry = presenter::retry)

    Box(modifier.fillMaxSize().onGloballyPositioned { host = it.positionInRoot() }) {
        Box(Modifier.fillMaxSize().then(if (shown != null) Modifier.clearAndSetSemantics {} else Modifier)) {
            Crossfade(tab, animationSpec = tween(Motion.EXIT_MS + 20), label = "fleetTab") { current ->
                when (current) {
                    FleetTab.HOME -> HomeDashboard(state, send, select, onOpenSwitcher = { switcherOpen = true },
                        onOpenAlerts = { onTabChange(FleetTab.ALERTS) },
                        onOpenWater = open(Detail.WATER), onOpenCamera = open(Detail.CAMERA),
                        onRetry = presenter::retry, onOpenDevices = { onTabChange(FleetTab.DEVICES) },
                        focused = switcherOpen, unread = feed.unread, onRefresh = presenter::refresh)
                    FleetTab.DEVICES -> FloodgatesScreen(state, onOpen = select, onAdd = { adding = true }, onRetry = presenter::retry,
                        modifier = Modifier.stagedBehind(adding, reduced), onLink = presenter::linkDevice,
                        onUnlink = presenter::unlinkDevice, onApprove = presenter::approveRequest)
                    FleetTab.ALERTS -> ActivityScreen(state, feed, actions,
                        prompt = access?.takeIf { !promptDismissed }?.let { PromptSlot(it, prefs::dismissPrompt) },
                        focusEventId = link?.eventId, onFocusHandled = ActivityDeepLink::consume)
                    FleetTab.SETTINGS -> SettingsScreen(state, onSelect = presenter::select,
                        onSaveConfig = presenter::saveConfig, onSaveVision = presenter::saveVisionConfig,
                        onAddUser = presenter::addUser, onLinkUser = presenter::linkUser, onRevokeRole = presenter::revokeRole,
                        onSignOut = onSignOut,
                        prefs = prefs, onClearActivity = { activity.repository.clearSaved() })
                }
            }
        }
        shown?.let { d ->
            val from = origin?.translate(-host.x, -host.y)
            Box(Modifier.fillMaxSize().expandFrom(from, { expand.value }, reduced).background(FloodGateDashboardBackground)) {
                when (d) {
                    Detail.WATER -> WaterScreen(state, onBack = { detailName = null }, percentByDefault = waterPercent)
                    Detail.CAMERA -> CameraScreen(state, onBack = { detailName = null })
                }
            }
        }
    }
    BackHandler(enabled = detail == null && tab != FleetTab.HOME) { onTabChange(FleetTab.HOME) }

    if (switcherOpen) DeviceSwitcherSheet(state, onSelect = { presenter.select(it); switcherOpen = false },
        onManage = { switcherOpen = false; onTabChange(FleetTab.DEVICES) }, onDismiss = { switcherOpen = false })
    // Registering adds the floodgate to deviceIndex only; it is never linked to an account here.
    if (adding && state.isAdmin) AddFloodgateDialog(state.data.index.map { it.id }.toSet(),
        onAdd = { info, done -> presenter.addDevice(info, done) },
        onDismiss = { adding = false })
}

private fun ActivityEvent.destination(): Detail? = when {
    type == ActivityType.ALERT || type.startsWith("WATER_") || type.startsWith("INCIDENT_") || type.startsWith("SENSOR_FAULT") -> Detail.WATER
    type.startsWith("VISION_") || type == "SENSOR_VISION_DISAGREE" -> Detail.CAMERA
    else -> null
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
