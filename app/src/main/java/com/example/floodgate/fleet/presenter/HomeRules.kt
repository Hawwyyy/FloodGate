package com.example.floodgate.fleet.presenter

import com.example.floodgate.fleet.model.*

/** "Am I safe right now?" in one word. Ordered from calm to urgent; OFFLINE means we can't tell. */
enum class Risk(val label: String, val tone: Tone) {
    SAFE("Safe", Tone.OK),
    WATCH("Watch", Tone.INFO),
    WARNING("Warning", Tone.WARN),
    CRITICAL("Critical", Tone.DANGER),
    OFFLINE("Offline", Tone.NEUTRAL)
}

enum class Trend(val label: String) { RISING("Rising"), FALLING("Falling"), STEADY("Steady"), UNKNOWN("No trend yet") }

/**
 * The water level as the device reports it, and how far the probe reading has come towards the alarm line
 * (raw reading ÷ configured threshold, both in the probe's own units, so no conversion is assumed).
 */
data class Level(val percent: Double?, val toAlarm: Float?) {
    val aboveAlarm get() = toAlarm != null && toAlarm >= 1f
}

/**
 * Time left before the gate closes by itself. [remainingMs] and [totalMs] are null while it is already closing,
 * since the contract has no duration for the movement itself.
 */
data class CloseCountdown(val phase: Phase, val remainingMs: Long?, val totalMs: Long?) {
    enum class Phase {
        /** The probe is wet and the firmware is confirming it (AUTO mode): it closes when the window ends. */
        CONFIRMING,
        /** The camera armed an auto-close: it closes if the water persists for armPersistMs. */
        ARMED,
        /** A close was issued or the gate is moving. */
        CLOSING
    }
    /** Share of the wait still left, 1 → 0. */
    val left: Float? get() = if (remainingMs != null && totalMs != null && totalMs > 0) (remainingMs.toFloat() / totalMs).coerceIn(0f, 1f) else null
    /** Whole seconds, rounded up so it never shows 0 while time is left. */
    val seconds: Long? get() = remainingMs?.let { (it + 999) / 1000 }
}

/**
 * Home's summary rules. Android-only (the web console has no Home), built on ConsoleRules so the two
 * clients still agree on every underlying state. Pure, so they're unit tested.
 */
object HomeRules {
    const val ADC_MAX = 4095f
    /** A change smaller than 2% of the probe's range reads as steady (sensor noise). */
    private const val TREND_MIN_DELTA = ADC_MAX * 0.02f
    /** The trend compares now with the reading closest to this long ago. */
    const val TREND_WINDOW_MS = 10 * 60_000L
    /** "Watch" once the water reaches this share of the alarm line. */
    private const val NEAR_ALARM = 0.8f

    private val CRITICAL_STATES = setOf(DecisionState.CONFIRMED, DecisionState.CLOSE_ISSUED, DecisionState.CLOSING, DecisionState.CLOSED)
    private val WARNING_STATES = setOf(DecisionState.ARMED, DecisionState.ALERT, DecisionState.MANUAL_OVERRIDE)
    private val WATCH_STATES = setOf(DecisionState.RECOVERING, DecisionState.RESET)

    fun risk(d: DeviceSnapshot, alerts: List<Alert>, connected: Boolean, now: Long): Risk {
        if (!ConsoleRules.online(d, connected, now)) return Risk.OFFLINE
        val s = d.status!!
        val state = d.decision?.state
        val alertTones = alerts.filter { it.active }.map { it.severity.toneOf() }
        return when {
            state in CRITICAL_STATES || s.waterDetected || Tone.DANGER in alertTones -> Risk.CRITICAL
            state in WARNING_STATES || s.sensorFault || s.confirmingSince > 0 || alertTones.isNotEmpty() ||
                (d.ack != null && d.ack.result != "APPLIED") || ConsoleRules.pendingExpired(d, now) -> Risk.WARNING
            state in WATCH_STATES || visionSighting(d, now) || nearAlarm(d) -> Risk.WATCH
            else -> Risk.SAFE
        }
    }

    private fun Severity?.toneOf() = when (this) {
        Severity.HIGH, Severity.CRITICAL, Severity.UNGRADED -> Tone.DANGER
        else -> Tone.WARN
    }

    private fun visionSighting(d: DeviceSnapshot, now: Long) =
        !ConsoleRules.visionStale(d.vision, now) && d.vision?.severity != null && d.vision.severity != Severity.NONE

    private fun nearAlarm(d: DeviceSnapshot): Boolean {
        val raw = (d.latest?.raw ?: d.status?.waterLevelRaw) ?: return false
        val threshold = d.config?.thresholdRaw ?: return false
        return threshold > 0 && raw >= threshold * NEAR_ALARM
    }

    fun level(d: DeviceSnapshot): Level {
        val raw = d.latest?.raw ?: d.status?.waterLevelRaw
        val threshold = d.config?.thresholdRaw?.takeIf { it > 0 }
        return Level(percent = d.latest?.percentage ?: d.status?.waterLevelPercent,
            toAlarm = if (raw == null || threshold == null) null else raw.toFloat() / threshold)
    }

    /** Latest reading against the one closest to [TREND_WINDOW_MS] earlier. Needs two readings at least a minute apart. */
    fun trend(history: List<Reading>): Trend {
        val readings = history.filter { it.raw != null && it.timestamp > 0 }.sortedBy { it.timestamp }
        val last = readings.lastOrNull() ?: return Trend.UNKNOWN
        val target = last.timestamp - TREND_WINDOW_MS
        val before = readings.filter { it.timestamp <= last.timestamp - 60_000L }.minByOrNull { kotlin.math.abs(it.timestamp - target) }
            ?: return Trend.UNKNOWN
        val delta = last.raw!! - before.raw!!
        return when {
            delta >= TREND_MIN_DELTA -> Trend.RISING
            delta <= -TREND_MIN_DELTA -> Trend.FALLING
            else -> Trend.STEADY
        }
    }

    /**
     * The one command Home offers as its main button: the next step the console's explanation names,
     * otherwise the opposite of where the gate is. The other two stay in the overflow menu.
     * Null while the system itself is closing the gate, or holding it shut against water: no button should invite
     * anyone to undo that (the overflow menu still has every command).
     */
    fun primaryAction(d: DeviceSnapshot): Action? {
        val s = d.status
        return when (d.decision?.state) {
            DecisionState.CLOSE_ISSUED, DecisionState.CLOSING, DecisionState.CLOSED -> null
            DecisionState.RECOVERING -> Action.OPEN
            DecisionState.RESET -> Action.AUTO
            else -> when {
                s?.manual == true && (s.waterDetected || d.decision?.state == DecisionState.MANUAL_OVERRIDE) -> Action.AUTO
                s?.gatePosition == Position.CLOSED -> Action.OPEN
                else -> Action.CLOSE
            }
        }
    }

    /**
     * The countdown to an automatic close, or null when none is under way. Needs a live device: an offline one
     * can't be trusted to still be counting. Manual mode suspends the probe's automatic close, so no countdown then.
     */
    fun closeCountdown(d: DeviceSnapshot, connected: Boolean, now: Long): CloseCountdown? {
        if (!ConsoleRules.online(d, connected, now)) return null
        val s = d.status ?: return null
        val decision = d.decision
        if (decision?.state == DecisionState.CLOSE_ISSUED || decision?.state == DecisionState.CLOSING)
            return CloseCountdown(CloseCountdown.Phase.CLOSING, null, null)
        if (s.gatePosition == Position.CLOSED) return null
        if (s.confirmingSince > 0 && !s.manual) {
            val total = d.config?.confirmationMs ?: 5_000L
            return CloseCountdown(CloseCountdown.Phase.CONFIRMING, (s.confirmingSince + total - now).coerceIn(0, total), total)
        }
        if (decision?.state == DecisionState.ARMED && decision.timestamp > 0 && d.visionConfig?.autoCloseEnabled != false) {
            val total = d.visionConfig?.armPersistMs ?: 30_000L
            return CloseCountdown(CloseCountdown.Phase.ARMED, (decision.timestamp + total - now).coerceIn(0, total), total)
        }
        return null
    }

    /** When this floodgate last told us anything: its heartbeat or its latest reading. 0 if never. */
    fun lastHeard(d: DeviceSnapshot) = maxOf(d.status?.lastSeen ?: 0L, d.latest?.timestamp ?: 0L)
}
