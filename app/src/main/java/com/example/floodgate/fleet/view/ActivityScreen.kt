package com.example.floodgate.fleet.view

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.example.floodgate.activity.ActivityEvent
import com.example.floodgate.activity.ActivityEvents
import com.example.floodgate.activity.ActivityFeedState
import com.example.floodgate.activity.ActivitySeverity
import com.example.floodgate.activity.ActivityType
import com.example.floodgate.fleet.presenter.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import com.example.floodgate.ui.theme.*
import kotlinx.coroutines.delay

private val Gap = FloodGateSpacing
private const val ALL = "All"
private val SEVERITIES = listOf(ALL, "Critical", "Warning", "Info")

/** What the Activity screen can ask of the feed, and where a row leads. */
internal class ActivityActions(
    val open: (ActivityEvent) -> Unit,
    val setRead: (String, Boolean) -> Unit,
    val markAllRead: () -> Unit,
    val dismiss: (String) -> Unit,
    val restore: (String) -> Unit,
    val retry: () -> Unit
)

/** The permission card's inputs; null hides it (tests, or nothing to ask). */
internal class PromptSlot(val access: NotificationAccess, val onNotNow: () -> Unit)

private sealed interface Entry {
    val key: String
    object Prompt : Entry { override val key = "prompt" }
    object Offline : Entry { override val key = "offline" }
    object SeverityFilter : Entry { override val key = "f_severity" }
    object DeviceFilter : Entry { override val key = "f_device" }
    class Header(val section: ActivityEvents.Section) : Entry { override val key = "s_${section.name}" }
    class Row(val event: ActivityEvent) : Entry { override val key = event.id }
    class Message(override val key: String) : Entry
}

/**
 * Every floodgate's activity, newest first, grouped by day: the server's alerts and events plus the changes the
 * app sees (water threshold, gate moves, heartbeat, sensor faults, command results). Kept on the phone, so it
 * still reads offline. Swipe right to mark read or unread, left to dismiss; tap to open the floodgate.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ActivityScreen(state: FleetUiState, feed: ActivityFeedState, actions: ActivityActions, modifier: Modifier = Modifier,
                            prompt: PromptSlot? = null, focusEventId: String? = null, onFocusHandled: () -> Unit = {}) {
    var severity by rememberSaveable { mutableStateOf(ALL) }
    var device by rememberSaveable { mutableStateOf(ALL) }
    var highlighted by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<String?>(null) }
    val reduced = rememberReducedMotion()
    val list = rememberLazyListState()

    val devices = listOf(ALL) + (state.devices.map { it.id } + feed.events.mapNotNull { it.deviceId }).distinct().sorted()
    val shown = feed.events.filter { e ->
        (severity == ALL || e.severity.name.equals(severity, ignoreCase = true)) && (device == ALL || e.deviceId == device)
    }
    val fleetError = state.data.eventsError ?: state.data.alertsError
    val fleetLoaded = state.data.alertsLoaded && state.data.eventsLoaded
    val names = state.devices.associate { it.id to (it.info.name?.takeIf(String::isNotBlank) ?: it.id) }

    val entries = buildList<Entry> {
        if (prompt != null && prompt.access.status != NotificationAccess.Status.ALLOWED) add(Entry.Prompt)
        if (fleetError != null && feed.events.isNotEmpty()) add(Entry.Offline)
        add(Entry.SeverityFilter)
        if (devices.size > 2) add(Entry.DeviceFilter)
        when {
            feed.error != null -> add(Entry.Message("error_store"))
            feed.loading || (feed.events.isEmpty() && !fleetLoaded && fleetError == null) -> add(Entry.Message("loading"))
            feed.events.isEmpty() && fleetError != null -> add(Entry.Message("error_fleet"))
            feed.events.isEmpty() -> add(Entry.Message("empty"))
            shown.isEmpty() -> add(Entry.Message("filtered"))
            else -> ActivityEvents.sections(shown, state.now.takeIf { it > 0 } ?: System.currentTimeMillis()).forEach { (section, rows) ->
                add(Entry.Header(section)); rows.forEach { add(Entry.Row(it)) }
            }
        }
    }

    // A notification tap: clear filters that would hide the row, scroll to it, mark it read and highlight it briefly.
    LaunchedEffect(focusEventId, feed.loading, feed.events) {
        val id = focusEventId ?: return@LaunchedEffect
        if (feed.loading) return@LaunchedEffect
        val target = feed.events.firstOrNull { it.id == id }
        if (target == null) { if (fleetLoaded) onFocusHandled(); return@LaunchedEffect }
        severity = ALL; device = ALL
        onFocusHandled()
        actions.setRead(id, true)
        highlighted = id
    }
    LaunchedEffect(highlighted, entries.size) {
        val id = highlighted ?: return@LaunchedEffect
        val index = entries.indexOfFirst { it.key == id }
        if (index >= 0) { if (reduced) list.scrollToItem(index) else list.animateScrollToItem(index) }
        delay(2_400); highlighted = null
    }
    LaunchedEffect(undo) { if (undo != null) { delay(5_000); undo = null } }

    Box(modifier.fillMaxSize().testTag("activity_screen")) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = Gap.S20, end = Gap.S8, top = Gap.S20), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                    Text("Activity", style = MaterialTheme.typography.headlineMedium, color = FloodGateNeutral900,
                        modifier = Modifier.semantics { heading() })
                    Text(if (feed.unread > 0) "All floodgates · ${feed.unread} unread" else "All floodgates",
                        style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral600, modifier = Modifier.testTag("activity_unread"))
                }
                TextButton(onClick = actions.markAllRead, enabled = feed.unread > 0,
                    colors = ButtonDefaults.textButtonColors(contentColor = FloodGatePrimaryStrong),
                    modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("mark_all_read")) {
                    AppIcon(AppIcons.MarkRead, null, FloodGateSize.Icon)
                    Spacer(Modifier.width(Gap.S8))
                    Text("Mark all read", style = MaterialTheme.typography.labelLarge)
                }
            }
            LazyColumn(Modifier.fillMaxSize().testTag("activity_list"), state = list,
                contentPadding = PaddingValues(Gap.S20), verticalArrangement = Arrangement.spacedBy(Gap.S12)) {
                items(entries, key = { it.key }, contentType = { it::class }) { entry ->
                    when (entry) {
                        Entry.Prompt -> prompt?.let { NotificationPrompt(it.access, it.onNotNow) }
                        Entry.Offline -> OfflineNote(FleetPresenter.message(fleetError ?: return@items), actions.retry)
                        Entry.SeverityFilter -> Filters(SEVERITIES, severity, "severity") { severity = it }
                        Entry.DeviceFilter -> Filters(devices, device, "device") { device = it }
                        is Entry.Header -> Text(entry.section.label, Modifier.padding(top = Gap.S8).semantics { heading() }.testTag("section_${entry.section.name}"),
                            style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral600)
                        is Entry.Row -> SwipeRow(entry.event, names[entry.event.deviceId] ?: entry.event.deviceId, state.now,
                            highlighted == entry.event.id, actions, reduced, Modifier.animateItemPlacement(tween(if (reduced) 0 else Motion.ENTER_MS, easing = EaseOut))) {
                            undo = entry.event.id
                        }
                        is Entry.Message -> when (entry.key) {
                            "error_store" -> StateMessage(AppIcons.Error, "Can't show activity", feed.error.orEmpty(), "Retry", actions.retry, danger = true)
                            "loading" -> Column(verticalArrangement = Arrangement.spacedBy(Gap.S12)) { repeat(3) { SkeletonCard(lines = 2) } }
                            "error_fleet" -> StateMessage(AppIcons.Error, "Can't load activity", FleetPresenter.message(fleetError ?: return@items),
                                "Retry", actions.retry, danger = true)
                            "empty" -> StateMessage(AppIcons.Empty, "No activity yet.",
                                "Alerts, gate movements and floodgate status changes appear here.")
                            else -> StateMessage(AppIcons.Empty, "Nothing matches these filters.", "Try another severity or floodgate.",
                                "Clear filters", { severity = ALL; device = ALL })
                        }
                    }
                }
            }
        }
        AnimatedVisibility(undo != null, Modifier.align(Alignment.BottomCenter).padding(Gap.S16),
            enter = fadeIn(tween(Motion.ENTER_MS)), exit = fadeOut(tween(Motion.EXIT_MS))) {
            Surface(color = FloodGateNeutral900, shape = RoundedCornerShape(FloodGateRadius.Card), modifier = Modifier.testTag("undo_bar")) {
                Row(Modifier.padding(start = Gap.S16, end = Gap.S4), verticalAlignment = Alignment.CenterVertically) {
                    Text("Removed from Activity", style = MaterialTheme.typography.bodyMedium, color = FloodGateNeutral0)
                    Spacer(Modifier.width(Gap.S8))
                    TextButton(onClick = { undo?.let(actions.restore); undo = null }, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("undo")) {
                        Text("Undo", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimarySoft)
                    }
                }
            }
        }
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

/** Cached rows stay readable when Firebase can't be reached; this says so instead of replacing them with an error. */
@Composable
private fun OfflineNote(message: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(FloodGateNeutral100Ramp, RoundedCornerShape(FloodGateRadius.Card))
        .padding(start = Gap.S12, end = Gap.S4).testTag("activity_offline"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
        StatusIcon(Tone.WARN, icon = AppIcons.Offline)
        Text("Showing saved activity. $message", Modifier.weight(1f).padding(vertical = Gap.S8),
            style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget)) {
            Text("Retry", style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
        }
    }
}

internal fun ActivitySeverity.tone() = when (this) {
    ActivitySeverity.CRITICAL -> Tone.DANGER
    ActivitySeverity.WARNING -> Tone.WARN
    ActivitySeverity.INFO -> Tone.INFO
}

private fun ActivitySeverity.label() = when (this) {
    ActivitySeverity.CRITICAL -> "Critical"
    ActivitySeverity.WARNING -> "Warning"
    ActivitySeverity.INFO -> "Info"
}

/** One glyph per kind of event, from the shared registry; the severity tone colours it. */
@DrawableRes
internal fun ActivityEvent.glyph(): Int = when (type) {
    ActivityType.ALERT, "INCIDENT_OPENED", ActivityType.RISK_CRITICAL -> AppIcons.Flood
    ActivityType.ALERT_CLOSED, "INCIDENT_CLOSED", ActivityType.DEVICE_ONLINE, ActivityType.SENSOR_OK,
    ActivityType.RISK_CLEARED -> AppIcons.Ok
    ActivityType.WATER_HIGH, ActivityType.WATER_NORMAL -> AppIcons.WaterLevel
    ActivityType.GATE_OPENED, "MANUAL_OPEN" -> AppIcons.GateOpen
    ActivityType.GATE_CLOSED, "MANUAL_CLOSE" -> AppIcons.GateClosed
    ActivityType.DEVICE_OFFLINE -> AppIcons.Offline
    ActivityType.SENSOR_FAULT -> AppIcons.Danger
    ActivityType.COMMAND_APPLIED -> AppIcons.Selected
    ActivityType.COMMAND_REJECTED -> AppIcons.Error
    "MODE_CHANGED" -> AppIcons.AutoMode
    "OPERATOR_OVERRIDE" -> AppIcons.Manual
    else -> when (ConsoleRules.source(type)) {
        EventSource.VISION -> AppIcons.Vision
        EventSource.DECISION -> AppIcons.Decision
        EventSource.USER -> AppIcons.Person
        EventSource.DEVICE -> AppIcons.Device
    }
}

/**
 * Swipe right toggles read (the row springs back); swipe left removes it, with Undo. Both are also
 * TalkBack actions, since a swipe alone isn't reachable without touch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(e: ActivityEvent, deviceName: String?, now: Long, highlighted: Boolean, actions: ActivityActions,
                     reduced: Boolean, modifier: Modifier, onDismissed: () -> Unit) {
    val dismiss = rememberDismissState(confirmValueChange = { v ->
        when (v) {
            DismissValue.DismissedToStart -> { actions.dismiss(e.id); onDismissed(); true }
            DismissValue.DismissedToEnd -> { actions.setRead(e.id, !e.isRead); false }
            DismissValue.Default -> true
        }
    })
    SwipeToDismiss(dismiss, modifier = modifier.testTag("activity_${e.id}"),
        background = {
            val toEnd = dismiss.dismissDirection == DismissDirection.StartToEnd
            Row(Modifier.fillMaxSize().background(if (toEnd) FloodGatePrimarySoft else FloodGateNeutral100Ramp, RoundedCornerShape(FloodGateRadius.Card))
                .padding(horizontal = Gap.S20), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (toEnd) Arrangement.Start else Arrangement.End) {
                WithContentColor(if (toEnd) FloodGatePrimaryStrong else FloodGateNeutral600) {
                    AppIcon(if (toEnd) AppIcons.MarkRead else AppIcons.Dismiss, null, FloodGateSize.IconLarge)
                    Spacer(Modifier.width(Gap.S8))
                    Text(if (!toEnd) "Remove" else if (e.isRead) "Mark unread" else "Mark read", style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        dismissContent = { ActivityRow(e, deviceName, now, highlighted, actions, reduced) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityRow(e: ActivityEvent, deviceName: String?, now: Long, highlighted: Boolean, actions: ActivityActions, reduced: Boolean) {
    val tone = e.severity.tone()
    val unreadDot by animateFloatAsState(if (e.isRead) 0f else 1f, tween(if (reduced) 0 else Motion.COLOR_MS), label = "unread")
    Surface(onClick = { actions.open(e) }, color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = if (highlighted) BorderStroke(FloodGateSize.Hairline * 2, FloodGatePrimary) else BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200),
        modifier = Modifier.fillMaxWidth().semantics {
            stateDescription = if (e.isRead) "Read" else "Unread"
            customActions = listOf(
                CustomAccessibilityAction(if (e.isRead) "Mark unread" else "Mark read") { actions.setRead(e.id, !e.isRead); true },
                CustomAccessibilityAction("Remove from Activity") { actions.dismiss(e.id); true })
        }) {
        Row(Modifier.padding(Gap.S16), horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            Box(Modifier.padding(top = Gap.S4 / 2)) { StatusIcon(tone, FloodGateSize.Icon, e.glyph()) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gap.S8)) {
                    Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = FloodGateNeutral900,
                        fontWeight = if (e.isRead) FontWeight.Medium else FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(ago(e.timestamp, now.takeIf { it > 0 } ?: System.currentTimeMillis()), style = MaterialTheme.typography.bodySmall,
                        color = FloodGateNeutral600)
                    Box(Modifier.size(Gap.S8).alpha(unreadDot).background(FloodGatePrimary, CircleShape)
                        .then(if (e.isRead) Modifier else Modifier.testTag("unread_dot")))
                }
                Text(e.message, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRowCompat {
                    ToneChip(e.severity.label(), tone, icon = null)
                    if (deviceName != null) Text(deviceName, Modifier.background(FloodGateNeutral100Ramp, RoundedCornerShape(FloodGateRadius.Chip))
                        .padding(horizontal = Gap.S8, vertical = Gap.S4), style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
                    Text(clock(e.timestamp), Modifier.padding(vertical = Gap.S4), style = MaterialTheme.typography.labelMedium, color = FloodGateNeutral600)
                }
            }
        }
    }
}
