package com.example.floodgate.fleet.model

import com.example.floodgate.fleet.presenter.ConsoleRules
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.database.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Live repository for the backend contract. Every listener lives until [stop]; the view calls
 * stop when it leaves the screen, so nothing listens in the background.
 *
 * Every account sees only the floodgates it owns: deviceIndex entries whose deviceOwners value is its uid.
 * Live device listeners, alerts and events are limited to those.
 *
 * The app writes only: devices/{id}/commands/pending (transaction), devices/{id}/config,
 * devices/{id}/visionConfig, deviceIndex/{id}, deviceOwners/{id}, userRoles/{uid}, and on approving a
 * device request deviceBindings/{id} plus the request's removal. Status, telemetry, vision, decision,
 * acknowledgements, alerts, events, cv and decision bindings are read-only here.
 */
class FirebaseFleetRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseDatabase = FirebaseDatabase.getInstance()
) : FleetRepository {
    private val subscriptions = mutableListOf<Pair<Query, ValueEventListener>>()
    private val deviceSubs = mutableMapOf<String, MutableList<Pair<Query, ValueEventListener>>>()
    private val ackSubs = mutableMapOf<String, Pair<Query, ValueEventListener>>()
    private var usersSub: Pair<Query, ValueEventListener>? = null
    private var requestsSub: Pair<Query, ValueEventListener>? = null
    private var uid: String? = null
    private var index: List<DeviceInfo> = emptyList()
    private var owners: Map<String, String> = emptyMap()
    private var indexLoaded = false
    private var ownersLoaded = false
    private var authListener: FirebaseAuth.AuthStateListener? = null

    @Volatile private var offset = 0L
    // Read inside transactions, which run off the main thread.
    private val lastSeen = ConcurrentHashMap<String, Long>()
    private val ackedCommand = ConcurrentHashMap<String, String>()

    private var data = FleetData()
    private val snapshots = linkedMapOf<String, DeviceSnapshot>()
    private val pendingLoaded = mutableSetOf<String>()
    private val ackLoaded = mutableSetOf<String>()
    private val channelErrors = mutableSetOf<String>()
    private var emit: (FleetData) -> Unit = {}

    private fun device(id: String) = db.getReference("devices").child(id)

    override fun observe(onData: (FleetData) -> Unit, onError: (FleetError) -> Unit) {
        stop()
        val user = auth.currentUser ?: run { onError(FleetError.PERMISSION); return }
        emit = onData
        uid = user.uid
        index = emptyList(); owners = emptyMap(); indexLoaded = false; ownersLoaded = false
        data = FleetData(session = Session(user.uid, user.email, null, roleLoaded = false))
        authListener = FirebaseAuth.AuthStateListener { if (it.currentUser?.uid != user.uid) stop() }.also(auth::addAuthStateListener)

        watch(db.getReference(".info/serverTimeOffset"), { offset = (it.value as? Number)?.toLong() ?: 0L; publish() })
        watch(db.getReference(".info/connected"), { data = data.copy(connected = it.value == true); publish() })
        watch(db.getReference("userRoles").child(user.uid).child("role"), {
            val role = ContractParser.role(it.value)
            data = data.copy(session = data.session?.copy(role = role, roleLoaded = true))
            if (role == Role.admin) { watchUsers(); watchRequests() } else { dropUsers(); dropRequests() }
            publish()
        }, { data = data.copy(session = data.session?.copy(role = null, roleLoaded = true)); publish() })

        watch(db.getReference("deviceIndex").also { it.keepSynced(true) }, { snap ->
            index = ContractParser.deviceIndex(snap.value); indexLoaded = true; syncOwned()
        }, { onError(it) })
        watch(db.getReference("deviceOwners").also { it.keepSynced(true) }, { snap ->
            owners = ContractParser.owners(snap.value); ownersLoaded = true; syncOwned()
        }, { onError(it) })

        val alerts = db.getReference("alerts").also { it.keepSynced(true) }
        watch(alerts.orderByChild("timestamp").limitToLast(ConsoleRules.ALERTS_LIMIT), {
            data = data.copy(alerts = ContractParser.alerts(it.value), alertsLoaded = true, alertsError = null); publish()
        }, { data = data.copy(alertsLoaded = true, alertsError = it); publish() })

        val events = db.getReference("events").also { it.keepSynced(true) }
        watch(events.orderByChild("timestamp").limitToLast(ConsoleRules.EVENTS_LIMIT), {
            data = data.copy(events = ContractParser.events(it.value), eventsLoaded = true, eventsError = null); publish()
        }, { data = data.copy(eventsLoaded = true, eventsError = it); publish() })
    }

    /** Listens to the owned floodgates only; one that is unlinked (or leaves deviceIndex) stops being watched. */
    private fun syncOwned() {
        val me = uid
        val owned = index.filter { me != null && owners[it.id] == me }
        val ids = owned.map { it.id }.toSet()
        (snapshots.keys - ids).toList().forEach(::dropDevice)
        owned.forEach { info ->
            val existing = snapshots[info.id]
            snapshots[info.id] = existing?.copy(info = info) ?: DeviceSnapshot(info)
            if (existing == null) watchDevice(info.id)
        }
        data = data.copy(index = index, owners = owners, devicesLoaded = indexLoaded && ownersLoaded)
        publish()
    }

    private fun watchDevice(id: String) {
        val subs = deviceSubs.getOrPut(id) { mutableListOf() }
        val root = device(id).also { it.keepSynced(true) }
        fun on(query: Query, update: (DeviceSnapshot, DataSnapshot) -> DeviceSnapshot, failed: (FleetError) -> Unit = {}) {
            val listener = listener({ snap -> snapshots[id]?.let { snapshots[id] = update(it, snap); publish() } }, failed)
            subs += query to listener
            query.addValueEventListener(listener)
        }
        on(root.child("status"), { d, s -> ContractParser.status(s.value).also { lastSeen[id] = it?.lastSeen ?: 0L }.let { d.copy(status = it) } })
        on(root.child("telemetry/latest"), { d, s -> d.copy(latest = ContractParser.reading(s.value)) })
        on(root.child("telemetry/history").orderByChild("timestamp").limitToLast(ConsoleRules.HISTORY_LIMIT),
            { d, s -> d.copy(history = ContractParser.history(s.value)) })
        on(root.child("vision"), { d, s ->
            val v = ContractParser.vision(s.value)
            val since = serverTime() - TRAIL_MS
            val trail = (d.visionTrail + listOfNotNull(v?.takeIf { it.cvLevel != null && it.observedAt > (d.visionTrail.lastOrNull()?.observedAt ?: 0L) }))
                .filter { it.observedAt >= since }
            d.copy(vision = v, visionTrail = trail)
        })
        on(root.child("decision"), { d, s -> d.copy(decision = ContractParser.decision(s.value)) })
        on(root.child("config"), { d, s -> d.copy(config = ContractParser.config(s.value)) })
        on(root.child("visionConfig"), { d, s -> d.copy(visionConfig = ContractParser.visionConfig(s.value)) })
        on(db.getReference("deviceBindings").child(id), { d, s -> d.copy(bindings = d.bindings.copy(device = s.value as? String, loaded = true)) })
        on(db.getReference("cvBindings").child(id), { d, s -> d.copy(bindings = d.bindings.copy(cv = s.value as? String)) })
        on(db.getReference("decisionBindings").child(id), { d, s -> d.copy(bindings = d.bindings.copy(decision = s.value as? String)) })
        on(root.child("commands/pending"), { d, s ->
            val first = id !in pendingLoaded
            pendingLoaded += id; channelErrors -= "pending:$id"
            val pending = ContractParser.command(s.value)
            if (first || pending?.commandId != d.pending?.commandId) watchAck(id, pending?.commandId)
            d.copy(pending = pending, ack = if (pending?.commandId == d.ack?.commandId) d.ack else null).ready(id)
        }, { channelErrors += "pending:$id"; snapshots[id]?.let { snapshots[id] = it.ready(id) }; publish() })
    }

    /** Follows acknowledgements/{pending.commandId}; re-pointed whenever the pending row changes. */
    private fun watchAck(id: String, commandId: String?) {
        ackSubs.remove(id)?.let { (q, l) -> q.removeEventListener(l) }
        ackLoaded -= id; channelErrors -= "ack:$id"
        if (commandId == null) { ackLoaded += id; return }
        val ref = device(id).child("commands/acknowledgements").child(commandId)
        val listener = listener({ snap ->
            ackLoaded += id
            val ack = ContractParser.ack(commandId, snap.value)
            if (ack != null) ackedCommand[id] = commandId
            snapshots[id]?.let { d -> if (d.pending?.commandId == commandId) snapshots[id] = d.copy(ack = ack).ready(id) }
            publish()
        }, { channelErrors += "ack:$id"; snapshots[id]?.let { snapshots[id] = it.ready(id) }; publish() })
        ackSubs[id] = ref to listener
        ref.addValueEventListener(listener)
    }

    private fun DeviceSnapshot.ready(id: String) = copy(commandChannelsReady = id in pendingLoaded && id in ackLoaded &&
        "pending:$id" !in channelErrors && "ack:$id" !in channelErrors)

    private fun dropDevice(id: String) {
        deviceSubs.remove(id)?.forEach { (q, l) -> q.removeEventListener(l) }
        ackSubs.remove(id)?.let { (q, l) -> q.removeEventListener(l) }
        snapshots.remove(id); pendingLoaded -= id; ackLoaded -= id; lastSeen.remove(id); ackedCommand.remove(id)
    }

    private fun watchUsers() {
        if (usersSub != null) return
        val ref = db.getReference("userRoles")
        val l = listener({ data = data.copy(users = ContractParser.roles(it.value), usersLoaded = true, usersError = null); publish() },
            { data = data.copy(usersLoaded = true, usersError = it); publish() })
        usersSub = ref to l
        ref.addValueEventListener(l)
    }

    private fun dropUsers() {
        usersSub?.let { (q, l) -> q.removeEventListener(l) }
        usersSub = null
        data = data.copy(users = emptyMap(), usersLoaded = false, usersError = null)
    }

    private fun watchRequests() {
        if (requestsSub != null) return
        val ref = db.getReference("deviceRequests")
        val l = listener({ data = data.copy(requests = ContractParser.requests(it.value), requestsLoaded = true); publish() },
            { data = data.copy(requestsLoaded = true); publish() })
        requestsSub = ref to l
        ref.addValueEventListener(l)
    }

    private fun dropRequests() {
        requestsSub?.let { (q, l) -> q.removeEventListener(l) }
        requestsSub = null
        data = data.copy(requests = emptyList(), requestsLoaded = false)
    }

    /** Alerts and events are readable for every device; show only those of owned floodgates. */
    private fun publish() {
        val owned = snapshots.keys
        emit(data.copy(devices = snapshots.values.toList(), alerts = data.alerts.filter { it.deviceId in owned },
            events = data.events.filter { it.deviceId in owned }))
    }

    private fun listener(changed: (DataSnapshot) -> Unit, failed: (FleetError) -> Unit) = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) = changed(snapshot)
        override fun onCancelled(error: DatabaseError) = failed(mapError(error))
    }

    private fun watch(query: Query, changed: (DataSnapshot) -> Unit, failed: (FleetError) -> Unit = {}) {
        val l = listener(changed, failed)
        subscriptions += query to l
        query.addValueEventListener(l)
    }

    override fun send(deviceId: String, action: Action, complete: (CommandResult) -> Unit) {
        val uid = auth.currentUser?.uid ?: run { complete(CommandResult.Failed(FleetError.PERMISSION)); return }
        val root = device(deviceId).child("commands")
        val commandId = root.child("acknowledgements").push().key ?: run { complete(CommandResult.Failed(FleetError.OTHER)); return }
        val issuedAt = serverTime() - ConsoleRules.ISSUE_LEAD_MS
        root.child("pending").runTransaction(object : Transaction.Handler {
            override fun doTransaction(current: MutableData): Transaction.Result {
                val row = ConsoleRules.pendingRow(ContractParser.command(current.value), ackedCommand[deviceId],
                    lastSeen[deviceId] ?: 0L, commandId, action, issuedAt, uid, serverTime()) ?: return Transaction.abort()
                current.value = ContractParser.write(row)
                return Transaction.success(current)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                complete(when {
                    error != null -> CommandResult.Failed(mapError(error))
                    committed -> CommandResult.Committed(commandId)
                    else -> CommandResult.NotCommitted
                })
            }
        }, false)
    }

    override fun saveConfig(deviceId: String, config: Config, complete: (FleetError?) -> Unit) =
        write(device(deviceId).child("config"), ContractParser.write(config), complete)

    override fun saveVisionConfig(deviceId: String, config: VisionConfig, complete: (FleetError?) -> Unit) =
        write(device(deviceId).child("visionConfig"), ContractParser.write(config), complete)

    override fun addDevice(info: DeviceInfo, complete: (FleetError?) -> Unit) =
        write(db.getReference("deviceIndex").child(info.id), mapOf("name" to info.name.orEmpty(), "location" to info.location.orEmpty()), complete)

    override fun linkDevice(deviceId: String, complete: (LinkResult) -> Unit) {
        val me = auth.currentUser?.uid ?: run { complete(LinkResult.Failed(FleetError.PERMISSION)); return }
        if (!DEVICE_ID.matches(deviceId)) { complete(LinkResult.InvalidId); return }
        // Read both from the server, not the cache, so a stale copy can't hide another account's link.
        db.getReference("deviceIndex").child(deviceId).get().addOnCompleteListener { found ->
            if (!found.isSuccessful) { complete(LinkResult.Failed(taskError(found.exception))); return@addOnCompleteListener }
            if (found.result?.exists() != true) { complete(LinkResult.NotFound); return@addOnCompleteListener }
            val owner = db.getReference("deviceOwners").child(deviceId)
            owner.get().addOnCompleteListener { current ->
                if (!current.isSuccessful) { complete(LinkResult.Failed(taskError(current.exception))); return@addOnCompleteListener }
                val holder = current.result?.value as? String
                if (holder != null && holder != me) { complete(LinkResult.Taken); return@addOnCompleteListener }
                owner.setValue(me) { error, _ ->
                    complete(when {
                        error == null -> LinkResult.Linked
                        // Linked by someone else between the read and the write: the rules refused it.
                        error.code == DatabaseError.PERMISSION_DENIED && data.session?.role == Role.admin -> LinkResult.Taken
                        else -> LinkResult.Failed(mapError(error))
                    })
                }
            }
        }
    }

    override fun unlinkDevice(deviceId: String, complete: (FleetError?) -> Unit) {
        if (auth.currentUser == null) { complete(FleetError.PERMISSION); return }
        db.getReference("deviceOwners").child(deviceId).removeValue { error, _ -> complete(error?.let(::mapError)) }
    }

    override fun approveRequest(request: DeviceRequest, info: DeviceInfo, complete: (FleetError?) -> Unit) {
        if (auth.currentUser == null) { complete(FleetError.PERMISSION); return }
        val id = request.deviceId
        // One multi-path update: binding, index entry and the request's removal land together or not at all.
        db.reference.updateChildren(mapOf(
            "deviceBindings/$id" to request.uid,
            "deviceIndex/$id" to mapOf("name" to info.name.orEmpty(), "location" to info.location.orEmpty()),
            "deviceRequests/$id" to null
        )) { error, _ -> complete(error?.let(::mapError)) }
    }

    override fun addUser(email: String, password: String, complete: (AddUserResult) -> Unit) {
        if (auth.currentUser == null) { complete(AddUserResult.Failed(FleetError.PERMISSION)); return }
        // A second app instance creates the account, so the Home Owner's own session is never replaced.
        val primary = FirebaseApp.getInstance()
        val secondary = FirebaseApp.initializeApp(primary.applicationContext, primary.options, "add-user-${System.nanoTime()}")
        val secondaryAuth = FirebaseAuth.getInstance(secondary)
        fun finish(result: AddUserResult) {
            secondaryAuth.signOut()
            secondary.delete()
            complete(result)
        }
        secondaryAuth.createUserWithEmailAndPassword(email, password).addOnCompleteListener { created ->
            val user = created.result?.user.takeIf { created.isSuccessful }
            if (user == null) {
                finish(when (val e = created.exception) {
                    is FirebaseAuthUserCollisionException -> AddUserResult.EmailInUse
                    is FirebaseAuthWeakPasswordException -> AddUserResult.WeakPassword
                    is FirebaseAuthInvalidCredentialsException -> AddUserResult.InvalidEmail
                    else -> AddUserResult.Failed(taskError(e))
                })
                return@addOnCompleteListener
            }
            db.getReference("userRoles").child(user.uid).setValue(mapOf("role" to Role.viewer.name)) { error, _ ->
                if (error == null) finish(AddUserResult.Added(user.uid))
                else {
                    // No role means no access: remove the account again rather than leave an orphan behind.
                    user.delete().addOnCompleteListener { finish(AddUserResult.Failed(mapError(error))) }
                }
            }
        }
    }

    override fun linkUser(uid: String, complete: (FleetError?) -> Unit) =
        write(db.getReference("userRoles").child(uid), mapOf("role" to Role.viewer.name), complete)

    override fun revokeRole(uid: String, complete: (FleetError?) -> Unit) {
        db.getReference("userRoles").child(uid).removeValue { error, _ -> complete(error?.let(::mapError)) }
    }

    /** Every write reports the server's verdict; a PERMISSION_DENIED reaches the UI. */
    private fun write(ref: DatabaseReference, value: Any, complete: (FleetError?) -> Unit) {
        if (auth.currentUser == null) { complete(FleetError.PERMISSION); return }
        ref.setValue(value) { error, _ -> complete(error?.let(::mapError)) }
    }

    override fun serverTime() = System.currentTimeMillis() + offset

    override fun reconnect() { db.goOffline(); db.goOnline() }

    override fun stop() {
        subscriptions.forEach { (q, l) -> q.removeEventListener(l) }
        subscriptions.clear()
        deviceSubs.keys.toList().forEach(::dropDevice)
        dropUsers()
        dropRequests()
        authListener?.let(auth::removeAuthStateListener)
        authListener = null
        emit = {}
    }

    private companion object {
        const val TRAIL_MS = 10 * 60_000L
        val DEVICE_ID = Regex("^[a-z0-9_]{3,40}$")
    }

    private fun taskError(e: Exception?) = when (e) {
        is FirebaseNetworkException -> FleetError.NETWORK
        is DatabaseException -> if (e.message?.contains("Permission denied", true) == true) FleetError.PERMISSION else FleetError.OTHER
        else -> if (e?.message?.contains("Permission denied", true) == true) FleetError.PERMISSION
            else if (e?.message?.contains("offline", true) == true || e?.message?.contains("network", true) == true) FleetError.NETWORK
            else FleetError.OTHER
    }

    private fun mapError(error: DatabaseError) = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> FleetError.PERMISSION
        DatabaseError.DISCONNECTED, DatabaseError.NETWORK_ERROR -> FleetError.NETWORK
        else -> FleetError.OTHER
    }
}
