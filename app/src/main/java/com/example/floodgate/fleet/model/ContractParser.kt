package com.example.floodgate.fleet.model

/**
 * Parses raw Realtime Database values (Map/Long/Double/Boolean/String) into the contract types.
 * Hand-written instead of reflection so R8 can't break it and a missing or malformed field becomes
 * null (shown as Unknown) instead of throwing.
 */
object ContractParser {
    private fun Any?.map(): Map<*, *>? = this as? Map<*, *>
    private fun Any?.long(): Long? = when (this) { is Long -> this; is Int -> toLong(); is Double -> toLong(); else -> null }
    private fun Any?.int(): Int? = long()?.toInt()
    private fun Any?.double(): Double? = when (this) { is Number -> toDouble(); else -> null }
    private fun Any?.bool(): Boolean? = this as? Boolean
    private fun Any?.str(): String? = (this as? String)?.takeIf { it.isNotEmpty() }
    private inline fun <reified E : Enum<E>> Any?.enum(): E? = str()?.let { v -> enumValues<E>().firstOrNull { it.name == v } }

    fun deviceIndex(value: Any?): List<DeviceInfo> = value.map().orEmpty().mapNotNull { (k, v) ->
        val id = k as? String ?: return@mapNotNull null
        DeviceInfo(id, v.map()?.get("name").str(), v.map()?.get("location").str())
    }.sortedBy { it.id }

    fun status(value: Any?): Status? {
        val m = value.map() ?: return null
        return Status(
            gatePosition = m["gatePosition"].enum<Position>() ?: Position.UNKNOWN,
            controlMode = m["controlMode"].str(),
            waterDetected = m["waterDetected"].bool() ?: false,
            waterLevelRaw = m["waterLevelRaw"].int(),
            waterLevelPercent = m["waterLevelPercent"].double(),
            confirmingSince = m["confirmingSince"].long() ?: 0L,
            sensorFault = m["sensorFault"].bool() ?: false,
            wifiConnected = m["wifiConnected"].bool() ?: false,
            online = m["online"].bool() ?: false,
            lastSeen = m["lastSeen"].long() ?: 0L,
            lastCommandId = m["lastCommandId"].str()
        )
    }

    fun reading(value: Any?): Reading? {
        val m = value.map() ?: return null
        val t = m["timestamp"].long() ?: return null
        return Reading(m["raw"].int(), m["percentage"].double(), t)
    }

    fun history(value: Any?): List<Reading> = value.map().orEmpty().values.mapNotNull(::reading).sortedBy { it.timestamp }

    fun vision(value: Any?): VisionObservation? {
        val m = value.map() ?: return null
        return VisionObservation(m["cameraId"].str(), m["severity"].enum<Severity>(), m["cvLevel"].double(),
            m["conf"].double(), m["framesAgree"].int(), m["observedAt"].long() ?: 0L)
    }

    fun decision(value: Any?): Decision? {
        val m = value.map() ?: return null
        return Decision(m["state"].enum<DecisionState>(), m["severity"].enum<Severity>(), m["incidentId"].str(),
            m["commandId"].str(), m["detail"].str(), m["timestamp"].long() ?: 0L)
    }

    fun command(value: Any?): Command? {
        val m = value.map() ?: return null
        return Command(m["commandId"].str() ?: return null, m["action"].enum<Action>() ?: return null,
            m["timestamp"].long() ?: return null, m["issuedBy"].str() ?: "")
    }

    fun ack(commandId: String, value: Any?): Ack? {
        val m = value.map() ?: return null
        return Ack(commandId, m["action"].enum<Action>(), m["result"].str() ?: return null, m["timestamp"].long() ?: 0L, m["detail"].str())
    }

    fun config(value: Any?): Config? {
        val m = value.map() ?: return null
        val d = Config()
        return Config(m["thresholdRaw"].int() ?: d.thresholdRaw, m["hysteresisRaw"].int() ?: d.hysteresisRaw,
            m["confirmationMs"].long() ?: d.confirmationMs, m["openAngle"].int() ?: d.openAngle,
            m["closedAngle"].int() ?: d.closedAngle, m["buzzerEnabled"].bool() ?: d.buzzerEnabled, m["buzzerMs"].int() ?: d.buzzerMs)
    }

    fun visionConfig(value: Any?): VisionConfig? {
        val m = value.map() ?: return null
        val d = VisionConfig()
        val tiers = m["tiers"].map()?.mapNotNull { (k, v) -> (k as? String)?.let { key -> v.str()?.let { key to it } } }?.toMap()
        return VisionConfig(m["minConf"].double() ?: d.minConf, m["framesToConfirm"].int() ?: d.framesToConfirm,
            m["agreementBandPct"].double() ?: d.agreementBandPct, m["staleAfterMs"].long() ?: d.staleAfterMs,
            m["autoCloseEnabled"].bool() ?: d.autoCloseEnabled, m["lowBand"].double() ?: d.lowBand,
            m["moderateBand"].double() ?: d.moderateBand, m["highBand"].double() ?: d.highBand,
            m["criticalBand"].double() ?: d.criticalBand, VisionConfig.DEFAULT_TIERS + tiers.orEmpty(),
            m["armPersistMs"].long() ?: d.armPersistMs)
    }

    fun alerts(value: Any?): List<Alert> = value.map().orEmpty().mapNotNull { (k, v) ->
        val m = v.map() ?: return@mapNotNull null
        Alert(m["incidentId"].str() ?: (k as? String) ?: return@mapNotNull null, m["deviceId"].str() ?: return@mapNotNull null,
            m["severity"].enum<Severity>(), m["message"].str() ?: "", m["state"].str() ?: "CLOSED", m["channel"].str(),
            m["timestamp"].long() ?: 0L)
    }.sortedByDescending { it.timestamp }

    fun events(value: Any?): List<Log> = value.map().orEmpty().mapNotNull { (k, v) ->
        val m = v.map() ?: return@mapNotNull null
        Log(k as? String ?: return@mapNotNull null, m["type"].str() ?: "UNKNOWN", m["message"].str() ?: "",
            m["timestamp"].long() ?: 0L, m["deviceId"].str() ?: "", m["incidentId"].str())
    }.sortedByDescending { it.timestamp }

    fun roles(value: Any?): Map<String, Role> = value.map().orEmpty().mapNotNull { (k, v) ->
        val uid = k as? String ?: return@mapNotNull null
        role(v.map()?.get("role"))?.let { uid to it }
    }.toMap()

    /** "admin" is the Home Owner. "viewer" and the legacy "operator" are both a read-only User. */
    fun role(value: Any?): Role? = when (value.str()) {
        "admin" -> Role.admin
        "viewer", "operator" -> Role.viewer
        else -> null
    }

    /** deviceOwners: deviceId → the one owner uid. */
    fun owners(value: Any?): Map<String, String> = value.map().orEmpty().mapNotNull { (k, v) ->
        val id = k as? String ?: return@mapNotNull null
        v.str()?.let { id to it }
    }.toMap()

    /** deviceRequests/{deviceId} = { uid, email, requestedAt }, written by a device on first boot. Oldest first. */
    fun requests(value: Any?): List<DeviceRequest> = value.map().orEmpty().mapNotNull { (k, v) ->
        val m = v.map() ?: return@mapNotNull null
        DeviceRequest(k as? String ?: return@mapNotNull null, m["uid"].str() ?: return@mapNotNull null,
            m["email"].str().orEmpty(), m["requestedAt"].long() ?: 0L)
    }.sortedBy { it.requestedAt }

    // ---- writes: exactly the shapes the server validates ----

    fun write(c: Command) = mapOf("commandId" to c.commandId, "action" to c.action.name, "timestamp" to c.timestamp, "issuedBy" to c.issuedBy)

    fun write(c: Config) = mapOf("thresholdRaw" to c.thresholdRaw, "hysteresisRaw" to c.hysteresisRaw,
        "confirmationMs" to c.confirmationMs, "openAngle" to c.openAngle, "closedAngle" to c.closedAngle,
        "buzzerEnabled" to c.buzzerEnabled, "buzzerMs" to c.buzzerMs)

    fun write(v: VisionConfig) = mapOf("minConf" to v.minConf, "framesToConfirm" to v.framesToConfirm,
        "agreementBandPct" to v.agreementBandPct, "staleAfterMs" to v.staleAfterMs, "autoCloseEnabled" to v.autoCloseEnabled,
        "lowBand" to v.lowBand, "moderateBand" to v.moderateBand, "highBand" to v.highBand, "criticalBand" to v.criticalBand,
        "tiers" to v.tiers, "armPersistMs" to v.armPersistMs)
}
