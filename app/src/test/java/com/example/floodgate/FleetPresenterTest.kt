package com.example.floodgate

import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.presenter.*
import org.junit.Assert.*
import org.junit.Test

/** Presenter wiring with an in-memory repository: no Firebase. */
class FleetPresenterTest {
    private val now = 5_000_000L

    private class Repo(var data: FleetData, val time: Long) : FleetRepository {
        var emit: (FleetData) -> Unit = {}
        var result: CommandResult = CommandResult.Committed("c".repeat(20))
        var pendingComplete: ((CommandResult) -> Unit)? = null
        val sent = mutableListOf<Action>()
        override fun observe(onData: (FleetData) -> Unit, onError: (FleetError) -> Unit) { emit = onData; onData(data) }
        override fun send(deviceId: String, action: Action, complete: (CommandResult) -> Unit) { sent += action; pendingComplete = complete }
        override fun saveConfig(deviceId: String, config: Config, complete: (FleetError?) -> Unit) = complete(FleetError.PERMISSION)
        override fun saveVisionConfig(deviceId: String, config: VisionConfig, complete: (FleetError?) -> Unit) = complete(null)
        override fun addDevice(info: DeviceInfo, complete: (FleetError?) -> Unit) = complete(null)
        var link: LinkResult = LinkResult.Linked
        override fun linkDevice(deviceId: String, complete: (LinkResult) -> Unit) = complete(link)
        override fun unlinkDevice(deviceId: String, complete: (FleetError?) -> Unit) = complete(null)
        override fun approveRequest(request: DeviceRequest, info: DeviceInfo, complete: (FleetError?) -> Unit) = complete(null)
        override fun addUser(email: String, password: String, complete: (AddUserResult) -> Unit) = complete(AddUserResult.EmailInUse)
        override fun linkUser(uid: String, complete: (FleetError?) -> Unit) = complete(null)
        override fun revokeRole(uid: String, complete: (FleetError?) -> Unit) = complete(null)
        override fun serverTime() = time
        override fun stop() {}
    }

    private fun data(role: Role?) = FleetData(session = Session("me", "me@example.com", role, true), devicesLoaded = true,
        devices = listOf(DeviceSnapshot(DeviceInfo("floodgate_01"), status = Status(online = true, wifiConnected = true, lastSeen = now - 1_000),
            commandChannelsReady = true)))

    private fun presenter(repo: Repo): Pair<FleetPresenter, () -> FleetUiState> {
        var last = FleetUiState()
        val p = FleetPresenter(repo, object : FleetView { override fun render(state: FleetUiState) { last = state } },
            object : FleetTimer { override fun start(tick: () -> Unit) {}; override fun stop() {} })
        p.start()
        return p to { last }
    }

    @Test fun homeOwnerSendBlocksDuplicatesUntilTheTransactionFinishes() {
        val repo = Repo(data(Role.admin), now)
        val (p, state) = presenter(repo)
        assertTrue(p.send(Action.CLOSE))
        assertFalse(p.send(Action.OPEN))
        assertEquals(listOf(Action.CLOSE), repo.sent)
        repo.pendingComplete!!(CommandResult.NotCommitted)
        assertEquals(ConsoleRules.NOT_COMMITTED, state().feedback)
        assertTrue(state().feedbackIsError)
        assertTrue(p.send(Action.OPEN))
    }

    @Test fun viewerCannotSend() {
        val repo = Repo(data(Role.viewer), now)
        val (p, _) = presenter(repo)
        assertFalse(p.send(Action.OPEN))
        assertTrue(repo.sent.isEmpty())
    }

    @Test fun deniedWritesReachTheView() {
        val repo = Repo(data(Role.admin), now)
        val (p, _) = presenter(repo)
        var message: String? = null
        p.saveConfig("floodgate_01", Config()) { message = it }
        assertEquals(FleetPresenter.message(FleetError.PERMISSION), message)
    }

    @Test fun linkOutcomesBecomePlainMessages() {
        val repo = Repo(data(Role.admin), now)
        val (p, _) = presenter(repo)
        var message: String? = "unset"
        p.linkDevice("floodgate_01") { message = it }
        assertNull(message)
        repo.link = LinkResult.Taken
        p.linkDevice("floodgate_01") { message = it }
        assertEquals("This device is already linked to another account.", message)
        repo.link = LinkResult.NotFound
        p.linkDevice("floodgate_99") { message = it }
        assertEquals("No floodgate with that device ID exists.", message)
        p.addUser("a@example.com", "secret1") { message = it }
        assertTrue(message!!.startsWith("An account with this email already exists"))
    }

    @Test fun newIncidentRaisesTheSignalOnce() {
        val repo = Repo(data(Role.admin), now)
        val (_, state) = presenter(repo)
        assertEquals(0, state().incidentSignal)
        val d = repo.data.devices[0].copy(decision = Decision(DecisionState.CONFIRMED, Severity.HIGH, "inc1"))
        repo.emit(repo.data.copy(devices = listOf(d)))
        assertEquals(1, state().incidentSignal)
        repo.emit(repo.data.copy(devices = listOf(d)))
        assertEquals(1, state().incidentSignal)
    }
}
