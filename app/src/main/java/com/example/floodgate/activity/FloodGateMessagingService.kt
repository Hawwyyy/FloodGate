package com.example.floodgate.activity

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import java.util.concurrent.TimeUnit
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking

/**
 * Receives the data messages sent by the notify function. They wake the app even when it is closed; each one
 * becomes a feed row through the same rules and ids as the synced copy, so it is announced once.
 */
class FloodGateMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        PushHandler.handle(applicationContext, message.data)
    }

    override fun onNewToken(token: String) {
        // Delivery is by topic, so the token needs no server-side registration.
        runBlocking { ActivityPrefs.get(applicationContext).setPushToken(token) }
    }
}

object PushHandler {
    /**
     * Returns true when the message produced a new row. Ignored while signed out: the feed belongs to an account.
     * Pushes go to one topic for every phone, so a message about a floodgate this account doesn't own is dropped.
     */
    fun handle(context: Context, data: Map<String, String>, requireSession: Boolean = true): Boolean {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (requireSession && uid == null) return false
        val event = ActivityEvents.fromPush(data) ?: return false
        if (requireSession && event.deviceId != null && !ownedBy(event.deviceId, uid!!)) return false
        return runBlocking { ActivityRepository.get(context).receive(event) }
    }

    /** Tests replace the ownership lookup. Success(null) means nobody owns it; a failure means "couldn't tell". */
    @Volatile internal var ownerOf: (String) -> Result<String?> = { id ->
        runCatching {
            Tasks.await(FirebaseDatabase.getInstance().getReference("deviceOwners").child(id).get(), 5, TimeUnit.SECONDS).value as? String
        }
    }

    /**
     * deviceOwners/{id} must be this account. When the lookup fails (no network, timeout) the alert is kept: missing
     * a flood warning for your own gate is worse than an occasional stray one.
     */
    private fun ownedBy(deviceId: String, uid: String): Boolean = ownerOf(deviceId).fold({ it == uid }, { true })
}
