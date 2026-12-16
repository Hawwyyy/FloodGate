package com.example.floodgate

import com.example.floodgate.fleet.model.*

/**
 * In-memory backend for UI tests. Never touches Firebase or a real device. It follows the live rules for ownership:
 * `devices` holds only floodgates owned by "me"; `index` also has floodgate_05 (unowned) and floodgate_07 (owned by
 * another account), so linking can succeed, find nothing, or be refused.
 */
class FakeFleetRepository(role: Role? = Role.admin) : FleetRepository {
    var now = System.currentTimeMillis()
    var data = FleetData(
        session = Session("me", "tester@example.com", role, roleLoaded = true),
        connected = true, devicesLoaded = true, alertsLoaded = true, eventsLoaded = true, usersLoaded = true, requestsLoaded = true,
        devices = listOf(device("floodgate_01", "Front gate", "Driveway"), device("floodgate_02", "Garage", "Ramp")),
        index = listOf(DeviceInfo("floodgate_01", "Front gate", "Driveway"), DeviceInfo("floodgate_02", "Garage", "Ramp"),
            DeviceInfo("floodgate_05", "Back door", "Patio"), DeviceInfo("floodgate_07", "Neighbour", "Next door")),
        owners = mapOf("floodgate_01" to "me", "floodgate_02" to "me", "floodgate_07" to "someone_else"),
        alerts = listOf(Alert("inc_1", "floodgate_02", Severity.HIGH, "Water confirmed at floodgate_02.", "ACTIVE", "IN_APP", now - 60_000)),
        events = listOf(
            Log("e1", "INCIDENT_OPENED", "Incident opened", now - 60_000, "floodgate_02", "inc_1"),
            Log("e2", "MANUAL_OPEN", "Gate opened manually", now - 120_000, "floodgate_01"))
    )
        private set
    val sent = mutableListOf<Pair<String, Action>>()
    val savedConfigs = mutableListOf<Config>()
    private var emit: (FleetData) -> Unit = {}

    fun device(id: String, name: String, location: String) = DeviceSnapshot(
        DeviceInfo(id, name, location),
        status = Status(Position.OPEN, "AUTO", online = true, wifiConnected = true, lastSeen = now, waterLevelRaw = 900, waterLevelPercent = 12.0),
        latest = Reading(900, 12.0, now),
        history = (0 until 20).map { Reading(800 + it * 10, 10.0 + it * 0.2, now - (20 - it) * 2_000L) },
        vision = VisionObservation("cam1", Severity.NONE, 5.0, 0.9, 3, now),
        decision = Decision(DecisionState.CLEAR, Severity.NONE),
        config = Config(), visionConfig = VisionConfig(), commandChannelsReady = true,
        bindings = Bindings(device = "dev_$id", loaded = true))

    fun update(id: String, change: (DeviceSnapshot) -> DeviceSnapshot) {
        data = data.copy(devices = data.devices.map { if (it.id == id) change(it) else it }); emit(data)
    }

    fun set(change: (FleetData) -> FleetData) { data = change(data); emit(data) }

    override fun observe(onData: (FleetData) -> Unit, onError: (FleetError) -> Unit) { emit = onData; onData(data) }

    override fun send(deviceId: String, action: Action, complete: (CommandResult) -> Unit) {
        sent += deviceId to action
        val id = "c".repeat(20 - sent.size.toString().length) + sent.size
        update(deviceId) { it.copy(pending = Command(id, action, now, "me"), ack = null) }
        complete(CommandResult.Committed(id))
    }

    fun acknowledge(deviceId: String, result: String = "APPLIED") = update(deviceId) { d ->
        val p = d.pending ?: return@update d
        val s = d.status ?: Status()
        d.copy(ack = Ack(p.commandId, p.action, result, now), status = s.copy(
            gatePosition = when (p.action) { Action.OPEN -> Position.OPEN; Action.CLOSE -> Position.CLOSED; Action.AUTO -> s.gatePosition },
            controlMode = if (p.action == Action.AUTO) "AUTO" else "MANUAL"))
    }

    override fun saveConfig(deviceId: String, config: Config, complete: (FleetError?) -> Unit) {
        savedConfigs += config; update(deviceId) { it.copy(config = config) }; complete(null)
    }
    override fun saveVisionConfig(deviceId: String, config: VisionConfig, complete: (FleetError?) -> Unit) {
        update(deviceId) { it.copy(visionConfig = config) }; complete(null)
    }
    /** Registration adds to deviceIndex only: no owner, so it doesn't appear in [FleetData.devices]. */
    override fun addDevice(info: DeviceInfo, complete: (FleetError?) -> Unit) {
        set { it.copy(index = it.index + info) }
        complete(null)
    }
    override fun linkDevice(deviceId: String, complete: (LinkResult) -> Unit) {
        val me = data.session?.uid
        val info = data.index.firstOrNull { it.id == deviceId }
        when {
            data.session?.role != Role.admin -> complete(LinkResult.Failed(FleetError.PERMISSION))
            !Regex("^[a-z0-9_]{3,40}$").matches(deviceId) -> complete(LinkResult.InvalidId)
            info == null -> complete(LinkResult.NotFound)
            data.owners[deviceId].let { it != null && it != me } -> complete(LinkResult.Taken)
            else -> {
                set { d -> d.copy(owners = d.owners + (deviceId to me!!), devices = (d.devices.filter { it.id != deviceId } +
                    device(deviceId, info.name.orEmpty(), info.location.orEmpty())).sortedBy { it.id }) }
                complete(LinkResult.Linked)
            }
        }
    }
    override fun unlinkDevice(deviceId: String, complete: (FleetError?) -> Unit) {
        set { d -> d.copy(owners = d.owners - deviceId, devices = d.devices.filter { it.id != deviceId }) }
        complete(null)
    }
    val approved = mutableListOf<Pair<DeviceRequest, DeviceInfo>>()
    override fun approveRequest(request: DeviceRequest, info: DeviceInfo, complete: (FleetError?) -> Unit) {
        approved += request to info
        set { d -> d.copy(requests = d.requests.filter { it.deviceId != request.deviceId },
            index = d.index.filter { it.id != info.id } + info) }
        complete(null)
    }
    val addedUsers = mutableListOf<String>()
    override fun addUser(email: String, password: String, complete: (AddUserResult) -> Unit) {
        addedUsers += email
        val uid = "uid_${addedUsers.size}_user"
        set { it.copy(users = it.users + (uid to Role.viewer)) }
        complete(AddUserResult.Added(uid))
    }
    override fun linkUser(uid: String, complete: (FleetError?) -> Unit) {
        set { it.copy(users = it.users + (uid to Role.viewer)) }
        complete(null)
    }
    override fun revokeRole(uid: String, complete: (FleetError?) -> Unit) {
        set { it.copy(users = it.users - uid) }
        complete(null)
    }
    override fun serverTime() = now
    override fun stop() { emit = {} }
    var reconnects = 0
    override fun reconnect() { reconnects++; emit(data) }
}
