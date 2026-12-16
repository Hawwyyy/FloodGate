package com.example.floodgate

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.floodgate.fleet.model.*
import com.example.floodgate.fleet.view.FleetDashboard
import com.example.floodgate.fleet.view.FleetTab
import com.example.floodgate.fleet.view.rememberActivityViewModel
import com.example.floodgate.ui.theme.FloodGateDashboardBackground
import com.example.floodgate.ui.theme.FloodGateTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The live console rendered against [FakeFleetRepository]. No Firebase reads or writes. */
class FleetDashboardInstrumentedTest {
    @get:Rule val ui = createComposeRule()
    private val activity = TestActivity.repository()

    private fun show(repo: FakeFleetRepository, initial: FleetTab = FleetTab.HOME, width: Int? = null, height: Int? = null,
                     fontScale: Float? = null, dark: Boolean = false) {
        ui.setContent {
            var tab by remember { mutableStateOf(initial) }
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale ?: base.fontScale)) {
                FloodGateTheme(darkTheme = dark) {
                    val size = if (width != null && height != null) Modifier.requiredSize(width.dp, height.dp) else Modifier.fillMaxSize()
                    Box(size.background(FloodGateDashboardBackground)) {
                        FleetDashboard(tab, { tab = it }, repo, onSignOut = {}, activity = rememberActivityViewModel(activity),
                            askForNotifications = false)
                    }
                }
            }
        }
    }

    /** Compose 1.5 keeps a removed lazy item in the semantics tree for reuse, unplaced; only placed nodes are on screen. */
    private fun onScreen(tag: String) = ui.onAllNodesWithTag(tag).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

    private fun shot(name: String) {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "fleet").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun homeOwnerSendsCommandAndSeesAcknowledgement() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Safe")
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true).assertTextEquals("All clear")
        ui.onNodeWithTag("water_level", useUnmergedTree = true).assertTextEquals("12%")
        ui.onNodeWithTag("water_where", useUnmergedTree = true).assertTextEquals("45% of the way to the alarm line")
        shot("home")
        // An open gate under automatic control offers one main command: close it.
        ui.onNodeWithTag("gate_close").performScrollTo().performClick()
        ui.onNodeWithTag("fleet_confirm").performClick()
        assertEquals(listOf("floodgate_01" to Action.CLOSE), repo.sent)
        ui.onNodeWithTag("ack_line", useUnmergedTree = true).assertTextEquals("Close gate: waiting for the gate to respond…")
        ui.onNodeWithTag("gate_close").assertIsNotEnabled()
        shot("home-pending")
        ui.runOnIdle { repo.acknowledge("floodgate_01") }
        ui.onNodeWithTag("ack_line", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithTag("gate_position", useUnmergedTree = true).assertTextEquals("Gate closed")
        // Once closed, the main command flips to opening it again.
        ui.onNodeWithTag("gate_open").assertIsEnabled()
    }

    @Test fun secondaryCommandsLiveInTheOverflowMenu() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("gate_auto").assertDoesNotExist()
        ui.onNodeWithTag("gate_more").performScrollTo().performClick()
        // Already automatic, so that entry is the current one and can't be sent again.
        ui.onNodeWithTag("gate_auto").assertIsNotEnabled()
        ui.onNodeWithTag("gate_open").assertIsNotEnabled() // already open
    }

    @Test fun activeAlertShowsOnceWithOneAction() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("active_alert").assertDoesNotExist()
        // The other floodgate has an active HIGH alert: its row says so, and selecting it shows the alert.
        ui.onNodeWithTag("gate_row_floodgate_02").performScrollTo().performClick()
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Critical")
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true).assertTextEquals("High alert is active at Garage.")
        ui.onNodeWithTag("active_alert").assertExists()
        ui.onNodeWithText("Water confirmed at floodgate_02.").assertExists()
        shot("home-alert")
        ui.onNodeWithTag("alert_view").performClick()
        ui.onNodeWithTag("activity_unread").assertExists()
    }

    @Test fun darkModeRendersTheSameHierarchy() {
        show(FakeFleetRepository(), dark = true)
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Safe")
        shot("home-dark")
        ui.onNodeWithTag("gate_row_floodgate_02").performScrollTo()
        shot("home-dark-lower")
    }

    @Test fun pullToRefreshReconnects() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("fleet_home").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 400) }
        ui.waitUntil(3_000) { repo.reconnects > 0 }
        // TalkBack gets the same as a named action.
        // The spinner holds until fresh data lands (at most 4 s), then a second refresh is accepted.
        ui.waitUntil(6_000) { ui.onAllNodesWithTag("refresh_indicator").fetchSemanticsNodes().isEmpty() }
        val before = repo.reconnects
        val actions = ui.onNodeWithTag("fleet_home").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
        ui.runOnIdle { actions.first { it.label == "Refresh" }.action() }
        ui.waitUntil(3_000) { repo.reconnects > before }
    }

    @Test fun viewerCannotCommand() {
        val repo = FakeFleetRepository(Role.viewer)
        show(repo)
        ui.onNodeWithTag("gate_close").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Read-only access. Only the Home Owner can control the gate.").assertExists()
        shot("home-viewer")
    }

    @Test fun viewerSettingsAreLocked() {
        show(FakeFleetRepository(Role.viewer), FleetTab.SETTINGS)
        ui.onNodeWithTag("profile_role", useUnmergedTree = true).assertTextEquals("User")
        ui.onNodeWithTag("vc_autoclose").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithTag("cfg_buzzer").assertIsNotEnabled()
        ui.onAllNodesWithText("Only the Home Owner can change this", useUnmergedTree = true).assertCountEquals(2)
        ui.onNodeWithTag("settings_advanced").performScrollTo().performClick()
        ui.onAllNodesWithTag("locked_note").onFirst().assertExists()
        ui.onNodeWithTag("save_config").assertDoesNotExist()
        ui.onNodeWithTag("users_card").assertDoesNotExist()
    }

    @Test fun settingsMainPageHidesTechnicalItems() {
        show(FakeFleetRepository(Role.admin), FleetTab.SETTINGS)
        shot("settings-main")
        // Raw ids, calibration and role management live behind Advanced.
        listOf("cfg_threshold", "vc_minconf", "users_card", "copy_uid").forEach { ui.onNodeWithTag(it).assertDoesNotExist() }
        ui.onNodeWithText("Environment").assertDoesNotExist()
        ui.onNodeWithTag("settings_advanced").performScrollTo().performClick()
        ui.onNodeWithTag("copy_uid").performScrollTo().assertExists()
        shot("settings-advanced")
        ui.onNodeWithContentDescription("Back").performScrollTo().performClick()
        ui.onNodeWithTag("settings_screen").assertExists()
    }

    @Test fun settingsFitASmallPhoneWithLargeText() {
        show(FakeFleetRepository(Role.admin), FleetTab.SETTINGS, width = 320, height = 640, fontScale = 1.5f)
        ui.onNodeWithTag("cfg_buzzer").performScrollTo().assertIsDisplayed()
        shot("settings-small-top")
        ui.onNodeWithTag("profile_role", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        shot("settings-small-account")
        ui.onNodeWithTag("sign_out").performScrollTo().assertIsDisplayed()
    }

    @Test fun adminSwitchesSaveInstantlyAndAutoCloseOffAsksFirst() {
        val repo = FakeFleetRepository(Role.admin)
        show(repo, FleetTab.SETTINGS)
        // The whole row is the switch.
        ui.onNodeWithTag("cfg_buzzer").performScrollTo().assertIsOn().performClick()
        assertEquals(false, repo.savedConfigs.last().buzzerEnabled)
        ui.onNodeWithTag("cfg_buzzer").assertIsOff()
        // Turning protection off is confirmed; cancelling leaves it on.
        ui.onNodeWithTag("vc_autoclose").assertIsOn().performClick()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithTag("vc_autoclose").assertIsOn()
        ui.onNodeWithTag("vc_autoclose").performClick()
        ui.onNodeWithTag("autoclose_confirm").performClick()
        assertEquals(false, repo.data.devices.first().visionConfig?.autoCloseEnabled)
        ui.onNodeWithTag("vc_autoclose").assertIsOff()
        // Turning it back on needs no confirmation.
        ui.onNodeWithTag("vc_autoclose").performClick()
        assertEquals(true, repo.data.devices.first().visionConfig?.autoCloseEnabled)
    }

    @Test fun signOutAsksFirst() {
        var signedOut = false
        ui.setContent { FloodGateTheme { FleetDashboard(FleetTab.SETTINGS, {}, FakeFleetRepository(), onSignOut = { signedOut = true },
            activity = rememberActivityViewModel(activity), askForNotifications = false) } }
        ui.onNodeWithTag("sign_out").performScrollTo().performClick()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(false, signedOut)
        ui.onNodeWithTag("sign_out").performClick()
        ui.onNodeWithTag("sign_out_confirm").performClick()
        assertEquals(true, signedOut)
    }

    @Test fun adminSavesConfigAndManagesUsers() {
        val repo = FakeFleetRepository(Role.admin)
        show(repo, FleetTab.SETTINGS)
        ui.onNodeWithTag("settings_advanced").performScrollTo().performClick()
        ui.onNodeWithTag("cfg_threshold").performScrollTo().performTextReplacement("2500")
        ui.onNodeWithTag("save_config").performScrollTo().performClick()
        assertEquals(2500, repo.savedConfigs.last().thresholdRaw)
        ui.onNodeWithTag("users_card").performScrollTo().assertExists()
        shot("settings-admin")
    }

    @Test fun homeOwnerAddsAUserAndRemovesThem() {
        val repo = FakeFleetRepository(Role.admin)
        show(repo, FleetTab.SETTINGS)
        ui.onNodeWithTag("settings_advanced").performScrollTo().performClick()
        ui.onNodeWithTag("user_email").performScrollTo().performTextInput("family@example.com")
        ui.onNodeWithTag("user_password").performScrollTo().performTextInput("secret12")
        ui.onNodeWithTag("add_user").performScrollTo().performClick()
        assertEquals(listOf("family@example.com"), repo.addedUsers)
        assertEquals(Role.viewer, repo.data.users["uid_1_user"])
        ui.onNodeWithText("Added family@example.com as a User.", useUnmergedTree = true).assertExists()
        ui.onAllNodesWithText("User", useUnmergedTree = true).onFirst().assertExists()
        // Removing access asks first.
        ui.onNodeWithTag("revoke_uid_1_user").performScrollTo().performClick()
        ui.onNodeWithTag("revoke_confirm").performClick()
        assertNull(repo.data.users["uid_1_user"])
        // Nothing on the screen names the old roles.
        listOf("Operator", "operator", "Viewer", "viewer", "Admin").forEach { ui.onAllNodesWithText(it, substring = true).assertCountEquals(0) }
    }

    @Test fun homeOwnerLinksAndUnlinksDevices() {
        val repo = FakeFleetRepository(Role.admin)
        show(repo, FleetTab.DEVICES)
        ui.onNodeWithTag("add_floodgate").performScrollTo().performClick()
        // Someone else's floodgate is refused.
        ui.onNodeWithTag("link_id").performTextInput("floodgate_07")
        ui.onNodeWithTag("link_confirm").performClick()
        ui.onNodeWithTag("link_error", useUnmergedTree = true).assertTextEquals("This device is already linked to another account.")
        // An id that isn't registered is refused.
        ui.onNodeWithTag("link_id").performTextReplacement("floodgate_99")
        ui.onNodeWithTag("link_confirm").performClick()
        ui.onNodeWithTag("link_error", useUnmergedTree = true).assertTextEquals("No floodgate with that device ID exists.")
        // An unowned one is linked and appears.
        ui.onNodeWithTag("link_id").performTextReplacement("floodgate_05")
        ui.onNodeWithTag("link_confirm").performClick()
        ui.onNodeWithTag("device_card_floodgate_05").performScrollTo().assertExists()
        assertEquals("me", repo.data.owners["floodgate_05"])
        // Unlinking all three leaves the empty state.
        listOf("floodgate_01", "floodgate_02", "floodgate_05").forEach { id ->
            ui.onNodeWithTag("unlink_$id").performScrollTo().performClick()
            ui.onNodeWithTag("unlink_confirm").performClick()
        }
        assertTrue(repo.data.owners.keys == setOf("floodgate_07"))
        ui.onNodeWithText("No devices linked to this account yet.").assertExists()
        shot("devices-empty")
    }

    @Test fun closingGateShowsACountdown() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("close_countdown", useUnmergedTree = true).assertDoesNotExist()
        // Water on the probe, 1.2 s into the 5 s confirmation window: 4 s to go.
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(confirmingSince = repo.now - 1_200)) } }
        ui.onNodeWithTag("close_countdown", useUnmergedTree = true).assertContentDescriptionEquals(
            "Gate closes in 4 seconds. Water is on the probe. Checking it isn't a splash.")
        shot("home-countdown")
        // Once the close is issued there is no number, just "closing now".
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(confirmingSince = 0, waterDetected = true),
            decision = Decision(DecisionState.CLOSING, Severity.HIGH, "inc_9", timestamp = repo.now)) } }
        ui.onNodeWithTag("close_countdown", useUnmergedTree = true).assertContentDescriptionEquals("Gate closing now. Keep the doorway clear.")
        shot("home-closing")
        // Closed: the strip goes away.
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(gatePosition = Position.CLOSED),
            decision = Decision(DecisionState.CLOSED, Severity.HIGH, "inc_9", timestamp = repo.now)) } }
        ui.waitUntil(3_000) { ui.onAllNodesWithTag("close_countdown", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun approvingADeviceBindsItWithoutLinkingIt() {
        val repo = FakeFleetRepository(Role.admin)
        repo.set { it.copy(requests = listOf(DeviceRequest("fg_a1b2c3d4e5f6", "dev_uid", "fg_a1b2c3d4e5f6@floodgate.local", repo.now))) }
        show(repo, FleetTab.DEVICES)
        ui.onNodeWithTag("approve_fg_a1b2c3d4e5f6").performScrollTo().performClick()
        ui.onNodeWithTag("approve_name").performTextInput("Side gate")
        ui.onNodeWithTag("approve_confirm").performClick()
        assertEquals("dev_uid", repo.approved.single().first.uid)
        assertEquals("Side gate", repo.approved.single().second.name)
        assertTrue(repo.data.index.any { it.id == "fg_a1b2c3d4e5f6" })
        assertNull(repo.data.owners["fg_a1b2c3d4e5f6"])
        ui.onNodeWithTag("device_card_fg_a1b2c3d4e5f6").assertDoesNotExist()
        assertFalse(onScreen("request_fg_a1b2c3d4e5f6"))
    }

    @Test fun userSeesNoOwnershipOrUserControls() {
        val repo = FakeFleetRepository(Role.viewer)
        repo.set { it.copy(requests = listOf(DeviceRequest("fg_a1b2c3d4e5f6", "dev_uid", "x@floodgate.local", repo.now))) }
        show(repo, FleetTab.DEVICES)
        listOf("add_floodgate", "register_floodgate", "unlink_floodgate_01", "approve_fg_a1b2c3d4e5f6").forEach {
            ui.onNodeWithTag(it).assertDoesNotExist()
        }
        ui.runOnIdle { repo.set { it.copy(devices = emptyList()) } }
        ui.onNodeWithText("No devices linked to this account yet.").assertExists()
        ui.onNodeWithText("Only the Home Owner can link floodgates.").assertExists()
    }

    @Test fun offlineDeviceShowsBannerAndBlocksCommands() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(lastSeen = repo.now - 25_000)) } }
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Offline")
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true).assertTextContains("No signal from Front gate since", substring = true)
        ui.onNodeWithTag("water_trend", useUnmergedTree = true).assertTextEquals("Last known")
        ui.onNodeWithTag("gate_close").performScrollTo().assertIsNotEnabled()
        shot("home-offline")
        ui.runOnIdle { repo.set { it.copy(connected = false) } }
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true)
            .assertTextEquals("You're offline. Showing the last readings saved on this phone.")
    }

    @Test fun autoCloseChainIsVisible() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(waterDetected = true),
            decision = Decision(DecisionState.CLOSE_ISSUED, Severity.HIGH, "inc_9")) } }
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertTextEquals("Critical")
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true).assertTextEquals("Closing: automatic close in progress — severity HIGH.")
        // While the system closes the gate, no main button invites undoing it.
        listOf("gate_open", "gate_close", "gate_auto").forEach { ui.onNodeWithTag(it).assertDoesNotExist() }
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(decision = Decision(DecisionState.CLOSED, Severity.HIGH, "inc_9")) } }
        ui.onNodeWithTag("hero_situation", useUnmergedTree = true).assertTextContains("Closed: closed automatically", substring = true)
        shot("home-closed")
        // The full explanation is one tap away, in the detail the status card expands into.
        ui.onNodeWithTag("status_hero").performClick()
        ui.onNodeWithTag("situation", useUnmergedTree = true).assertTextEquals("The gate was closed automatically")
    }

    @Test fun roleRequiredBlocksTheConsole() {
        show(FakeFleetRepository(role = null))
        ui.onNodeWithText("Ask the Home Owner to add this account.").assertExists()
        ui.onNodeWithTag("fleet_home").assertDoesNotExist()
    }

    @Test fun devicesListAndSwitcherSelectTheActiveFloodgate() {
        val repo = FakeFleetRepository()
        show(repo, FleetTab.DEVICES)
        ui.onNodeWithTag("device_card_floodgate_02").assertExists()
        ui.runOnIdle { repo.update("floodgate_02") { it.copy(bindings = Bindings(loaded = true)) } }
        ui.onNodeWithText("Unbound — no device account linked.").assertExists()
        shot("devices")
        ui.onNodeWithTag("device_card_floodgate_02").performClick()
        ui.onNodeWithTag("switcher_position", useUnmergedTree = true).assertTextEquals("Ramp")
    }

    private fun waitForText(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun activityFeedMirrorsFiltersAndMarksRead() {
        val repo = FakeFleetRepository()
        show(repo, FleetTab.ALERTS)
        // The first sync is history: in the feed, already read.
        waitForText("Water confirmed at floodgate_02.")
        ui.onNodeWithText("Gate opened manually").assertExists()
        ui.onNodeWithTag("section_TODAY").assertExists()
        ui.onNodeWithTag("activity_unread").assertTextEquals("All floodgates")
        ui.onNodeWithTag("severity_Critical").performClick()
        ui.onNodeWithText("Water confirmed at floodgate_02.").assertIsDisplayed()
        // Compose 1.5 keeps a recycled lazy row in the semantics tree, so check visibility, not existence.
        val hidden = ui.onAllNodesWithText("Gate opened manually")
        hidden.fetchSemanticsNodes().indices.forEach { hidden[it].assertIsNotDisplayed() }
        ui.onNodeWithTag("severity_All").performClick()

        // Live changes become unread rows: a new alert, and a gate the app sees close.
        repo.set { it.copy(alerts = it.alerts + Alert("inc_2", "floodgate_01", Severity.CRITICAL, "Water over the sill.", "ACTIVE", null, repo.now)) }
        repo.update("floodgate_01") { d -> d.copy(status = d.status?.copy(gatePosition = Position.CLOSED, lastSeen = repo.now + 1)) }
        waitForText("Water over the sill.")
        waitForText("Gate closed")
        ui.onNodeWithTag("activity_unread").assertTextEquals("All floodgates · 2 unread")
        ui.onAllNodesWithTag("unread_dot", useUnmergedTree = true).assertCountEquals(2)
        shot("activity")
        ui.onNodeWithTag("mark_all_read").performClick()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("unread_dot", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("activity_unread").assertTextEquals("All floodgates")
    }

    @Test fun tappingAnAlertOpensItsFloodgateWaterDetail() {
        val repo = FakeFleetRepository()
        show(repo, FleetTab.ALERTS)
        waitForText("Water confirmed at floodgate_02.")
        ui.onNodeWithText("Water confirmed at floodgate_02.").performClick()
        ui.onNodeWithTag("water_screen").assertExists()
        ui.onNodeWithText("Garage").assertExists() // floodgate_02, the alert's gate
    }

    @Test fun waterDetailTogglesUnits() {
        show(FakeFleetRepository())
        ui.onNodeWithTag("water_card").performScrollTo().performClick()
        ui.onNodeWithTag("water_screen").assertExists()
        ui.onNodeWithTag("command_card").performScrollTo().assertExists()
        ui.onNodeWithTag("unit_percent").performClick()
        ui.onNodeWithTag("confirmation", useUnmergedTree = true).assertTextEquals("Waiting for detection")
        shot("water")
    }

    @Test fun smallPhoneWithLargeTextStillShowsControls() {
        show(FakeFleetRepository(), width = 320, height = 640, fontScale = 1.5f)
        ui.onNodeWithTag("risk_label", useUnmergedTree = true).assertIsDisplayed()
        shot("home-small-large-text")
        ui.onNodeWithTag("gate_close").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("gate_more").assertIsDisplayed()
        shot("home-small-large-text-gate")
        ui.onNodeWithTag("vision_card").performScrollTo().assertIsDisplayed()
    }
}
