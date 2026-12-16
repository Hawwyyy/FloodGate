package com.example.floodgate

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.floodgate.activity.*
import com.example.floodgate.fleet.model.*
import com.example.floodgate.ui.dashboard.DashboardScreen
import com.example.floodgate.ui.theme.FloodGateTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Sample events of each severity through the real pipeline: Room, the system notifier and its channels, the
 * background worker and the deep link. The backend is [FakeFleetRepository]; nothing touches Firebase.
 */
class ActivityNotificationsInstrumentedTest {
    @get:Rule val ui = createComposeRule()
    private val context = TestActivity.context
    private val nm get() = context.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        ActivityChannels.create(context)
        nm.cancelAll()
        ActivityDeepLink.consume()
    }

    @After fun tearDown() {
        nm.cancelAll()
        ActivitySyncWorker.sourceFactory = null
        ActivitySyncWorker.repositoryFactory = null
    }

    private fun ours() = nm.activeNotifications.filter { it.tag == SystemNotifier.TAG && it.id != SystemNotifier.SUMMARY_ID }

    private fun sample(severity: String, at: Long = System.currentTimeMillis()) =
        ActivityEvents.fromPush(com.example.floodgate.activity.SampleEventReceiver.samplePayload(severity, "floodgate_01", at))!!

    private fun seeded(): ActivityRepository = TestActivity.notifying().also { r ->
        runBlocking { r.ingest(FakeFleetRepository().data, System.currentTimeMillis()) }
        assertTrue("first sync is history, never announced", ours().isEmpty())
    }

    @Test fun eachSeverityAppearsInTheFeedAndAsANotification() {
        val repo = seeded()
        val now = System.currentTimeMillis()
        val events = listOf(sample("CRITICAL", now), sample("WARNING", now + 1), sample("INFO", now + 2))
        runBlocking { events.forEach { assertTrue(repo.receive(it)) } }

        val feed = runBlocking { repo.feed.first() }
        events.forEach { e -> assertTrue("${e.id} in feed", feed.any { it.id == e.id && !it.isRead }) }
        assertEquals(3, runBlocking { repo.unread.first() })

        val posted = ours()
        assertEquals(3, posted.size)
        val channels = posted.map { it.notification.channelId }.toSet()
        assertEquals(setOf(ActivityChannels.CRITICAL, ActivityChannels.WARNINGS, ActivityChannels.UPDATES), channels)
        assertTrue(posted.all { it.notification.group == SystemNotifier.GROUP })
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel(ActivityChannels.CRITICAL).importance)
        assertTrue(nm.getNotificationChannel(ActivityChannels.CRITICAL).shouldVibrate())
        assertEquals(NotificationManager.IMPORTANCE_LOW, nm.getNotificationChannel(ActivityChannels.UPDATES).importance)

        // The console shows them: unread badge on the nav icon and the rows in Activity.
        ui.setContent {
            FloodGateTheme { DashboardScreen("tester@example.com", {}, FakeFleetRepository(), repo, askForNotifications = false) }
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("nav_badge", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasText("3") and hasAnyAncestor(hasTestTag("nav_badge")), useUnmergedTree = true).assertExists()
        // Home's bell carries the same count, and opens Activity.
        ui.onNode(hasText("3") and hasAnyAncestor(hasTestTag("home_badge")), useUnmergedTree = true).assertExists()
        ui.onNodeWithTag("home_alerts").assertContentDescriptionEquals("Activity, 3 unread")
        java.io.File(context.filesDir, "fleet").apply { mkdirs() }.resolve("home-badge.png").outputStream().use {
            ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNodeWithTag("home_alerts").performClick()
        ui.onNodeWithTag("activity_screen").assertExists()
        ui.onNodeWithText("Sample: water confirmed at floodgate_01.").assertExists()
        ui.onNodeWithText("Sample: the water sensor and the camera disagree.").assertExists()
        ui.onNodeWithText("Sample: the gate was closed manually.").assertExists()
    }

    @Test fun goingCriticalOnHomeAddsAnActivityRowAndNotifies() {
        val repo = seeded()
        val fleet = FakeFleetRepository()
        ui.setContent { FloodGateTheme { DashboardScreen("tester@example.com", {}, fleet, repo, askForNotifications = false) } }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("status_hero").fetchSemanticsNodes().isNotEmpty() }
        // No server alert: only the probe's own flag turns Home critical.
        ui.runOnIdle { fleet.update("floodgate_01") { it.copy(status = it.status!!.copy(waterDetected = true)) } }
        ui.waitUntil(5_000) { runBlocking { repo.feed.first() }.any { it.type == ActivityType.RISK_CRITICAL && it.deviceId == "floodgate_01" } }
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Critical")
        val row = runBlocking { repo.feed.first() }.single { it.type == ActivityType.RISK_CRITICAL && it.deviceId == "floodgate_01" }
        assertFalse(row.isRead)
        ui.waitUntil(5_000) { ours().any { it.notification.channelId == ActivityChannels.CRITICAL } }
        ui.onNodeWithTag("home_alerts").performClick()
        ui.onNodeWithText("Front gate is critical").assertExists()
        ui.onNodeWithText("The water sensor detects water.").assertExists()
    }

    @Test fun rowsForAFloodgateNotLinkedToTheAccountAreRemoved() {
        val repo = seeded()
        val now = System.currentTimeMillis()
        val other = ActivityEvents.fromPush(com.example.floodgate.activity.SampleEventReceiver.samplePayload("CRITICAL", "floodgate_09", now))!!
        val mine = sample("WARNING", now + 1)
        runBlocking { assertTrue(repo.receive(other)); assertTrue(repo.receive(mine)) }
        assertEquals(2, ours().size)
        runBlocking { repo.ingest(FakeFleetRepository().data, now + 2) }
        val feed = runBlocking { repo.feed.first() }
        assertTrue(feed.none { it.deviceId == "floodgate_09" })
        assertTrue(feed.any { it.id == mine.id })
        assertEquals(1, ours().size)
    }

    @Test fun neverTwiceAndRepeatsShareOneNotification() {
        val repo = seeded()
        val now = System.currentTimeMillis()
        val first = ActivityEvents.fromAlert(Alert("inc_7", "floodgate_01", Severity.MODERATE, "Rising", "ACTIVE", null, now))
        runBlocking {
            assertTrue(repo.receive(first))
            assertFalse("same id again is ignored", repo.receive(first))
            // Escalation of the same incident: a new row, but the same notification, updated with a count.
            assertTrue(repo.receive(ActivityEvents.fromAlert(Alert("inc_7", "floodgate_01", Severity.HIGH, "Confirmed", "ACTIVE", null, now + 1))))
            assertTrue(repo.receive(ActivityEvents.fromLog(Log("k7", "INCIDENT_OPENED", "Opened", now + 2, "floodgate_01", "inc_7"))))
        }
        val posted = ours()
        assertEquals(1, posted.size)
        assertEquals(3, posted.single().notification.number)
        // Mirroring the same alert from Firebase later doesn't announce it again.
        val data = FakeFleetRepository().data.let { it.copy(alerts = it.alerts + Alert("inc_7", "floodgate_01", Severity.HIGH, "Confirmed", "ACTIVE", null, now + 1)) }
        nm.cancelAll()
        runBlocking { repo.ingest(data, now + 3) }
        assertTrue(ours().isEmpty())
    }

    @Test fun aSwitchedOffTypeStaysInTheFeedWithoutANotification() {
        val repo = seeded()
        runBlocking { repo.prefs.setEnabled(ActivitySeverity.INFO, false).join() }
        val e = sample("INFO")
        runBlocking { assertTrue(repo.receive(e)) }
        assertTrue(ours().isEmpty())
        assertTrue(runBlocking { repo.feed.first() }.any { it.id == e.id })
    }

    @Test fun backgroundCheckNotifiesWithTheAppClosed() {
        // No activity or composition: only the worker, as when WorkManager wakes the process.
        val backend = FakeFleetRepository()
        val repo = TestActivity.notifying()
        ActivitySyncWorker.sourceFactory = { backend }
        ActivitySyncWorker.repositoryFactory = { repo }
        val worker = TestListenableWorkerBuilder<ActivitySyncWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
        assertTrue("first run seeds quietly", ours().isEmpty())

        backend.set { it.copy(alerts = it.alerts + Alert("inc_bg", "floodgate_01", Severity.CRITICAL, "Water at the door.", "ACTIVE", null, backend.now)) }
        backend.update("floodgate_02") { d -> d.copy(status = d.status?.copy(lastSeen = backend.now - 60_000)) }
        assertEquals(ListenableWorker.Result.success(), runBlocking { TestListenableWorkerBuilder<ActivitySyncWorker>(context).build().doWork() })
        val posted = ours()
        assertTrue(posted.any { it.notification.channelId == ActivityChannels.CRITICAL })
        assertTrue("floodgate_02 went quiet", posted.any { it.notification.channelId == ActivityChannels.WARNINGS })
        val feed = runBlocking { repo.feed.first() }
        assertTrue(feed.any { it.type == ActivityType.DEVICE_OFFLINE && it.deviceId == "floodgate_02" })
    }

    @Test fun notificationTapOpensTheEventAndMarksItRead() {
        val repo = seeded()
        val e = sample("CRITICAL")
        runBlocking { repo.receive(e) }
        // The tap's intent, as the notification carries it, handed over the way MainActivity does.
        assertTrue(ActivityDeepLink.handle(SystemNotifier.openIntent(context, e)))
        assertEquals(e.id, ActivityDeepLink.pending.value?.eventId)
        ui.setContent {
            FloodGateTheme { DashboardScreen("tester@example.com", {}, FakeFleetRepository(), repo, askForNotifications = false) }
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("activity_screen").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("activity_${e.id}").assertIsDisplayed()
        ui.waitUntil(5_000) { runBlocking { repo.feed.first() }.first { it.id == e.id }.isRead }
        assertEquals(null, ActivityDeepLink.pending.value)
    }
}
