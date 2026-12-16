package com.example.floodgate.activity

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.floodgate.fleet.model.FirebaseFleetRepository
import com.example.floodgate.fleet.model.FleetData
import com.example.floodgate.fleet.model.FleetRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * While the app is closed, checks the backend every 15 minutes (Android's minimum; it may run later while the
 * phone sleeps). It reads the same nodes as the console, with the signed-in user's own permissions, mirrors
 * them into the feed and lets the repository notify anything new. Read-only: it never writes to Firebase.
 * Push messages (see [FloodGateMessagingService]) cover the minutes in between once the notify function is deployed.
 */
class ActivitySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val source = sourceFactory?.invoke() ?: run {
            if (FirebaseAuth.getInstance().currentUser == null) return Result.success()
            FirebaseFleetRepository()
        }
        var latest: FleetData? = null
        val data = try {
            withTimeout(TIMEOUT_MS) { snapshot(source) { latest = it } }
        } catch (_: TimeoutCancellationException) {
            // A floodgate that never reported a status shouldn't block the rest: use what did load.
            latest?.takeIf { it.session?.role != null && it.devicesLoaded && it.alertsLoaded && it.eventsLoaded }
                ?: run { withContext(Dispatchers.Main) { source.stop() }; return Result.retry() }
        } ?: run { withContext(Dispatchers.Main) { source.stop() }; return Result.success() } // no account or no role
        val now = withContext(Dispatchers.Main) { source.serverTime().also { source.stop() } }
        (repositoryFactory?.invoke() ?: ActivityRepository.get(applicationContext)).ingest(data, now)
        return Result.success()
    }

    /** Waits for one complete snapshot: role, devices, alerts and events loaded, and each device's status. */
    private suspend fun snapshot(source: FleetRepository, seen: (FleetData) -> Unit): FleetData? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            source.observe({ d ->
                seen(d)
                val roleKnown = d.session?.roleLoaded == true
                if (roleKnown && d.session?.role == null) { if (cont.isActive) cont.resume(null); return@observe }
                val complete = roleKnown && d.devicesLoaded && d.alertsLoaded && d.eventsLoaded && d.devices.all { it.status != null }
                if (complete && cont.isActive) cont.resume(d)
            }, { if (cont.isActive) cont.resume(null) })
        }
    }

    companion object {
        const val WORK = "activity-sync"
        private const val TIMEOUT_MS = 45_000L
        /** Tests replace the Firebase source with a fake. */
        @Volatile internal var sourceFactory: (() -> FleetRepository)? = null
        /** Tests replace the app's feed with an in-memory one. */
        @Volatile internal var repositoryFactory: (() -> ActivityRepository)? = null
    }
}

/** Starts and stops background delivery with the signed-in session. */
class SystemSessionHooks(private val context: Context) : SessionHooks {
    override fun signedIn() {
        val request = PeriodicWorkRequestBuilder<ActivitySyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(ActivitySyncWorker.WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(PUSH_TOPIC) }
    }

    override fun signedOut() {
        WorkManager.getInstance(context).cancelUniqueWork(ActivitySyncWorker.WORK)
        runCatching { FirebaseMessaging.getInstance().unsubscribeFromTopic(PUSH_TOPIC) }
    }

    companion object {
        /** The notify Cloud Function (cloud/notifications) sends every alert and event to this topic. */
        const val PUSH_TOPIC = "floodgate-activity"
    }
}
