package com.example.floodgate

import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.CloseCountdown
import com.example.floodgate.fleet.presenter.HomeRules
import com.example.floodgate.fleet.presenter.Risk
import com.example.floodgate.fleet.presenter.Trend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRulesTest {
    private val now = 1_700_000_000_000L
    private fun device(raw: Int = 900, status: Status.() -> Status = { this }, decision: Decision? = null) = DeviceSnapshot(
        info = DeviceInfo("g1", "Front gate"),
        status = Status(Position.OPEN, "AUTO", online = true, wifiConnected = true, lastSeen = now, waterLevelRaw = raw).status(),
        latest = Reading(raw, raw / 40.95, now), config = Config(thresholdRaw = 2000), decision = decision)

    private fun risk(d: DeviceSnapshot, alerts: List<Alert> = emptyList(), connected: Boolean = true) = HomeRules.risk(d, alerts, connected, now)

    @Test fun dryProbeFarFromTheLineIsSafe() = assertEquals(Risk.SAFE, risk(device()))

    @Test fun nearTheAlarmLineIsWatch() = assertEquals(Risk.WATCH, risk(device(raw = 1700)))

    @Test fun confirmingOrArmedIsWarning() {
        assertEquals(Risk.WARNING, risk(device(status = { copy(confirmingSince = now - 1000) })))
        assertEquals(Risk.WARNING, risk(device(decision = Decision(DecisionState.ARMED, Severity.MODERATE, "i"))))
    }

    @Test fun waterOrAutomaticCloseIsCritical() {
        assertEquals(Risk.CRITICAL, risk(device(status = { copy(waterDetected = true) })))
        assertEquals(Risk.CRITICAL, risk(device(decision = Decision(DecisionState.CLOSED, Severity.HIGH, "i"))))
    }

    @Test fun alertSeverityDecidesBetweenWarningAndCritical() {
        val a = Alert("i", "g1", Severity.MODERATE, "Rising", "ACTIVE", null, now)
        assertEquals(Risk.WARNING, risk(device(), listOf(a)))
        assertEquals(Risk.CRITICAL, risk(device(), listOf(a.copy(severity = Severity.HIGH))))
        assertEquals(Risk.SAFE, risk(device(), listOf(a.copy(state = "CLOSED"))))
    }

    @Test fun staleHeartbeatOrNoConnectionIsOffline() {
        assertEquals(Risk.OFFLINE, risk(device(status = { copy(lastSeen = now - 25_000) })))
        assertEquals(Risk.OFFLINE, risk(device(), connected = false))
    }

    @Test fun trendComparesWithTenMinutesAgo() {
        fun r(raw: Int, minutesAgo: Int) = Reading(raw, null, now - minutesAgo * 60_000L)
        assertEquals(Trend.RISING, HomeRules.trend(listOf(r(800, 12), r(1000, 10), r(1300, 0))))
        assertEquals(Trend.FALLING, HomeRules.trend(listOf(r(1300, 10), r(900, 0))))
        assertEquals(Trend.STEADY, HomeRules.trend(listOf(r(1000, 10), r(1040, 0))))
        // Readings seconds apart can't show a trend yet.
        assertEquals(Trend.UNKNOWN, HomeRules.trend(listOf(Reading(1000, null, now - 2000), Reading(1500, null, now))))
        assertEquals(Trend.UNKNOWN, HomeRules.trend(emptyList()))
    }

    @Test fun levelMeasuresTheWayToTheAlarmLine() {
        assertTrue(HomeRules.level(device(raw = 2100)).aboveAlarm)
        assertEquals(0.45f, HomeRules.level(device(raw = 900)).toAlarm!!, 0.0001f)
    }

    @Test fun primaryActionIsTheNextStep() {
        assertEquals(Action.CLOSE, HomeRules.primaryAction(device()))
        assertEquals(Action.OPEN, HomeRules.primaryAction(device(status = { copy(gatePosition = Position.CLOSED, controlMode = "MANUAL") })))
        assertEquals(Action.AUTO, HomeRules.primaryAction(device(status = { copy(controlMode = "MANUAL", waterDetected = true) })))
        assertEquals(Action.OPEN, HomeRules.primaryAction(device(decision = Decision(DecisionState.RECOVERING))))
        assertEquals(Action.AUTO, HomeRules.primaryAction(device(decision = Decision(DecisionState.RESET))))
        assertNull(HomeRules.primaryAction(device(decision = Decision(DecisionState.CLOSING, Severity.HIGH, "i"))))
    }

    private fun countdown(d: DeviceSnapshot, connected: Boolean = true) = HomeRules.closeCountdown(d, connected, now)

    @Test fun probeConfirmationCountsDownToTheClose() {
        // 1.2 s into a 5 s window: 3.8 s left, shown as 4.
        val c = countdown(device(status = { copy(confirmingSince = now - 1_200) }))!!
        assertEquals(CloseCountdown.Phase.CONFIRMING, c.phase)
        assertEquals(3_800L, c.remainingMs)
        assertEquals(4L, c.seconds)
        assertEquals(0.76f, c.left!!, 0.001f)
        // Past the window it stays at zero ("any moment"), never negative.
        assertEquals(0L, countdown(device(status = { copy(confirmingSince = now - 9_000) }))!!.seconds)
    }

    @Test fun armedCountsDownArmPersistUnlessAutoCloseIsOff() {
        val armed = device(decision = Decision(DecisionState.ARMED, Severity.MODERATE, "i", timestamp = now - 10_000))
            .copy(visionConfig = VisionConfig(armPersistMs = 30_000))
        val c = countdown(armed)!!
        assertEquals(CloseCountdown.Phase.ARMED, c.phase)
        assertEquals(20L, c.seconds)
        assertNull(countdown(armed.copy(visionConfig = VisionConfig(autoCloseEnabled = false))))
    }

    @Test fun closingHasNoNumberAndManualOrOfflineHasNoCountdown() {
        val closing = countdown(device(decision = Decision(DecisionState.CLOSING, Severity.HIGH, "i", timestamp = now)))!!
        assertEquals(CloseCountdown.Phase.CLOSING, closing.phase)
        assertNull(closing.seconds)
        assertNull(countdown(device(status = { copy(confirmingSince = now - 1_000, controlMode = "MANUAL") })))
        assertNull(countdown(device(status = { copy(confirmingSince = now - 1_000) }), connected = false))
        assertNull(countdown(device(status = { copy(confirmingSince = now - 1_000, gatePosition = Position.CLOSED) })))
        assertNull(countdown(device()))
    }
}
