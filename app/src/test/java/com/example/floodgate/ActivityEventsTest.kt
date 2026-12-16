package com.example.floodgate

import com.example.floodgate.activity.ActivityEvents
import com.example.floodgate.activity.ActivitySeverity
import com.example.floodgate.activity.ActivityType
import com.example.floodgate.activity.DeviceWatch
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.ConsoleRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ActivityEventsTest {
    private val now = 1_700_000_000_000L

    private fun device(raw: Int? = 900, position: Position = Position.OPEN, lastSeen: Long = now, fault: Boolean = false, ack: Ack? = null) =
        DeviceSnapshot(DeviceInfo("floodgate_01", "Front gate"),
            status = Status(position, "AUTO", waterLevelRaw = raw, lastSeen = lastSeen, sensorFault = fault, online = true, wifiConnected = true),
            config = Config(thresholdRaw = 2000, hysteresisRaw = 200), ack = ack)

    private fun watch(dev: DeviceSnapshot, prev: DeviceWatch? = null, connected: Boolean = true) =
        ActivityEvents.derive(dev, prev, now, connected)

    @Test fun alertSeverityMapsToThreeLevels() {
        assertEquals(ActivitySeverity.CRITICAL, ActivityEvents.severity(Severity.HIGH))
        assertEquals(ActivitySeverity.CRITICAL, ActivityEvents.severity(Severity.UNGRADED))
        assertEquals(ActivitySeverity.WARNING, ActivityEvents.severity(Severity.MODERATE))
        assertEquals(ActivitySeverity.INFO, ActivityEvents.severity(null))
    }

    @Test fun alertIdsSeparateEscalationAndClosing() {
        val a = Alert("inc_1", "floodgate_01", Severity.MODERATE, "Water", "ACTIVE", null, now)
        assertEquals("alert:inc_1:MODERATE", ActivityEvents.fromAlert(a).id)
        assertEquals("alert:inc_1:HIGH", ActivityEvents.fromAlert(a.copy(severity = Severity.HIGH)).id)
        val closed = ActivityEvents.fromAlert(a.copy(state = "CLOSED"))
        assertEquals("alert:inc_1:closed", closed.id)
        assertEquals(ActivitySeverity.INFO, closed.severity)
    }

    @Test fun serverEventsKeepTheirTypeAndUnknownTypesAreReadable() {
        val opened = ActivityEvents.fromLog(Log("k1", "INCIDENT_OPENED", "", now, "floodgate_01", "inc_1"))
        assertEquals("event:k1", opened.id)
        assertEquals(ActivitySeverity.CRITICAL, opened.severity)
        assertEquals("Flood incident opened", opened.message)
        val odd = ActivityEvents.fromLog(Log("k2", "PUMP_FAULT", "x", now, ""))
        assertEquals("Pump fault", odd.title)
        assertEquals(ActivitySeverity.WARNING, odd.severity)
        assertNull(odd.deviceId)
    }

    @Test fun firstSightingRecordsWithoutEvents() {
        val (events, next) = watch(device())
        assertTrue(events.isEmpty())
        assertEquals(false, next.waterHigh)
        assertEquals("OPEN", next.position)
        assertEquals(true, next.online)
    }

    @Test fun waterCrossingUsesHysteresis() {
        val (_, low) = watch(device(raw = 900))
        val (up, high) = watch(device(raw = 2000, lastSeen = now + 1), low)
        assertEquals(listOf(ActivityType.WATER_HIGH), up.map { it.type })
        assertEquals(ActivitySeverity.WARNING, up.single().severity)
        // Inside the hysteresis band: still high, no event.
        val (still, _) = watch(device(raw = 1850, lastSeen = now + 2), high)
        assertTrue(still.isEmpty())
        val (down, _) = watch(device(raw = 1700, lastSeen = now + 3), high)
        assertEquals(listOf(ActivityType.WATER_NORMAL), down.map { it.type })
    }

    @Test fun gateMovesAreReported() {
        val (_, open) = watch(device())
        val (events, _) = watch(device(position = Position.CLOSED), open)
        assertEquals(ActivityType.GATE_CLOSED, events.single().type)
        // UNKNOWN is not a move.
        val (none, _) = watch(device(position = Position.UNKNOWN), open)
        assertTrue(none.isEmpty())
    }

    @Test fun offlineOnlyWhenThePhoneIsConnected() {
        val (_, online) = watch(device())
        val stale = device(lastSeen = now - ConsoleRules.HEARTBEAT_FRESH_MS - 1)
        assertTrue(watch(stale, online, connected = false).first.isEmpty())
        val (events, offline) = watch(stale, online)
        assertEquals(ActivityType.DEVICE_OFFLINE, events.single().type)
        assertEquals(ActivitySeverity.WARNING, events.single().severity)
        assertEquals(ActivityType.DEVICE_ONLINE, watch(device(), offline).first.single().type)
    }

    @Test fun sensorFaultAndAcknowledgements() {
        val (_, ok) = watch(device())
        assertEquals(ActivityType.SENSOR_FAULT, watch(device(fault = true), ok).first.single().type)
        val applied = watch(device(ack = Ack("cmd1", Action.CLOSE, "APPLIED", now)), ok).first.single()
        assertEquals("ack:cmd1", applied.id)
        assertEquals("CLOSE applied", applied.title)
        val (rejected, seen) = watch(device(ack = Ack("cmd2", Action.OPEN, "REJECTED", now, "Heartbeat expired")), ok)
        assertEquals(ActivitySeverity.WARNING, rejected.single().severity)
        assertEquals("Heartbeat expired", rejected.single().message)
        // The same acknowledgement is never reported twice.
        assertTrue(watch(device(ack = Ack("cmd2", Action.OPEN, "REJECTED", now)), seen).first.isEmpty())
    }

    @Test fun pushMapsToTheSameRowAsTheSyncedCopy() {
        val alert = Alert("inc_9", "floodgate_01", Severity.HIGH, "Water", "ACTIVE", null, now)
        val pushed = ActivityEvents.fromPush(mapOf("kind" to "alert", "incidentId" to "inc_9", "deviceId" to "floodgate_01",
            "severity" to "HIGH", "state" to "ACTIVE", "message" to "Water", "channel" to "", "timestamp" to "$now"))
        assertEquals(ActivityEvents.fromAlert(alert), pushed)
        val event = ActivityEvents.fromPush(mapOf("kind" to "event", "key" to "k1", "type" to "MANUAL_CLOSE", "deviceId" to "floodgate_01",
            "incidentId" to "", "message" to "closed", "timestamp" to "$now"))!!
        assertEquals("event:k1", event.id)
        assertNull(event.incidentId)
        assertNull(ActivityEvents.fromPush(mapOf("kind" to "event")))
    }

    @Test fun sectionsSplitByCalendarDay() {
        val utc = TimeZone.getTimeZone("UTC")
        val noon = 1_700_049_600_000L // 2023-11-15 12:00 UTC
        val rows = listOf(noon - 1_000, noon - 13 * 3_600_000L, noon - 3 * 86_400_000L).mapIndexed { i, t ->
            ActivityEvents.fromLog(Log("k$i", "MODE_CHANGED", "", t, "floodgate_01"))
        }
        val sections = ActivityEvents.sections(rows, noon, utc)
        assertEquals(listOf(ActivityEvents.Section.TODAY, ActivityEvents.Section.YESTERDAY, ActivityEvents.Section.EARLIER),
            sections.map { it.first })
    }

    @Test fun oneIncidentSharesOneNotification() {
        val alert = ActivityEvents.fromAlert(Alert("inc_1", "floodgate_01", Severity.HIGH, "", "ACTIVE", null, now))
        val opened = ActivityEvents.fromLog(Log("k", "INCIDENT_OPENED", "", now, "floodgate_01", "inc_1"))
        assertEquals(ActivityEvents.notificationKey(alert), ActivityEvents.notificationKey(opened))
        val offline = ActivityEvents.fromLog(Log("k2", "MODE_CHANGED", "", now, "floodgate_01"))
        assertEquals("floodgate_01:MODE_CHANGED", ActivityEvents.notificationKey(offline))
    }

    @Test fun goingCriticalIsLoggedEvenWithoutAServerAlert() {
        val calm = device()
        val (_, seen) = watch(calm, DeviceWatch("floodgate_01"))
        assertEquals("SAFE", seen.risk)
        // The probe flags water while the raw reading is still under the threshold: Home says Critical.
        val wet = calm.copy(status = calm.status!!.copy(waterDetected = true))
        val (rows, next) = watch(wet, seen)
        val row = rows.single { it.type == ActivityType.RISK_CRITICAL }
        assertEquals(ActivitySeverity.CRITICAL, row.severity)
        assertEquals("Front gate is critical", row.title)
        assertEquals("The water sensor detects water.", row.message)
        // Staying critical adds nothing; clearing adds one info row.
        assertTrue(watch(wet, next).first.none { it.type == ActivityType.RISK_CRITICAL })
        assertEquals(ActivitySeverity.INFO, watch(calm, next).first.single { it.type == ActivityType.RISK_CLEARED }.severity)
    }

    @Test fun automaticCloseIsCriticalAndOfflineKeepsTheLastRisk() {
        val closing = device().copy(decision = Decision(DecisionState.CLOSING, Severity.HIGH, "inc_3", timestamp = now))
        val row = watch(closing, DeviceWatch("floodgate_01", risk = "WARNING")).first.single { it.type == ActivityType.RISK_CRITICAL }
        assertEquals("An automatic close is in progress.", row.message)
        assertEquals("inc_3", row.incidentId)
        // A watch saved before risk was tracked still reports a flood already under way.
        assertTrue(watch(closing, DeviceWatch("floodgate_01")).first.any { it.type == ActivityType.RISK_CRITICAL })
        // When the server already sent a flood alert for it, that row is enough.
        val alert = Alert("inc_3", "floodgate_01", Severity.HIGH, "Confirmed", "ACTIVE", null, now)
        assertTrue(ActivityEvents.derive(closing, DeviceWatch("floodgate_01", risk = "WARNING"), now, true, listOf(alert)).first
            .none { it.type == ActivityType.RISK_CRITICAL })
        // The phone going offline is not "no longer critical".
        val (rows, next) = watch(closing, DeviceWatch("floodgate_01", risk = "CRITICAL"), connected = false)
        assertTrue(rows.none { it.type == ActivityType.RISK_CLEARED })
        assertEquals("CRITICAL", next.risk)
    }
}
