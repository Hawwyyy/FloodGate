package com.example.floodgate

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.example.floodgate.activity.ActivityDatabase
import com.example.floodgate.activity.ActivityNotifier
import com.example.floodgate.activity.ActivityPrefs
import com.example.floodgate.activity.ActivityRepository
import com.example.floodgate.activity.SystemNotifier
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import java.util.UUID

/** An Activity feed for tests: in-memory Room and throwaway preferences. Never the app's real feed. */
object TestActivity {
    val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** A throwaway DataStore file per call, so tests never share or touch the app's settings. */
    fun prefs(): ActivityPrefs = ActivityPrefs(PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("activity-test-${UUID.randomUUID()}") }))

    fun repository(notifier: (ActivityPrefs) -> ActivityNotifier = { ActivityNotifier.None }): ActivityRepository {
        val prefs = prefs()
        return ActivityRepository(ActivityDatabase.inMemory(context).dao(), prefs, notifier(prefs))
    }

    /** Posts real system notifications (permission granted by the test). */
    fun notifying(): ActivityRepository = repository { SystemNotifier(context) }
}
