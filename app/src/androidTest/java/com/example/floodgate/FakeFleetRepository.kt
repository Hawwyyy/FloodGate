package com.example.floodgate

import com.example.floodgate.fleet.model.*

/** In-memory backend for UI tests. Never touches Firebase or a real device. */
class FakeFleetRepository(role: Role? = Role.operator) : FleetRepository {
    var now = System.currentTimeMillis()
    var data = FleetData(
        session = Session("me", "tester@example.com", role, roleLoaded = true),
        connected = true, devicesLoaded = true, alertsLoaded = true, eventsLoaded = true,
        devices = listOf(device("floodgate_01", "Front gate", "Driveway"), device("floodgate_02", "Garage", "Ramp")),
        alerts = listOf(Alert("inc_1", "floodgate_02", Severity.HIGH, "Water confirmed at floodgate_02.", "ACTIVE", "IN_APP", now - 60_000)),
        events = listOf(
            Log("e1", "INCIDENT_OPENED", "Incident opened", now - 60_000, "floodgate_02", "inc_1"),
            Log("e2", "MANUAL_OPEN", "Operator opened the gate", now - 120_000, "floodgate_01"))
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
    override fun addDevice(info: DeviceInfo, complete: (FleetError?) -> Unit) {
        set { it.copy(devices = (it.devices + device(info.id, info.name.orEmpty(), info.location.orEmpty())).sortedBy { d -> d.id }) }
        complete(null)
    }
    override fun setRole(uid: String, role: Role, complete: (FleetError?) -> Unit) = complete(FleetError.PERMISSION)
    override fun revokeRole(uid: String, complete: (FleetError?) -> Unit) = complete(null)
    override fun serverTime() = now
    override fun stop() { emit = {} }
}
