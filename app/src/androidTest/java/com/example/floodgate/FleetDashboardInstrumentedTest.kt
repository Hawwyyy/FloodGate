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
import com.example.floodgate.ui.theme.FloodGateDashboardBackground
import com.example.floodgate.ui.theme.FloodGateTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The live console rendered against [FakeFleetRepository]. No Firebase reads or writes. */
class FleetDashboardInstrumentedTest {
    @get:Rule val ui = createComposeRule()

    private fun show(repo: FakeFleetRepository, initial: FleetTab = FleetTab.HOME, width: Int? = null, height: Int? = null,
                     fontScale: Float? = null) {
        ui.setContent {
            var tab by remember { mutableStateOf(initial) }
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale ?: base.fontScale)) {
                FloodGateTheme {
                    val size = if (width != null && height != null) Modifier.requiredSize(width.dp, height.dp) else Modifier.fillMaxSize()
                    Box(size.background(FloodGateDashboardBackground)) { FleetDashboard(tab, { tab = it }, repo, onSignOut = {}) }
                }
            }
        }
    }

    private fun shot(name: String) {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "fleet").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            ui.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun operatorSendsCommandAndSeesAcknowledgement() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.onNodeWithTag("situation", useUnmergedTree = true).assertTextEquals("All clear")
        ui.onNodeWithText("Device online").assertExists()
        ui.onNodeWithTag("gate_close").performScrollTo().performClick()
        ui.onNodeWithTag("fleet_confirm").performClick()
        assertEquals(listOf("floodgate_01" to Action.CLOSE), repo.sent)
        ui.onNodeWithTag("ack_line", useUnmergedTree = true).assertTextEquals("Awaiting device")
        ui.onNodeWithTag("gate_open").assertIsNotEnabled()
        shot("home-pending")
        ui.runOnIdle { repo.acknowledge("floodgate_01") }
        ui.onNodeWithTag("ack_line", useUnmergedTree = true).assertTextEquals("APPLIED")
        ui.onNodeWithTag("gate_position", useUnmergedTree = true).assertTextEquals("Closed")
        ui.onNodeWithTag("gate_open").assertIsEnabled()
    }

    @Test fun viewerCannotCommand() {
        val repo = FakeFleetRepository(Role.viewer)
        show(repo)
        ui.onNodeWithTag("gate_open").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Viewer access. An operator or administrator can issue commands.").assertExists()
        shot("home-viewer")
    }

    @Test fun viewerSettingsAreLocked() {
        show(FakeFleetRepository(Role.viewer), FleetTab.SETTINGS)
        ui.onNodeWithTag("profile_role", useUnmergedTree = true).assertTextEquals("viewer")
        ui.onAllNodesWithTag("locked_note").onFirst().assertExists()
        ui.onNodeWithTag("save_config").assertDoesNotExist()
        ui.onNodeWithTag("users_card").assertDoesNotExist()
    }

    @Test fun adminSavesConfigAndManagesUsers() {
        val repo = FakeFleetRepository(Role.admin)
        show(repo, FleetTab.SETTINGS)
        ui.onNodeWithTag("cfg_threshold").performScrollTo().performTextReplacement("2500")
        ui.onNodeWithTag("save_config").performScrollTo().performClick()
        assertEquals(2500, repo.savedConfigs.last().thresholdRaw)
        ui.onNodeWithTag("users_card").performScrollTo().assertExists()
        shot("settings-admin")
    }

    @Test fun offlineDeviceShowsBannerAndBlocksCommands() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(lastSeen = repo.now - 25_000)) } }
        ui.onNodeWithTag("banner_title", useUnmergedTree = true)
            .assertTextEquals("Device offline — heartbeat older than 20 seconds. No remote action.")
        ui.onNodeWithText("Device offline").assertExists()
        ui.onNodeWithTag("gate_close").performScrollTo().assertIsNotEnabled()
        ui.runOnIdle { repo.set { it.copy(connected = false) } }
        ui.onNodeWithText("Firebase offline").assertExists()
        shot("home-offline")
    }

    @Test fun autoCloseChainIsVisible() {
        val repo = FakeFleetRepository()
        show(repo)
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(status = it.status!!.copy(waterDetected = true),
            decision = Decision(DecisionState.CLOSE_ISSUED, Severity.HIGH, "inc_9")) } }
        ui.onNodeWithTag("banner_title", useUnmergedTree = true).assertTextEquals("Closing: automatic close in progress — severity HIGH.")
        ui.runOnIdle { repo.update("floodgate_01") { it.copy(decision = Decision(DecisionState.CLOSED, Severity.HIGH, "inc_9")) } }
        ui.onNodeWithTag("situation", useUnmergedTree = true).assertTextEquals("The gate was closed automatically")
        shot("home-closed")
    }

    @Test fun roleRequiredBlocksTheConsole() {
        show(FakeFleetRepository(role = null))
        ui.onNodeWithText("An administrator must grant this account a dashboard role.").assertExists()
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
        ui.onNodeWithTag("switcher_position", useUnmergedTree = true).assertTextEquals("floodgate_02 · Ramp")
    }

    @Test fun alertsAndEventsFilterAndGroup() {
        show(FakeFleetRepository(), FleetTab.ALERTS)
        ui.onNodeWithText("Water confirmed at floodgate_02.").assertExists()
        ui.onNodeWithText("HIGH · ACTIVE").assertExists()
        ui.onNodeWithTag("alert_device_floodgate_01").performClick()
        ui.onNodeWithText("No alerts.").assertExists()
        ui.onNodeWithTag("tab_Events").performClick()
        ui.onNodeWithTag("event_device_All").performClick()
        ui.onNodeWithText("Incident inc_1").assertExists()
        ui.onNodeWithText("Device events").assertExists()
        ui.onNodeWithTag("event_source_Operator").performClick()
        ui.onNodeWithText("MANUAL_OPEN").assertExists()
        // Compose 1.5 keeps a recycled lazy row in the semantics tree, so check visibility, not existence.
        val hidden = ui.onAllNodesWithText("INCIDENT_OPENED")
        hidden.fetchSemanticsNodes().indices.forEach { hidden[it].assertIsNotDisplayed() }
        shot("events")
    }

    @Test fun waterDetailTogglesUnits() {
        show(FakeFleetRepository())
        ui.onNodeWithTag("open_water").performScrollTo().performClick()
        ui.onNodeWithTag("water_screen").assertExists()
        ui.onNodeWithTag("unit_percent").performClick()
        ui.onNodeWithTag("confirmation", useUnmergedTree = true).assertTextEquals("Waiting for detection")
        shot("water")
    }

    @Test fun smallPhoneWithLargeTextStillShowsControls() {
        show(FakeFleetRepository(), width = 320, height = 640, fontScale = 1.5f)
        ui.onNodeWithTag("gate_auto").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("ack_line", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        shot("home-small-large-text")
    }
}
