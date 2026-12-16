package com.example.floodgate.activity

import com.example.floodgate.fleet.model.Alert
import com.example.floodgate.fleet.model.Config
import com.example.floodgate.fleet.model.DeviceSnapshot
import com.example.floodgate.fleet.model.Log
import com.example.floodgate.fleet.model.Position
import com.example.floodgate.fleet.model.Severity
import com.example.floodgate.fleet.model.DecisionState
import com.example.floodgate.fleet.presenter.ConsoleRules
import com.example.floodgate.fleet.presenter.HomeRules
import com.example.floodgate.fleet.presenter.Risk
import java.util.Calendar
import java.util.TimeZone

/**
 * Turns the live backend contract into feed rows. Pure Kotlin, so every rule here is unit-tested.
 * Wording follows the console: plain statements of what happened, never a guess.
 */
object ActivityEvents {

    // ---- server alerts and events ----

    fun severity(s: Severity?) = when (s) {
        Severity.HIGH, Severity.CRITICAL, Severity.UNGRADED -> ActivitySeverity.CRITICAL
        Severity.LOW, Severity.MODERATE -> ActivitySeverity.WARNING
        null, Severity.NONE -> ActivitySeverity.INFO
    }

    /** An open alert is one row per severity, so an escalation is news; its closing is another row. */
    fun fromAlert(a: Alert): ActivityEvent = if (a.active) ActivityEvent(
        id = "alert:${a.incidentId}:${a.severity?.name ?: "UNKNOWN"}", type = ActivityType.ALERT,
        title = when (a.severity) {
            Severity.HIGH, Severity.CRITICAL, Severity.UNGRADED -> "Flood alert"
            Severity.MODERATE -> "Water rising"
            Severity.LOW -> "Water detected"
            null, Severity.NONE -> "Alert"
        },
        message = a.message.ifBlank { "Incident ${a.incidentId} is open." },
        severity = severity(a.severity), timestamp = a.timestamp, deviceId = a.deviceId.ifEmpty { null }, incidentId = a.incidentId
    ) else ActivityEvent(
        id = "alert:${a.incidentId}:closed", type = ActivityType.ALERT_CLOSED, title = "Alert closed",
        message = "Incident ${a.incidentId} is closed.", severity = ActivitySeverity.INFO, timestamp = a.timestamp,
        deviceId = a.deviceId.ifEmpty { null }, incidentId = a.incidentId
    )

    private val SERVER_TYPES = mapOf(
        "INCIDENT_OPENED" to ("Flood incident opened" to ActivitySeverity.CRITICAL),
        "INCIDENT_CLOSED" to ("Incident closed" to ActivitySeverity.INFO),
        "ALERT_SENT" to ("Alert sent" to ActivitySeverity.INFO),
        "DECISION_CHANGED" to ("Decision changed" to ActivitySeverity.INFO),
        "SENSOR_VISION_DISAGREE" to ("Sensor and camera disagree" to ActivitySeverity.WARNING),
        "OPERATOR_OVERRIDE" to ("Manual override" to ActivitySeverity.WARNING),
        "MANUAL_OPEN" to ("Gate opened manually" to ActivitySeverity.INFO),
        "MANUAL_CLOSE" to ("Gate closed manually" to ActivitySeverity.INFO),
        "MODE_CHANGED" to ("Control mode changed" to ActivitySeverity.INFO)
    )

    fun fromLog(l: Log): ActivityEvent {
        val known = SERVER_TYPES[l.type]
        val title = known?.first ?: humanize(l.type)
        val severity = known?.second ?: when {
            listOf("FAULT", "OFFLINE", "ERROR", "FAILED", "REJECTED").any { it in l.type } -> ActivitySeverity.WARNING
            else -> ActivitySeverity.INFO
        }
        return ActivityEvent(id = "event:${l.key}", type = l.type, title = title, message = l.message.ifBlank { title },
            severity = severity, timestamp = l.timestamp, deviceId = l.deviceId.ifEmpty { null }, incidentId = l.incidentId)
    }

    /** VISION_LOW_CONFIDENCE → "Vision low confidence". */
    fun humanize(type: String) = type.lowercase().replace('_', ' ').trim().replaceFirstChar { it.uppercase() }.ifEmpty { "Event" }

    // ---- changes the app derives from live state ----

    /**
     * Compares one floodgate with what was last seen and returns the rows for anything that changed,
     * plus the new watch state. The first sighting of a floodgate only records its state: nothing has
     * "changed" yet. When the phone itself is offline, heartbeat age says nothing about the device.
     */
    fun derive(d: DeviceSnapshot, prev: DeviceWatch?, now: Long, connected: Boolean,
               alerts: List<Alert> = emptyList()): Pair<List<ActivityEvent>, DeviceWatch> {
        val s = d.status
        val cfg = d.config ?: Config()
        val raw = s?.waterLevelRaw ?: d.latest?.raw
        // Same hysteresis as the firmware: once high, it stays high until it drops below threshold − hysteresis.
        val waterHigh = raw?.let { if (prev?.waterHigh == true) it >= cfg.thresholdRaw - cfg.hysteresisRaw else it >= cfg.thresholdRaw }
            ?: prev?.waterHigh
        val position = s?.gatePosition?.takeIf { it != Position.UNKNOWN }?.name ?: prev?.position
        val online = if (connected && s != null) ConsoleRules.heartbeatFresh(s, now) else prev?.online
        val fault = s?.sensorFault ?: prev?.sensorFault
        val ack = d.ack
        // The same word Home shows. Offline says nothing about the water, so the last known risk is kept.
        val risk = HomeRules.risk(d, alerts, connected, now).takeIf { it != Risk.OFFLINE }?.name ?: prev?.risk
        val next = DeviceWatch(d.id, position, waterHigh, online, fault, ack?.commandId ?: prev?.lastAckId, risk)
        if (prev == null) return emptyList<ActivityEvent>() to next

        val at = s?.lastSeen?.takeIf { it > 0 } ?: now
        val id = d.id
        fun row(key: String, type: String, title: String, message: String, sev: ActivitySeverity, time: Long = at) =
            ActivityEvent("$type:$id:$key", type, title, message, sev, time, deviceId = id)

        val out = mutableListOf<ActivityEvent>()
        if (prev.waterHigh != null && waterHigh != null && waterHigh != prev.waterHigh) out += if (waterHigh)
            row("$at", ActivityType.WATER_HIGH, "Water above threshold",
                "The sensor reads $raw, at or above the threshold of ${cfg.thresholdRaw}.", ActivitySeverity.WARNING)
            else row("$at", ActivityType.WATER_NORMAL, "Water back below threshold",
                "The sensor reads $raw, below ${cfg.thresholdRaw - cfg.hysteresisRaw}.", ActivitySeverity.INFO)
        if (prev.position != null && position != null && position != prev.position) out += if (position == Position.CLOSED.name)
            row("$at", ActivityType.GATE_CLOSED, "Gate closed", "The floodgate reports its gate closed.", ActivitySeverity.INFO)
            else row("$at", ActivityType.GATE_OPENED, "Gate opened", "The floodgate reports its gate open.", ActivitySeverity.INFO)
        if (prev.online != null && online != null && online != prev.online) out += if (!online)
            row("$now", ActivityType.DEVICE_OFFLINE, "Floodgate offline",
                "No heartbeat for over ${ConsoleRules.HEARTBEAT_FRESH_MS / 1000} s. Its readings and gate state may be out of date.",
                ActivitySeverity.WARNING, now)
            else row("$at", ActivityType.DEVICE_ONLINE, "Floodgate back online", "The heartbeat is fresh again.", ActivitySeverity.INFO)
        if (prev.sensorFault != null && fault != null && fault != prev.sensorFault) out += if (fault)
            row("$at", ActivityType.SENSOR_FAULT, "Water sensor fault", "The water sensor reports a fault. Readings can't be trusted until it clears.",
                ActivitySeverity.WARNING)
            else row("$at", ActivityType.SENSOR_OK, "Water sensor recovered", "The water sensor no longer reports a fault.", ActivitySeverity.INFO)
        // Critical on Home must be in the feed even when no server alert arrives (decision state or the probe's own flag).
        // A watch saved before risk was tracked counts as not critical, so a flood already under way is still reported.
        val wasCritical = prev.risk == Risk.CRITICAL.name
        val isCritical = risk == Risk.CRITICAL.name
        // A server flood alert already puts this in the feed; a second row would announce the same flood twice.
        val alerted = alerts.any { it.active && severity(it.severity) == ActivitySeverity.CRITICAL }
        if (isCritical && !wasCritical && !alerted) out += ActivityEvent("${ActivityType.RISK_CRITICAL}:$id:$now", ActivityType.RISK_CRITICAL,
            "${d.info.name ?: id} is critical", criticalReason(d, alerts), ActivitySeverity.CRITICAL, now,
            deviceId = id, incidentId = d.decision?.incidentId?.takeIf { it.isNotEmpty() })
        else if (wasCritical && risk != null && !isCritical) out += ActivityEvent("${ActivityType.RISK_CLEARED}:$id:$now",
            ActivityType.RISK_CLEARED, "${d.info.name ?: id} is no longer critical",
            "Status is now ${Risk.valueOf(risk).label}.", ActivitySeverity.INFO, now, deviceId = id)
        if (ack != null && ack.commandId != prev.lastAckId) {
            val action = ack.action?.name ?: "Command"
            out += if (ack.result == "APPLIED") ActivityEvent("ack:${ack.commandId}", ActivityType.COMMAND_APPLIED, "$action applied",
                "The floodgate acknowledged the $action command.", ActivitySeverity.INFO, ack.timestamp, deviceId = id)
            else ActivityEvent("ack:${ack.commandId}", ActivityType.COMMAND_REJECTED, "$action ${ack.result.lowercase()}",
                ack.detail?.takeIf { it.isNotBlank() } ?: "The floodgate did not apply the $action command.",
                ActivitySeverity.WARNING, ack.timestamp, deviceId = id)
        }
        return out to next
    }

    /** Why Home says Critical, in the console's own words where it has them. */
    fun criticalReason(d: DeviceSnapshot, alerts: List<Alert>): String {
        val danger = alerts.filter { it.active && severity(it.severity) == ActivitySeverity.CRITICAL }.maxByOrNull { it.timestamp }
        return when (d.decision?.state) {
            DecisionState.CLOSE_ISSUED, DecisionState.CLOSING -> "An automatic close is in progress."
            DecisionState.CLOSED -> "The gate was closed automatically to hold back water."
            DecisionState.CONFIRMED -> "Flooding is confirmed."
            else -> when {
                d.status?.waterDetected == true -> "The water sensor detects water."
                danger != null -> danger.message.ifBlank { "A flood alert is active." }
                else -> "Flood risk is critical."
            }
        }
    }

    // ---- push messages ----

    /**
     * A data message from the notify function (cloud/notifications). It carries the raw alert or event, so
     * it maps through exactly the same rules as the synced copy and lands on the same id.
     */
    fun fromPush(data: Map<String, String>): ActivityEvent? {
        val ts = data["timestamp"]?.toLongOrNull() ?: return null
        val device = data["deviceId"].orEmpty()
        return when (data["kind"]) {
            "alert" -> fromAlert(Alert(data["incidentId"] ?: return null, device,
                data["severity"]?.let { v -> Severity.values().firstOrNull { it.name == v } }, data["message"].orEmpty(),
                data["state"] ?: "ACTIVE", data["channel"]?.takeIf { it.isNotEmpty() }, ts))
            "event" -> fromLog(Log(data["key"] ?: return null, data["type"] ?: "UNKNOWN", data["message"].orEmpty(), ts, device,
                data["incidentId"]?.takeIf { it.isNotEmpty() }))
            else -> null
        }
    }

    // ---- feed and notification helpers ----

    enum class Section(val label: String) { TODAY("Today"), YESTERDAY("Yesterday"), EARLIER("Earlier") }

    /** Newest first, split by the phone's calendar day. */
    fun sections(events: List<ActivityEvent>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Pair<Section, List<ActivityEvent>>> {
        val today = Calendar.getInstance(zone).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val startToday = today.timeInMillis
        val startYesterday = today.apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        return events.sortedByDescending { it.timestamp }.groupBy {
            when {
                it.timestamp >= startToday -> Section.TODAY
                it.timestamp >= startYesterday -> Section.YESTERDAY
                else -> Section.EARLIER
            }
        }.toList().sortedBy { it.first.ordinal }
    }

    /**
     * Rows that describe the same thing share one notification, which updates instead of stacking:
     * everything about one incident (its alert, escalations, INCIDENT_OPENED), or repeats of one kind of event on one gate.
     */
    fun notificationKey(e: ActivityEvent) = e.incidentId?.let { "incident:$it" } ?: "${e.deviceId ?: "fleet"}:${e.type}"

    /** Only recent news is announced. Older rows that arrive late (first sync, days offline) go quietly into the feed. */
    const val NOTIFY_WINDOW_MS = 60 * 60 * 1000L
}
