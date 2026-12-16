package com.example.floodgate.activity

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.example.floodgate.fleet.model.FleetData
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Every app setting lives in one DataStore ("settings"). The first read moves the earlier SharedPreferences
 * file ("activity") across, so nobody's switches reset on update.
 */
private val Context.settingsStore by preferencesDataStore("settings",
    produceMigrations = { listOf(SharedPreferencesMigration(it, "activity")) })

object SettingsStore {
    fun get(context: Context): DataStore<Preferences> = context.applicationContext.settingsStore
}

/** Notification switches and one-time flags. Reads are flows; writes return at once and persist in the background. */
class ActivityPrefs(private val store: DataStore<Preferences>,
                    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    private val data: Flow<Preferences> = store.data.catch { emit(emptyPreferences()) }

    private fun <T> state(initial: T, read: (Preferences) -> T): StateFlow<T> = data.map(read).stateIn(scope, SharingStarted.Eagerly, initial)

    /** Per notification type (channel). All on by default; the channels themselves set how loud each is. */
    val enabled: StateFlow<Map<ActivitySeverity, Boolean>> =
        state(ActivitySeverity.values().associateWith { true }) { p -> ActivitySeverity.values().associateWith { p[key(it)] != false } }

    suspend fun isEnabled(s: ActivitySeverity) = data.first()[key(s)] != false
    fun setEnabled(s: ActivitySeverity, on: Boolean): Job = scope.launch { store.edit { it[key(s)] = on } }

    /** The first complete sync has run; everything it found was history, not news. */
    suspend fun isSeeded() = data.first()[SEEDED] == true
    suspend fun setSeeded(v: Boolean) { store.edit { it[SEEDED] = v } }

    /** The user chose "Not now" on the permission card in the feed. Settings still offers it. */
    val promptDismissed: StateFlow<Boolean> = state(false) { it[PROMPT_DISMISSED] == true }
    fun dismissPrompt(): Job = scope.launch { store.edit { it[PROMPT_DISMISSED] = true } }

    /** The system permission dialog has been shown at least once (after that, a denial may be permanent). */
    val permissionRequested: StateFlow<Boolean> = state(false) { it[PERMISSION_REQUESTED] == true }
    fun markPermissionRequested(): Job = scope.launch { store.edit { it[PERMISSION_REQUESTED] = true } }

    /** The latest FCM registration token. Kept for diagnostics; delivery uses a topic, so nothing is uploaded. */
    suspend fun setPushToken(token: String) { store.edit { it[PUSH_TOKEN] = token } }

    /** Display: show water levels as a percentage rather than the raw sensor value. */
    val waterPercent: StateFlow<Boolean> = state(false) { it[WATER_PERCENT] == true }
    fun setWaterPercent(on: Boolean): Job = scope.launch { store.edit { it[WATER_PERCENT] = on } }

    suspend fun reset() { store.edit { it.remove(SEEDED) } }

    private fun key(s: ActivitySeverity) = booleanPreferencesKey("notify_${s.name.lowercase()}")

    companion object {
        // Same key names as the old SharedPreferences file, so the migration carries them over unchanged.
        private val SEEDED = booleanPreferencesKey("seeded")
        private val PROMPT_DISMISSED = booleanPreferencesKey("prompt_dismissed")
        private val PERMISSION_REQUESTED = booleanPreferencesKey("permission_requested")
        private val PUSH_TOKEN = stringPreferencesKey("push_token")
        private val WATER_PERCENT = booleanPreferencesKey("water_percent")

        @Volatile private var instance: ActivityPrefs? = null
        fun get(context: Context): ActivityPrefs = instance ?: synchronized(this) {
            instance ?: ActivityPrefs(SettingsStore.get(context)).also { instance = it }
        }
    }
}

/** Background work tied to the signed-in session: periodic checks and push subscription. */
interface SessionHooks {
    fun signedIn()
    fun signedOut()
    object None : SessionHooks { override fun signedIn() {}; override fun signedOut() {} }
}

/**
 * The Activity feed's single source of truth: a Room table fed by the live Firebase listener while the console
 * is open, by [ActivitySyncWorker] in the background, and by push messages. Every source goes through
 * [ingest] or [receive], which insert new ids only and notify each new row at most once.
 */
class ActivityRepository(
    private val dao: ActivityDao,
    val prefs: ActivityPrefs,
    private val notifier: ActivityNotifier,
    private val session: SessionHooks = SessionHooks.None,
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    val feed: Flow<List<ActivityEvent>> = dao.feed()
    val unread: Flow<Int> = dao.unreadCount()
    private val lock = Mutex()
    private var lastPrune = 0L

    /** Mirrors one snapshot of the backend into the feed. Safe to call on every update; only changes insert rows. */
    suspend fun ingest(data: FleetData, now: Long) = withContext(io) {
        lock.withLock {
            val seeding = !prefs.isSeeded()
            // The first sync must see alerts, events and devices together, or half of history would look like news.
            if (seeding && !(data.devicesLoaded && data.alertsLoaded && data.eventsLoaded)) return@withLock
            // Activity covers only the floodgates linked to this account. Rows saved for any other one (from before
            // ownership, or a floodgate since unlinked) are removed, with their notifications.
            if (data.devicesLoaded) {
                val owned = data.devices.map { it.id }
                val stale = dao.otherDevices(owned)
                if (stale.isNotEmpty()) {
                    stale.forEach { runCatching { notifier.cancel(it) } }
                    dao.delete(stale.map { it.id })
                }
                dao.dropOtherWatches(owned)
            }
            val watches = dao.watches().associateBy { it.deviceId }
            val derived = data.devices.map { d ->
                ActivityEvents.derive(d, watches[d.id], now, data.connected, data.alerts.filter { it.deviceId == d.id })
            }
            val rows = data.alerts.map(ActivityEvents::fromAlert) + data.events.map(ActivityEvents::fromLog) + derived.flatMap { it.first }
            val fresh = insert(rows, now, history = seeding)
            val changed = derived.map { it.second }.filter { it != watches[it.deviceId] }
            if (changed.isNotEmpty()) dao.saveWatches(changed)
            if (seeding) prefs.setSeeded(true)
            deliver(fresh)
            if (now - lastPrune > PRUNE_EVERY_MS) { dao.prune(now - KEEP_MS); lastPrune = now }
        }
    }

    /** A single row from a push message or the debug sample trigger. Returns false when it was already known. */
    suspend fun receive(event: ActivityEvent, now: Long = System.currentTimeMillis()): Boolean = withContext(io) {
        lock.withLock {
            val fresh = insert(listOf(event), now, history = false)
            deliver(fresh)
            fresh.isNotEmpty()
        }
    }

    private suspend fun insert(rows: List<ActivityEvent>, now: Long, history: Boolean): List<ActivityEvent> {
        if (rows.isEmpty()) return emptyList()
        val prepared = rows.distinctBy { it.id }.map { e ->
            when {
                history -> e.copy(isRead = true, notified = true)
                now - e.timestamp > ActivityEvents.NOTIFY_WINDOW_MS -> e.copy(notified = true)
                else -> e
            }
        }
        val result = dao.insertNew(prepared)
        return prepared.filterIndexed { i, _ -> result[i] != -1L }.filter { !it.notified }
    }

    private suspend fun deliver(fresh: List<ActivityEvent>) {
        if (fresh.isEmpty()) return
        // Marked first: if posting throws, the row is still never announced twice.
        dao.markNotified(fresh.map { it.id })
        // Types switched off in Settings stay in the feed, silently.
        val wanted = fresh.filter { prefs.isEnabled(it.severity) }
        if (wanted.isNotEmpty()) runCatching { notifier.post(wanted) }
    }

    suspend fun setRead(id: String, read: Boolean = true) = withContext(io) {
        dao.setRead(id, read)
        if (read) dao.find(id)?.let { notifier.cancel(it) }
    }

    suspend fun markAllRead() = withContext(io) { dao.markAllRead(); notifier.cancelAll() }

    suspend fun dismiss(id: String) = withContext(io) {
        dao.find(id)?.let { notifier.cancel(it) }
        dao.dismiss(id)
    }

    suspend fun restore(id: String) = withContext(io) { dao.restore(id) }

    fun signedIn() = session.signedIn()

    /**
     * Another account may sign in next: its feed starts empty and seeds afresh. Runs on the repository's own
     * scope, so leaving the console (which sign-out does) can't cut it short.
     */
    fun signOut(): Job = scope.launch {
        session.signedOut()
        notifier.cancelAll()
        lock.withLock { dao.clearEvents(); dao.clearWatches(); prefs.reset() }
    }

    /** Settings → Advanced: empties the feed on this phone. The next sync re-reads the server's history as read. */
    fun clearSaved(): Job = scope.launch {
        notifier.cancelAll()
        lock.withLock { dao.clearEvents(); dao.clearWatches(); prefs.reset() }
    }

    private val scope = CoroutineScope(SupervisorJob() + io)

    companion object {
        private const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
        private const val PRUNE_EVERY_MS = 60 * 60 * 1000L

        @Volatile private var instance: ActivityRepository? = null

        fun get(context: Context): ActivityRepository = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val prefs = ActivityPrefs.get(app)
                ActivityRepository(ActivityDatabase.get(app).dao(), prefs, SystemNotifier(app), SystemSessionHooks(app))
            }.also { instance = it }
        }
    }
}
