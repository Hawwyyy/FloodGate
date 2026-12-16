package com.example.floodgate.fleet.presenter

import com.example.floodgate.fleet.model.*

data class FleetUiState(
    val data: FleetData = FleetData(),
    val selectedId: String? = null,
    val now: Long = 0L,
    val error: String? = null,
    /** deviceId → action whose transaction has not finished yet. Blocks duplicate taps. */
    val inFlight: Map<String, Action> = emptyMap(),
    val feedback: String? = null,
    val feedbackIsError: Boolean = false,
    /** Increments when a new incident opens on any device after the first load. */
    val incidentSignal: Int = 0
) {
    val loading get() = !data.devicesLoaded && error == null
    val devices get() = data.devices
    val selected: DeviceSnapshot? get() = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()
    val session get() = data.session
    val role get() = data.session?.role
    val isAdmin get() = role == Role.admin
    val connected get() = data.connected

    fun online(d: DeviceSnapshot) = ConsoleRules.online(d, connected, now)
    fun canCommand(d: DeviceSnapshot) = error == null && ConsoleRules.canCommand(d, role, connected, now, d.id in inFlight)
    fun alertsFor(deviceId: String) = data.alerts.filter { it.deviceId == deviceId && it.active }
}

interface FleetView { fun render(state: FleetUiState) }

interface FleetTimer {
    fun start(tick: () -> Unit)
    fun stop()
}

class FleetPresenter(
    private val repository: FleetRepository,
    private val view: FleetView,
    private val timer: FleetTimer
) {
    private var state = FleetUiState()
    private var active = false
    private var generation = 0
    private var knownIncidents: Set<String>? = null

    fun start() {
        if (active) return
        active = true
        val current = ++generation
        state = state.copy(now = repository.serverTime(), error = null)
        render()
        repository.observe({ data ->
            if (active && generation == current) {
                val open = data.devices.filter(ConsoleRules::activeIncident).mapNotNull { it.decision?.incidentId }.toSet() +
                    data.alerts.filter { it.active }.map { it.incidentId }
                val previous = knownIncidents
                val signal = if (previous != null && (open - previous).isNotEmpty()) state.incidentSignal + 1 else state.incidentSignal
                if (data.devicesLoaded) knownIncidents = open
                val selected = state.selectedId?.takeIf { id -> data.devices.any { it.id == id } } ?: data.devices.firstOrNull()?.id
                state = state.copy(data = data, selectedId = selected, incidentSignal = signal, now = repository.serverTime())
                render()
            }
        }, { error ->
            if (active && generation == current) { state = state.copy(error = message(error)); render() }
        })
        timer.start(::tick)
    }

    fun stop() {
        active = false; generation++
        timer.stop(); repository.stop()
    }

    fun retry() { stop(); start() }

    /** Pull to refresh. A failed load starts over; a live one re-syncs its listeners without clearing what is shown. */
    fun refresh() { if (state.error != null) retry() else { repository.reconnect(); tick() } }

    fun select(deviceId: String) {
        if (state.devices.none { it.id == deviceId }) return
        state = state.copy(selectedId = deviceId, feedback = null); render()
    }

    /** Returns true when a transaction was started, so the view can confirm with haptics. */
    fun send(action: Action): Boolean {
        tick()
        val device = state.selected ?: return false
        if (!active || !state.canCommand(device)) return false
        val id = device.id
        state = state.copy(inFlight = state.inFlight + (id to action), feedback = "Sending $action to $id…", feedbackIsError = false)
        render()
        repository.send(id, action) { result ->
            val (text, isError) = when (result) {
                is CommandResult.Committed -> "$action queued. Waiting for the device to acknowledge it." to false
                CommandResult.NotCommitted -> ConsoleRules.NOT_COMMITTED to true
                is CommandResult.Failed -> message(result.error) to true
            }
            state = state.copy(inFlight = state.inFlight - id, feedback = text, feedbackIsError = isError)
            render()
        }
        return true
    }

    fun saveConfig(deviceId: String, config: Config, done: (String?) -> Unit) =
        repository.saveConfig(deviceId, config) { done(it?.let(::message)) }

    fun saveVisionConfig(deviceId: String, config: VisionConfig, done: (String?) -> Unit) =
        repository.saveVisionConfig(deviceId, ConfigRules.normalized(config)) { done(it?.let(::message)) }

    fun addDevice(info: DeviceInfo, done: (String?) -> Unit) =
        repository.addDevice(info) { done(it?.let(::message)) }

    /** "Add device to account". Returns null on success, else the message to show. */
    fun linkDevice(deviceId: String, done: (String?) -> Unit) =
        repository.linkDevice(deviceId.trim()) { result ->
            done(when (result) {
                LinkResult.Linked -> null
                LinkResult.InvalidId -> "Use 3–40 lowercase letters, digits or underscores."
                LinkResult.NotFound -> "No floodgate with that device ID exists."
                LinkResult.Taken -> "This device is already linked to another account."
                is LinkResult.Failed -> message(result.error)
            })
        }

    fun unlinkDevice(deviceId: String, done: (String?) -> Unit) =
        repository.unlinkDevice(deviceId) { done(it?.let(::message)) }

    fun approveRequest(request: DeviceRequest, info: DeviceInfo, done: (String?) -> Unit) =
        repository.approveRequest(request, info) { done(it?.let(::message)) }

    fun addUser(email: String, password: String, done: (String?) -> Unit) =
        repository.addUser(email.trim(), password) { result ->
            done(when (result) {
                is AddUserResult.Added -> null
                AddUserResult.EmailInUse -> "An account with this email already exists. Link it by its user ID instead."
                AddUserResult.WeakPassword -> "Use a password of at least 6 characters."
                AddUserResult.InvalidEmail -> "Enter a valid email address."
                is AddUserResult.Failed -> message(result.error)
            })
        }

    fun linkUser(uid: String, done: (String?) -> Unit) =
        repository.linkUser(uid) { done(it?.let(::message)) }

    fun revokeRole(uid: String, done: (String?) -> Unit) =
        repository.revokeRole(uid) { done(it?.let(::message)) }

    fun dismissFeedback() { state = state.copy(feedback = null); render() }

    private fun tick() {
        if (!active) return
        state = state.copy(now = repository.serverTime())
        render()
    }

    private fun render() { if (active) view.render(state) }

    companion object {
        fun message(error: FleetError) = when (error) {
            FleetError.PERMISSION -> "Permission denied. The server rejected this for your account."
            FleetError.NETWORK -> "Unable to reach Firebase. Check your connection and retry."
            FleetError.OTHER -> "Firebase could not complete the operation. Please retry."
        }
    }
}
