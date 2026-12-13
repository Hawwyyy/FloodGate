package com.example.floodgate

import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import org.junit.Assert.*
import org.junit.Test

/** The web dashboard's rules, checked against the contract's constants and exact wording. */
class ConsoleRulesTest {
    private val now = 10_000_000L
    private val uid = "me"
    private fun device(
        status: Status? = Status(gatePosition = Position.OPEN, controlMode = "AUTO", online = true, wifiConnected = true, lastSeen = now - 2_000),
        decision: Decision? = null, vision: VisionObservation? = null, pending: Command? = null, ack: Ack? = null
    ) = DeviceSnapshot(DeviceInfo("floodgate_01", "Front", "Gate"), status = status, decision = decision, vision = vision,
        pending = pending, ack = ack, commandChannelsReady = true,
        bindings = Bindings(device = "dev-uid", cv = "cv-uid", decision = "dec-uid", loaded = true))

    @Test fun onlineNeedsConnectionDeviceFlagsAndFreshHeartbeat() {
        val d = device()
        assertTrue(ConsoleRules.online(d, true, now))
        assertFalse(ConsoleRules.online(d, false, now))
        assertFalse(ConsoleRules.online(device(d.status!!.copy(wifiConnected = false)), true, now))
        assertFalse(ConsoleRules.online(device(d.status!!.copy(online = false)), true, now))
        assertTrue(ConsoleRules.online(device(d.status!!.copy(lastSeen = now - 19_999)), true, now))
        assertFalse(ConsoleRules.online(device(d.status!!.copy(lastSeen = now - 20_000)), true, now))
        assertFalse(ConsoleRules.online(device(status = null), true, now))
    }

    @Test fun pendingIsLiveForThirtySecondsThenExpires() {
        val p = Command("c".repeat(20), Action.CLOSE, now - 29_999, uid)
        assertTrue(ConsoleRules.pendingLive(device(pending = p), now))
        assertFalse(ConsoleRules.pendingExpired(device(pending = p), now))
        val old = p.copy(timestamp = now - 30_000)
        assertTrue(ConsoleRules.pendingExpired(device(pending = old), now))
        val acked = device(pending = old, ack = Ack(old.commandId, Action.CLOSE, "APPLIED", now))
        assertFalse(ConsoleRules.pendingExpired(acked, now))
        assertFalse(ConsoleRules.pendingLive(acked, now))
    }

    @Test fun commandsNeedARoleOnlineChannelsAndNoLivePending() {
        val d = device()
        assertTrue(ConsoleRules.canCommand(d, Role.operator, true, now, false))
        assertTrue(ConsoleRules.canCommand(d, Role.admin, true, now, false))
        assertFalse(ConsoleRules.canCommand(d, Role.viewer, true, now, false))
        assertFalse(ConsoleRules.canCommand(d, null, true, now, false))
        assertFalse(ConsoleRules.canCommand(d, Role.operator, true, now, true))
        assertFalse(ConsoleRules.canCommand(d.copy(commandChannelsReady = false), Role.operator, true, now, false))
        assertFalse(ConsoleRules.canCommand(device(pending = Command("x".repeat(20), Action.OPEN, now - 1_000, uid)), Role.operator, true, now, false))
    }

    @Test fun transactionAbortsOnStaleHeartbeatOldIssueOrFreshUnackedRow() {
        val id = "a".repeat(20)
        fun row(current: Command?, acked: String? = null, lastSeen: Long = now - 1_000, issuedAt: Long = now - 500) =
            ConsoleRules.pendingRow(current, acked, lastSeen, id, Action.OPEN, issuedAt, uid, now)
        assertEquals(Command(id, Action.OPEN, now - 500, uid), row(null))
        assertNull(row(null, lastSeen = now - 20_000))
        assertNull(row(null, issuedAt = now - 4_501))
        val fresh = Command("b".repeat(20), Action.CLOSE, now - 10_000, "other")
        assertNull(row(fresh))
        assertNotNull(row(fresh, acked = fresh.commandId))
        assertNotNull(row(fresh.copy(timestamp = now - 30_000)))
    }

    @Test fun requestedByAndAckLabels() {
        val d = device()
        assertEquals("You", ConsoleRules.requestedBy(uid, d, uid))
        assertEquals("Device", ConsoleRules.requestedBy("dev-uid", d, uid))
        assertEquals("CV service", ConsoleRules.requestedBy("cv-uid", d, uid))
        assertEquals("Decision service", ConsoleRules.requestedBy("dec-uid", d, uid))
        assertEquals("Operator", ConsoleRules.requestedBy("someone", d, uid))
        assertEquals("No command", ConsoleRules.ackLabel(d, now))
        val p = Command("c".repeat(20), Action.CLOSE, now - 1_000, uid)
        assertEquals("Awaiting device", ConsoleRules.ackLabel(device(pending = p), now))
        assertEquals("Timed out · outcome unknown", ConsoleRules.ackLabel(device(pending = p.copy(timestamp = now - 30_000)), now))
        assertEquals("REJECTED · servo jammed",
            ConsoleRules.ackLabel(device(pending = p, ack = Ack(p.commandId, Action.CLOSE, "REJECTED", now, "servo jammed")), now))
    }

    @Test fun bannerPriorityFirstMatchWins() {
        val wet = device().status!!.copy(waterDetected = true)
        assertEquals("Device offline — heartbeat older than 20 seconds. No remote action.",
            ConsoleRules.banner(device(wet.copy(lastSeen = now - 25_000), decision = Decision(DecisionState.CLOSED)), true, now)!!.text)
        val fault = ConsoleRules.banner(device(wet.copy(sensorFault = true), decision = Decision(DecisionState.CLOSED, Severity.HIGH)), true, now)!!
        assertEquals("Probe faulted. Vision can alert only; close the gate manually if needed.", fault.text)
        assertEquals(Tone.WARN, fault.tone)
        val p = Command("c".repeat(20), Action.CLOSE, now - 1_000, uid)
        assertEquals("Device reported FAILED for the last command. Check the gate position.",
            ConsoleRules.banner(device(pending = p, ack = Ack(p.commandId, Action.CLOSE, "FAILED", now)), true, now)!!.text)
        assertEquals("Command expired after 30 seconds without an acknowledgement. Check the gate position.",
            ConsoleRules.banner(device(pending = p.copy(timestamp = now - 31_000)), true, now)!!.text)
        assertEquals("Closing: automatic close in progress — severity HIGH.",
            ConsoleRules.banner(device(decision = Decision(DecisionState.CLOSE_ISSUED, Severity.HIGH)), true, now)!!.text)
        assertTrue(ConsoleRules.banner(device(decision = Decision(DecisionState.CLOSED, Severity.CRITICAL)), true, now)!!.text
            .startsWith("Closed: closed automatically at severity CRITICAL."))
        assertEquals("Water detected. The automatic close is suspended because the gate is in MANUAL mode. Re-arm AUTO to let the system close the gate.",
            ConsoleRules.banner(device(wet.copy(controlMode = "MANUAL")), true, now)!!.text)
        assertEquals("Water confirmed. The decision service is closing the gate.", ConsoleRules.banner(device(wet), true, now)!!.text)
        assertEquals("Water detected — confirming within the 5 second window.",
            ConsoleRules.banner(device(device().status!!.copy(confirmingSince = now - 1_000)), true, now)!!.text)
        val sighting = VisionObservation("cam", Severity.MODERATE, 40.0, 0.9, 3, now - 1_000)
        assertEquals("Unconfirmed vision sighting — the probe is dry. Vision alone never closes the gate.",
            ConsoleRules.banner(device(vision = sighting), true, now)!!.text)
        assertNull(ConsoleRules.banner(device(vision = sighting.copy(observedAt = now - 11_000)), true, now))
        assertNull(ConsoleRules.banner(device(), true, now))
    }

    @Test fun explanationFollowsTheSameOrder() {
        assertEquals("The device is offline", ConsoleRules.explanation(device(), false, now).situation)
        assertEquals("All clear", ConsoleRules.explanation(device(), true, now).situation)
        assertEquals("All clear, manual control",
            ConsoleRules.explanation(device(device().status!!.copy(controlMode = "MANUAL")), true, now).situation)
        val override = ConsoleRules.explanation(device(device().status!!.copy(waterDetected = true),
            decision = Decision(DecisionState.MANUAL_OVERRIDE)), true, now)
        assertEquals("The gate is in manual control, so the automatic close is suspended while water is still detected.", override.effect)
        assertEquals("Press OPEN, then AUTO, to clear the incident.",
            ConsoleRules.explanation(device(decision = Decision(DecisionState.RECOVERING)), true, now).next)
    }

    @Test fun agreementAndDeviceHints() {
        val v = VisionObservation("cam", Severity.HIGH, 70.0, 0.9, 3, now - 1_000)
        val wet = device().status!!.copy(waterDetected = true)
        assertEquals("No vision", ConsoleRules.agreement(device(), now))
        assertEquals("Stale", ConsoleRules.agreement(device(vision = v.copy(observedAt = now - 10_001)), now))
        assertEquals("Agree", ConsoleRules.agreement(device(wet, vision = v), now))
        assertEquals("Disagree", ConsoleRules.agreement(device(wet, vision = v.copy(severity = Severity.NONE)), now))
        assertEquals("Vision only", ConsoleRules.agreement(device(vision = v), now))
        assertEquals("Both clear", ConsoleRules.agreement(device(vision = v.copy(severity = Severity.NONE)), now))
        assertEquals("Probe faulted. Automatic close is inhibited.", ConsoleRules.deviceHint(device(wet.copy(sensorFault = true)), true, now))
        assertEquals("Water detected. The decision service is acting.", ConsoleRules.deviceHint(device(wet), true, now))
        assertNull(ConsoleRules.deviceHint(device(), true, now))
    }

    @Test fun eventsGroupByIncidentAndClassifyBySource() {
        val events = listOf(Log("1", "VISION_SEVERITY", "", 3, "floodgate_01", "inc1"), Log("2", "MANUAL_OPEN", "", 2, "floodgate_01"),
            Log("3", "INCIDENT_OPENED", "", 1, "floodgate_01", "inc1"))
        assertEquals(EventSource.VISION, ConsoleRules.source("VISION_SEVERITY"))
        assertEquals(EventSource.DECISION, ConsoleRules.source("SENSOR_VISION_DISAGREE"))
        assertEquals(EventSource.OPERATOR, ConsoleRules.source("MODE_CHANGED"))
        assertEquals(EventSource.DEVICE, ConsoleRules.source("HEARTBEAT"))
        val groups = ConsoleRules.groupEvents(events)
        assertEquals(listOf("inc1", ConsoleRules.DEVICE_EVENTS), groups.map { it.first })
        assertEquals(listOf("1", "3"), groups[0].second.map { it.key })
    }

    @Test fun settingsValidationMatchesServerRanges() {
        assertTrue(ConfigRules.validate(Config()).isEmpty())
        assertTrue("closedAngle" in ConfigRules.validate(Config(openAngle = 90, closedAngle = 90)))
        assertTrue("confirmationMs" in ConfigRules.validate(Config(confirmationMs = 99)))
        assertTrue(ConfigRules.validate(VisionConfig()).isEmpty())
        assertTrue("bands" in ConfigRules.validate(VisionConfig(moderateBand = 5.0)))
        assertTrue("armPersistMs" in ConfigRules.validate(VisionConfig(armPersistMs = 4_999)))
        val saved = ConfigRules.normalized(VisionConfig(tiers = mapOf("LOW" to "AUTO_CLOSE", "HIGH" to "ALERT")))
        assertEquals("AUTO_CLOSE", saved.tiers["HIGH"])
        assertEquals("NONE", saved.tiers["NONE"])
        assertEquals("AUTO_CLOSE", saved.tiers["LOW"])
    }

    @Test fun parserTreatsMissingFieldsAsUnknown() {
        val status = ContractParser.status(mapOf("gatePosition" to "SIDEWAYS", "online" to true, "lastSeen" to 5.0))!!
        assertEquals(Position.UNKNOWN, status.gatePosition)
        assertEquals(5L, status.lastSeen)
        assertNull(status.waterLevelPercent)
        assertNull(ContractParser.command(mapOf("action" to "OPEN")))
        val devices = ContractParser.deviceIndex(mapOf("floodgate_02" to mapOf("name" to "B"), "floodgate_01" to mapOf("location" to "L")))
        assertEquals(listOf("floodgate_01", "floodgate_02"), devices.map { it.id })
        assertEquals(mapOf("commandId" to "x", "action" to "AUTO", "timestamp" to 1L, "issuedBy" to "u"),
            ContractParser.write(Command("x", Action.AUTO, 1L, "u")))
    }
}
