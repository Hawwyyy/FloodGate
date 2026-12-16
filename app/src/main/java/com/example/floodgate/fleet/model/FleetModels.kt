package com.example.floodgate.fleet.model

/**
 * Typed view of the live backend contract (devices/{id}/…, alerts, events, userRoles, deviceOwners).
 * Field names match the database exactly. Anything a writer may omit is nullable, and the UI shows
 * it as Unknown instead of guessing. The app writes only commands/pending, config, visionConfig,
 * deviceIndex, deviceOwners, deviceBindings and deviceRequests (approval) and userRoles; every other node
 * belongs to the device, decision or vision identities.
 */
/** Two people only: the Home Owner ("admin") has full authority; a User ("viewer") reads. Legacy "operator" parses as viewer. */
enum class Role(val label: String) { admin("Home Owner"), viewer("User") }

/** deviceRequests/{deviceId}: a device's first-boot request to be approved by the Home Owner. */
data class DeviceRequest(val deviceId: String, val uid: String, val email: String, val requestedAt: Long)

/** Outcome of "Add device to account". */
sealed interface LinkResult {
    object Linked : LinkResult
    object InvalidId : LinkResult
    object NotFound : LinkResult
    object Taken : LinkResult
    data class Failed(val error: FleetError) : LinkResult
}

/** Outcome of adding a User account. */
sealed interface AddUserResult {
    data class Added(val uid: String) : AddUserResult
    object EmailInUse : AddUserResult
    object WeakPassword : AddUserResult
    object InvalidEmail : AddUserResult
    data class Failed(val error: FleetError) : AddUserResult
}

enum class Action { OPEN, CLOSE, AUTO }

enum class Position { OPEN, CLOSED, UNKNOWN }

enum class Severity { NONE, LOW, MODERATE, HIGH, CRITICAL, UNGRADED }

enum class DecisionState {
    CLEAR, DETECTED, CONFIRMED, ARMED, CLOSE_ISSUED, CLOSING,
    CLOSED, RECOVERING, RESET, MANUAL_OVERRIDE, ALERT
}

enum class AckResult { APPLIED, REJECTED, FAILED }

/** deviceIndex/{deviceId} */
data class DeviceInfo(val id: String, val name: String? = null, val location: String? = null)

/** devices/{id}/status, written by the ESP32. */
data class Status(
    val gatePosition: Position = Position.UNKNOWN,
    /** "AUTO" or "MANUAL". */
    val controlMode: String? = null,
    val waterDetected: Boolean = false,
    val waterLevelRaw: Int? = null,
    val waterLevelPercent: Double? = null,
    val confirmingSince: Long = 0L,
    val sensorFault: Boolean = false,
    val wifiConnected: Boolean = false,
    val online: Boolean = false,
    val lastSeen: Long = 0L,
    val lastCommandId: String? = null
) {
    val manual get() = controlMode == "MANUAL"
}

/** devices/{id}/telemetry/latest and each telemetry/history row. */
data class Reading(val raw: Int? = null, val percentage: Double? = null, val timestamp: Long = 0L)

/** devices/{id}/commands/pending */
data class Command(val commandId: String, val action: Action, val timestamp: Long, val issuedBy: String)

/** devices/{id}/commands/acknowledgements/{commandId} */
data class Ack(val commandId: String, val action: Action?, val result: String, val timestamp: Long, val detail: String? = null)

/** events/{pushKey} */
data class Log(
    val key: String,
    val type: String,
    val message: String,
    val timestamp: Long,
    val deviceId: String,
    val incidentId: String? = null
)

/** devices/{id}/config. Saving writes the complete node; the server validates every child. */
data class Config(
    val thresholdRaw: Int = 2000,
    val hysteresisRaw: Int = 200,
    val confirmationMs: Long = 5000,
    val openAngle: Int = 0,
    val closedAngle: Int = 90,
    val buzzerEnabled: Boolean = true,
    val buzzerMs: Int = 1000
)

/** devices/{id}/vision, written by the vision bridge. */
data class VisionObservation(
    val cameraId: String? = null,
    val severity: Severity? = null,
    val cvLevel: Double? = null,
    val conf: Double? = null,
    val framesAgree: Int? = null,
    val observedAt: Long = 0L
)

/** devices/{id}/decision, written by the decision service. */
data class Decision(
    val state: DecisionState? = null,
    val severity: Severity? = null,
    val incidentId: String? = null,
    val commandId: String? = null,
    val detail: String? = null,
    val timestamp: Long = 0L
)

/** alerts/{incidentId} */
data class Alert(
    val incidentId: String,
    val deviceId: String,
    val severity: Severity?,
    val message: String,
    /** ACTIVE or CLOSED. */
    val state: String,
    val channel: String?,
    val timestamp: Long
) {
    val active get() = state == "ACTIVE"
}

enum class Tier { NONE, ALERT, ARM, AUTO_CLOSE }

/** devices/{id}/visionConfig. NONE is fixed to NONE; HIGH, CRITICAL and UNGRADED are fixed to AUTO_CLOSE. */
data class VisionConfig(
    val minConf: Double = 0.6,
    val framesToConfirm: Int = 3,
    val agreementBandPct: Double = 20.0,
    val staleAfterMs: Long = 10_000,
    val autoCloseEnabled: Boolean = true,
    val lowBand: Double = 10.0,
    val moderateBand: Double = 30.0,
    val highBand: Double = 60.0,
    val criticalBand: Double = 85.0,
    val tiers: Map<String, String> = DEFAULT_TIERS,
    val armPersistMs: Long = 30_000
) {
    companion object {
        val LOCKED = mapOf("NONE" to "NONE", "HIGH" to "AUTO_CLOSE", "CRITICAL" to "AUTO_CLOSE", "UNGRADED" to "AUTO_CLOSE")
        val DEFAULT_TIERS = LOCKED + mapOf("LOW" to "ALERT", "MODERATE" to "ARM")
    }
}

/** Auth uids bound to the device, CV and decision identities for one device. */
data class Bindings(val device: String? = null, val cv: String? = null, val decision: String? = null, val loaded: Boolean = false)

/** Everything the app observes for one floodgate. */
data class DeviceSnapshot(
    val info: DeviceInfo,
    val status: Status? = null,
    val latest: Reading? = null,
    /** Oldest first, at most 120 rows. */
    val history: List<Reading> = emptyList(),
    val vision: VisionObservation? = null,
    /** Vision observations seen during this session, last 10 minutes, oldest first (for the water chart overlay). */
    val visionTrail: List<VisionObservation> = emptyList(),
    val decision: Decision? = null,
    val pending: Command? = null,
    /** The acknowledgement for [pending]'s commandId, when one exists. */
    val ack: Ack? = null,
    /** False until both the pending and acknowledgement channels have loaded without error. */
    val commandChannelsReady: Boolean = false,
    val config: Config? = null,
    val visionConfig: VisionConfig? = null,
    val bindings: Bindings = Bindings()
) {
    val id get() = info.id
}

data class Session(val uid: String, val email: String?, val role: Role?, val roleLoaded: Boolean)

data class FleetData(
    val session: Session? = null,
    /** .info/connected */
    val connected: Boolean = true,
    /** True once deviceIndex and deviceOwners have both loaded. */
    val devicesLoaded: Boolean = false,
    /** Only the floodgates this account owns (deviceOwners[id] == uid), for every role. */
    val devices: List<DeviceSnapshot> = emptyList(),
    /** All of deviceIndex, owned or not: used to check an id before linking it. */
    val index: List<DeviceInfo> = emptyList(),
    val owners: Map<String, String> = emptyMap(),
    /** deviceRequests, observed only for the Home Owner. */
    val requests: List<DeviceRequest> = emptyList(),
    val requestsLoaded: Boolean = false,
    val alerts: List<Alert> = emptyList(),
    val alertsLoaded: Boolean = false,
    val alertsError: FleetError? = null,
    val events: List<Log> = emptyList(),
    val eventsLoaded: Boolean = false,
    val eventsError: FleetError? = null,
    /** userRoles, observed only for administrators. */
    val users: Map<String, Role> = emptyMap(),
    val usersLoaded: Boolean = false,
    val usersError: FleetError? = null
)

enum class FleetError { PERMISSION, NETWORK, OTHER }

sealed interface CommandResult {
    data class Committed(val commandId: String) : CommandResult
    /** The transaction aborted: the queue changed or the heartbeat expired. */
    object NotCommitted : CommandResult
    data class Failed(val error: FleetError) : CommandResult
}

interface FleetRepository {
    fun observe(onData: (FleetData) -> Unit, onError: (FleetError) -> Unit)
    /** Runs the pending-slot transaction from the contract (section 6) and reports whether it committed. */
    fun send(deviceId: String, action: Action, complete: (CommandResult) -> Unit)
    fun saveConfig(deviceId: String, config: Config, complete: (FleetError?) -> Unit)
    fun saveVisionConfig(deviceId: String, config: VisionConfig, complete: (FleetError?) -> Unit)
    fun addDevice(info: DeviceInfo, complete: (FleetError?) -> Unit)
    /** deviceOwners/{id} = my uid, after checking the id exists in deviceIndex and is not someone else's. */
    fun linkDevice(deviceId: String, complete: (LinkResult) -> Unit)
    /** Removes deviceOwners/{id}. */
    fun unlinkDevice(deviceId: String, complete: (FleetError?) -> Unit)
    /** deviceBindings/{id} = request.uid, deviceIndex/{id} = info, and the request deleted, in one update. Adds no owner. */
    fun approveRequest(request: DeviceRequest, info: DeviceInfo, complete: (FleetError?) -> Unit)
    /** Creates a User's Auth account without signing the Home Owner out, then grants userRoles/{uid} = viewer. */
    fun addUser(email: String, password: String, complete: (AddUserResult) -> Unit)
    /** userRoles/{uid} = viewer for an existing Auth account. The rules allow nothing else for another account. */
    fun linkUser(uid: String, complete: (FleetError?) -> Unit)
    fun revokeRole(uid: String, complete: (FleetError?) -> Unit)
    /** System.currentTimeMillis() plus .info/serverTimeOffset. */
    fun serverTime(): Long
    fun stop()
    /** Pull to refresh: drop and re-open the connection so every listener re-syncs. Listeners stay attached. */
    fun reconnect() {}
}
