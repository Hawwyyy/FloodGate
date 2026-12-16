package com.example.floodgate

import android.app.Application
import com.google.firebase.FirebaseApp

class FloodGateApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseApp.initializeApp(this)
        installRecoveryAppCheck()
        com.example.floodgate.activity.ActivityChannels.create(this)
        // Must run before any other database call. Cached values keep showing while offline;
        // freshness rules (heartbeat, vision age) label them stale rather than live.
        try {
            com.google.firebase.database.FirebaseDatabase.getInstance().setPersistenceEnabled(true)
        } catch (_: RuntimeException) {
            // Already configured (e.g. the process was re-created in tests).
        }
    }
}
