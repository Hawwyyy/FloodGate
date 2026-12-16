package com.example.floodgate.activity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** How loud an activity item is: the feed's chip and filter, and the notification channel. */
enum class ActivitySeverity { INFO, WARNING, CRITICAL }

/**
 * One row of the Activity feed, stored on the phone so the feed works offline.
 *
 * Rows come from three places, and the [id] scheme keeps them from duplicating each other:
 * - the server's `alerts/{incidentId}` (`alert:{incidentId}:{severity}`, `alert:{incidentId}:closed`);
 * - the server's `events/{key}` (`event:{key}`);
 * - changes the app sees in each floodgate's live state (water threshold, gate position, heartbeat,
 *   sensor fault, command acknowledgement), which the backend does not log as events.
 * A push message carries the same ids, so a pushed alert and its later sync are one row.
 */
@Entity(tableName = "activity_events", indices = [Index("timestamp")])
data class ActivityEvent(
    @PrimaryKey val id: String,
    /** The server's event type (e.g. INCIDENT_OPENED) or one of [ActivityType]. */
    val type: String,
    val title: String,
    val message: String,
    val severity: ActivitySeverity,
    val timestamp: Long,
    val isRead: Boolean = false,
    /** The floodgate this is about (a deviceIndex id). Its water sensor and camera belong to it. */
    val deviceId: String? = null,
    val incidentId: String? = null,
    /** Swiped away: hidden from the feed, but kept so the next sync can't bring it back. */
    val dismissed: Boolean = false,
    /** The notifier has handled it (posted, or skipped on purpose). Nothing is ever posted twice. */
    val notified: Boolean = false
)

/** What the app last saw for one floodgate, so changes can be turned into events, also across restarts. */
@Entity(tableName = "device_watch")
data class DeviceWatch(
    @PrimaryKey val deviceId: String,
    val position: String? = null,
    val waterHigh: Boolean? = null,
    val online: Boolean? = null,
    val sensorFault: Boolean? = null,
    val lastAckId: String? = null,
    /** Home's risk word (Risk.name) when last seen online; null before it was tracked. */
    val risk: String? = null
)

/** Event types the app derives itself. Server types (INCIDENT_OPENED, MANUAL_CLOSE, …) are kept as sent. */
object ActivityType {
    const val ALERT = "ALERT"
    const val ALERT_CLOSED = "ALERT_CLOSED"
    const val WATER_HIGH = "WATER_HIGH"
    const val WATER_NORMAL = "WATER_NORMAL"
    const val GATE_OPENED = "GATE_OPENED"
    const val GATE_CLOSED = "GATE_CLOSED"
    const val DEVICE_OFFLINE = "DEVICE_OFFLINE"
    const val DEVICE_ONLINE = "DEVICE_ONLINE"
    const val SENSOR_FAULT = "SENSOR_FAULT"
    const val SENSOR_OK = "SENSOR_OK"
    const val COMMAND_APPLIED = "COMMAND_APPLIED"
    const val COMMAND_REJECTED = "COMMAND_REJECTED"
    const val RISK_CRITICAL = "RISK_CRITICAL"
    const val RISK_CLEARED = "RISK_CLEARED"
}
