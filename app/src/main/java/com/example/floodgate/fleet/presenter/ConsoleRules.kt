package com.example.floodgate.fleet.presenter

import com.example.floodgate.fleet.model.*

/** Banner tones: danger/warn/info/muted/recover map to DANGER/WARN/INFO/NEUTRAL/OK. */
enum class Tone { OK, INFO, WARN, DANGER, NEUTRAL, MANUAL }

data class Banner(val tone: Tone, val text: String, val severity: Severity? = null)

data class Explanation(val situation: String, val effect: String, val next: String)

enum class CameraState { LIVE, STALE, OFF }

enum class EventSource { VISION, DECISION, OPERATOR, DEVICE }

/**
 * The web dashboard's business rules, so both clients agree on every derived state.
 * All times are server-clock epoch milliseconds (System.currentTimeMillis() + .info/serverTimeOffset).
 * Wording is copied verbatim from the web dashboard; don't reword it in one client only.
 */
object ConsoleRules {
    const val HEARTBEAT_FRESH_MS = 20_000L
    const val COMMAND_LIVE_MS = 30_000L
    const val VISION_STALE_MS = 10_000L
    const val ISSUE_WINDOW_MS = 4_500L
    const val ISSUE_LEAD_MS = 500L
    const val HISTORY_LIMIT = 120
    const val EVENTS_LIMIT = 200
    const val ALERTS_LIMIT = 50

    val ACTIVE_INCIDENT = setOf(DecisionState.CONFIRMED, DecisionState.ARMED, DecisionState.CLOSE_ISSUED,
        DecisionState.CLOSING, DecisionState.CLOSED)

    // ---- freshness ----

    fun heartbeatFresh(status: Status?, now: Long) = status != null && status.lastSeen > 0 && now - status.lastSeen < HEARTBEAT_FRESH_MS

    fun online(d: DeviceSnapshot, connected: Boolean, now: Long): Boolean {
        val s = d.status ?: return false
        return connected && s.online && s.wifiConnected && heartbeatFresh(s, now)
    }

    fun pendingAge(d: DeviceSnapshot, now: Long) = d.pending?.let { now - it.timestamp }

    /** Unacknowledged and younger than 30 s. */
    fun pendingLive(d: DeviceSnapshot, now: Long) = d.pending != null && d.ack == null && now - d.pending.timestamp < COMMAND_LIVE_MS

    /** Unacknowledged and 30 s or older. */
    fun pendingExpired(d: DeviceSnapshot, now: Long) = d.pending != null && d.ack == null && now - d.pending.timestamp >= COMMAND_LIVE_MS

    fun visionStale(v: VisionObservation?, now: Long) = v == null || v.observedAt <= 0 || now - v.observedAt > VISION_STALE_MS

    fun camera(v: VisionObservation?, now: Long) = when {
        v == null || v.observedAt <= 0 -> CameraState.OFF
        visionStale(v, now) -> CameraState.STALE
        else -> CameraState.LIVE
    }

    fun activeIncident(d: DeviceSnapshot) = d.decision?.state in ACTIVE_INCIDENT && d.decision?.incidentId != null

    // ---- commands ----

    fun canCommand(d: DeviceSnapshot, role: Role?, connected: Boolean, now: Long, inFlight: Boolean) =
        role != null && role != Role.viewer && online(d, connected, now) && d.commandChannelsReady &&
            !pendingLive(d, now) && !inFlight

    /**
     * The pending-slot transaction body, re-evaluated against the slot's current value.
     * Returns the row to write, or null to abort.
     */
    fun pendingRow(current: Command?, observedAckCommandId: String?, lastSeen: Long, commandId: String,
                   action: Action, issuedAt: Long, uid: String, now: Long): Command? {
        if (now - lastSeen >= HEARTBEAT_FRESH_MS) return null
        if (now - issuedAt > ISSUE_WINDOW_MS) return null
        if (current != null && current.commandId != observedAckCommandId && now - current.timestamp < COMMAND_LIVE_MS) return null
        return Command(commandId, action, issuedAt, uid)
    }

    fun requestedBy(issuedBy: String?, d: DeviceSnapshot, uid: String?): String = when {
        issuedBy == null -> "—"
        issuedBy == uid -> "You"
        issuedBy == d.bindings.device -> "Device"
        issuedBy == d.bindings.cv -> "CV service"
        issuedBy == d.bindings.decision -> "Decision service"
        else -> "Operator"
    }

    fun ackLabel(d: DeviceSnapshot, now: Long): String = when {
        d.pending == null -> "No command"
        d.ack != null -> d.ack.result + (d.ack.detail?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        pendingLive(d, now) -> "Awaiting device"
        else -> "Timed out · outcome unknown"
    }

    const val NOT_COMMITTED = "The queue changed or the device heartbeat expired. Check device status before retrying."

    // ---- banner (first match wins) ----

    fun banner(d: DeviceSnapshot, connected: Boolean, now: Long): Banner? {
        val s = d.status
        val decision = d.decision
        val sev = decision?.severity?.name ?: "UNKNOWN"
        if (!online(d, connected, now)) return Banner(Tone.NEUTRAL, "Device offline — heartbeat older than 20 seconds. No remote action.")
        s!!
        if (s.sensorFault) return Banner(Tone.WARN, "Probe faulted. " +
            (decision?.detail?.takeIf { it.isNotBlank() } ?: "Vision can alert only; close the gate manually if needed."),
            decision?.severity)
        if (d.ack != null && d.ack.result != "APPLIED")
            return Banner(Tone.WARN, "Device reported ${d.ack.result} for the last command. Check the gate position.")
        if (pendingExpired(d, now))
            return Banner(Tone.WARN, "Command expired after 30 seconds without an acknowledgement. Check the gate position.")
        when (decision?.state) {
            DecisionState.CLOSE_ISSUED, DecisionState.CLOSING ->
                return Banner(Tone.DANGER, "Closing: automatic close in progress — severity $sev.", decision.severity)
            DecisionState.CLOSED -> return Banner(Tone.DANGER, "Closed: closed automatically at severity $sev. It stays closed " +
                "while water is on the probe; when it dries, reopen the gate and re-arm AUTO to clear the incident.", decision.severity)
            DecisionState.ARMED -> return Banner(Tone.WARN, "Armed — alerting now, auto-closes if water persists.", decision.severity)
            DecisionState.MANUAL_OVERRIDE -> return Banner(Tone.WARN, "Operator override. The gate is in manual control, so the " +
                "automatic close is suspended while water is present. Re-arm AUTO to resume automatic closing.")
            DecisionState.RECOVERING -> return Banner(Tone.OK, "Probe dry — the gate stays closed until an operator reopens it.")
            DecisionState.RESET -> return Banner(Tone.OK, "Gate reopened — re-arm AUTO to clear the incident.")
            DecisionState.ALERT -> return Banner(Tone.WARN,
                decision.detail?.takeIf { it.isNotBlank() } ?: "Vision alert — operator review recommended.", decision.severity)
            else -> Unit
        }
        if (s.waterDetected && s.manual) return Banner(Tone.WARN, "Water detected. The automatic close is suspended because the " +
            "gate is in MANUAL mode. Re-arm AUTO to let the system close the gate.")
        if (s.waterDetected) return Banner(Tone.DANGER, "Water confirmed. The decision service is closing the gate.")
        if (s.confirmingSince > 0) return Banner(Tone.WARN, "Water detected — confirming within the 5 second window.")
        val v = d.vision
        if (!visionStale(v, now) && v?.severity != null && v.severity != Severity.NONE)
            return Banner(Tone.INFO, "Unconfirmed vision sighting — the probe is dry. Vision alone never closes the gate.", v.severity)
        return null
    }

    // ---- "What is happening" (first match wins) ----

    fun explanation(d: DeviceSnapshot, connected: Boolean, now: Long): Explanation {
        val s = d.status
        if (!online(d, connected, now) || s == null) return Explanation("The device is offline",
            "Heartbeats stopped more than 20 seconds ago, so no command can reach the gate. It keeps its last position.",
            "Check power and Wi-Fi. Commands sent now expire after 30 seconds without an acknowledgement.")
        if (s.sensorFault) return Explanation("The water probe has faulted",
            "Automatic close needs a trustworthy probe, so it is inhibited until the probe reads normally.",
            "Vision can still alert. Close the gate manually if water is present.")
        when (d.decision?.state) {
            DecisionState.CLOSE_ISSUED, DecisionState.CLOSING -> return Explanation("An automatic close was issued",
                "The device has not acknowledged the servo move yet.",
                "Wait for the acknowledgement. The gate position updates when it lands.")
            DecisionState.CLOSED -> return Explanation("The gate was closed automatically",
                "Water is still on the probe, so the gate stays closed.",
                "When the probe dries, press OPEN, then AUTO, to clear the incident.")
            DecisionState.RECOVERING -> return Explanation("The probe is dry again",
                "The gate stays closed until an operator reopens it.", "Press OPEN, then AUTO, to clear the incident.")
            DecisionState.RESET -> return Explanation("The gate was reopened",
                "The incident stays open until automatic control is re-armed.", "Press AUTO to clear the incident.")
            DecisionState.MANUAL_OVERRIDE -> return Explanation("Operator override is active",
                "The gate is in manual control, so the automatic close is suspended" +
                    (if (s.waterDetected) " while water is still detected." else "."),
                "Re-arm AUTO to resume automatic closing.")
            else -> Unit
        }
        if (s.waterDetected && s.manual) return Explanation("Water detected, but the gate is in MANUAL mode",
            "Automatic close is suspended by policy while the gate is manual.", "Press AUTO so the system can close the gate.")
        if (s.waterDetected && pendingLive(d, now)) return Explanation("Water detected, and a command is pending",
            "The device has not acknowledged the command yet.",
            "Give it a few seconds. If it stays unacknowledged, the command expires and the outcome is unknown.")
        if (d.ack != null && d.ack.result != "APPLIED") return Explanation("The last command was not applied",
            "The device reported ${d.ack.result}.", "Check the gate position and the servo wiring before retrying.")
        val v = d.vision
        if (!s.waterDetected && !visionStale(v, now) && v?.severity != null && v.severity != Severity.NONE)
            return Explanation("The camera reports water, the probe is dry",
                "Vision alone never closes the gate. It grades severity and alerts.",
                "No action is required unless the sighting persists.")
        if (s.manual) return Explanation("All clear, manual control", "The probe is dry and no incident is active.",
            "Press AUTO if you want the system to close the gate automatically on water.")
        return Explanation("All clear", "The probe is dry and no incident is active.",
            "Automatic control is armed. The gate closes automatically if the probe detects water.")
    }

    fun agreement(d: DeviceSnapshot, now: Long): String {
        val v = d.vision
        val wet = d.status?.waterDetected == true
        val sees = v?.severity != null && v.severity != Severity.NONE
        return when {
            v == null || v.observedAt <= 0 -> "No vision"
            visionStale(v, now) -> "Stale"
            wet && sees -> "Agree"
            wet -> "Disagree"
            sees -> "Vision only"
            else -> "Both clear"
        }
    }

    /** One line per Devices card, in priority order. */
    fun deviceHint(d: DeviceSnapshot, connected: Boolean, now: Long): String? {
        val s = d.status
        return when {
            !online(d, connected, now) || s == null -> "Device offline. Automatic close cannot run."
            s.sensorFault -> "Probe faulted. Automatic close is inhibited."
            d.decision?.state == DecisionState.MANUAL_OVERRIDE -> "Operator override. Automatic close suspended."
            d.decision?.state == DecisionState.CLOSED -> "Gate closed automatically. Awaiting probe recovery."
            d.decision?.state == DecisionState.RECOVERING -> "Probe dry. Reopen the gate and re-arm AUTO."
            d.decision?.state == DecisionState.RESET -> "Gate reopened. Re-arm AUTO to clear."
            s.waterDetected && s.manual -> "Water detected. Automatic close suspended in MANUAL mode."
            s.waterDetected -> "Water detected. The decision service is acting."
            else -> null
        }
    }

    /** Gate Control's contextual notes; several can apply at once. */
    fun gateHints(d: DeviceSnapshot, role: Role?, connected: Boolean, now: Long): List<String> = buildList {
        val s = d.status
        if (role == Role.viewer) add("Viewer access. An operator or administrator can issue commands.")
        if (!online(d, connected, now)) add("Commands require a fresh device heartbeat and an active Firebase connection.")
        if (s?.waterDetected == true && s.manual) add("Water is detected, but the gate is in MANUAL mode so the automatic " +
            "close is suspended. Press AUTO to let the system close the gate.")
        if (d.decision?.state == DecisionState.RECOVERING) add("The probe is dry. Reopen the gate, then press AUTO to clear the incident.")
        if (d.decision?.state == DecisionState.RESET) add("The gate is reopened. Press AUTO to clear the incident.")
        if (pendingLive(d, now)) add("A command is waiting for the device to acknowledge it. This usually takes a second or two.")
    }

    fun water(s: Status?) = when {
        s == null -> "Unknown"
        s.sensorFault -> "Fault"
        s.waterDetected -> "Detected"
        else -> "Clear"
    }

    /** Continuous confirmation: confirmingSince against config.confirmationMs. */
    fun confirmation(s: Status?, config: Config?, now: Long): String = when {
        s == null -> "Unknown"
        s.manual -> "Manual override"
        s.waterDetected -> "Confirmed"
        s.confirmingSince > 0 -> {
            val total = config?.confirmationMs ?: 5_000L
            val held = (now - s.confirmingSince).coerceIn(0, total)
            "%.1f s of %.1f s".format(held / 1000.0, total / 1000.0)
        }
        else -> "Waiting for detection"
    }

    // ---- activity ----

    private val DECISION_TYPES = setOf("DECISION_CHANGED", "ALERT_SENT", "SENSOR_VISION_DISAGREE",
        "INCIDENT_OPENED", "INCIDENT_CLOSED", "OPERATOR_OVERRIDE")
    private val OPERATOR_TYPES = setOf("MANUAL_OPEN", "MANUAL_CLOSE", "MODE_CHANGED")

    fun source(type: String) = when {
        type.startsWith("VISION_") -> EventSource.VISION
        type in DECISION_TYPES -> EventSource.DECISION
        type in OPERATOR_TYPES -> EventSource.OPERATOR
        else -> EventSource.DEVICE
    }

    const val DEVICE_EVENTS = "Device events"

    /** Newest first, grouped by incidentId; events without an incident go into "Device events". */
    fun groupEvents(events: List<Log>): List<Pair<String, List<Log>>> =
        events.sortedByDescending { it.timestamp }.groupBy { it.incidentId ?: DEVICE_EVENTS }.toList()
}

/** Settings forms: the same ranges the server rules enforce. Returns a message per invalid field. */
object ConfigRules {
    fun validate(c: Config): Map<String, String> = buildMap {
        if (c.thresholdRaw !in 0..4095) put("thresholdRaw", "0 to 4095")
        if (c.hysteresisRaw !in 1..4095) put("hysteresisRaw", "1 to 4095")
        if (c.confirmationMs !in 100L..60_000L) put("confirmationMs", "100 to 60000 ms")
        if (c.openAngle !in 0..180) put("openAngle", "0 to 180°")
        if (c.closedAngle !in 0..180) put("closedAngle", "0 to 180°")
        if (c.openAngle == c.closedAngle) put("closedAngle", "Must differ from the open angle")
        if (c.buzzerMs !in 50..10_000) put("buzzerMs", "50 to 10000 ms")
    }

    val TIER_CHOICES = listOf("ALERT", "ARM", "AUTO_CLOSE")

    fun validate(v: VisionConfig): Map<String, String> = buildMap {
        if (v.minConf !in 0.0..1.0) put("minConf", "0 to 1")
        if (v.framesToConfirm !in 1..5) put("framesToConfirm", "1 to 5")
        if (v.agreementBandPct !in 0.0..100.0) put("agreementBandPct", "0 to 100")
        if (v.staleAfterMs !in 1_000L..60_000L) put("staleAfterMs", "1000 to 60000 ms")
        if (v.armPersistMs !in 5_000L..300_000L) put("armPersistMs", "5000 to 300000 ms")
        listOf("lowBand" to v.lowBand, "moderateBand" to v.moderateBand, "highBand" to v.highBand, "criticalBand" to v.criticalBand)
            .forEach { (k, b) -> if (b !in 0.0..100.0) put(k, "0 to 100") }
        if (!(v.lowBand < v.moderateBand && v.moderateBand < v.highBand && v.highBand < v.criticalBand))
            put("bands", "Bands must ascend: low < moderate < high < critical")
        listOf("LOW", "MODERATE").forEach { if (v.tiers[it] !in TIER_CHOICES) put("tier$it", "Choose a response") }
    }

    /** The node written on save: editable tiers plus the locked ones, which the server requires verbatim. */
    fun normalized(v: VisionConfig) = v.copy(tiers = VisionConfig.LOCKED +
        mapOf("LOW" to (v.tiers["LOW"] ?: "ALERT"), "MODERATE" to (v.tiers["MODERATE"] ?: "ARM")))
}
