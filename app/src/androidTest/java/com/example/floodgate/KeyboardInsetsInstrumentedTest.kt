package com.example.floodgate

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.example.floodgate.fleet.model.Role
import com.example.floodgate.ui.dashboard.DashboardScreen
import com.example.floodgate.ui.theme.FloodGateTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * The app draws edge to edge (MainActivity), so the window never resizes for the keyboard: the dashboard
 * must apply the IME inset itself. Uses [FakeFleetRepository]; no Firebase.
 */
class KeyboardInsetsInstrumentedTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun focusedSettingsFieldStaysAboveTheKeyboard() {
        ui.runOnUiThread { WindowCompat.setDecorFitsSystemWindows(ui.activity.window, false) }
        ui.setContent { FloodGateTheme { DashboardScreen("tester@example.com", {}, FakeFleetRepository(Role.admin),
            TestActivity.repository(), askForNotifications = false) } }
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithTag("settings_advanced").performScrollTo().performClick()
        // The last text field on the screen: the worst case for being covered.
        val field = ui.onNodeWithTag("role_uid")
        field.performScrollTo().performClick()

        val decor = ui.activity.window.decorView
        fun imeBottom() = ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
        val shown = runCatching { ui.waitUntil(5_000) { imeBottom() > 0 } }.isSuccess
        assumeTrue("No on-screen keyboard on this device", shown)
        Thread.sleep(600) // let the keyboard's own animation settle
        ui.waitForIdle()

        val keyboardTop = decor.height - imeBottom()
        val windowTop = IntArray(2).also { decor.getLocationOnScreen(it) }[1]
        assertEquals("The window was panned instead of resized", 0, windowTop)
        assertTrue("Focused field is under the keyboard", field.fetchSemanticsNode().boundsInWindow.bottom <= keyboardTop)
        // Typing must not cut the user off from the field's result: Save stays reachable with the keyboard open.
        val save = ui.onNodeWithTag("save_role").performScrollTo()
        ui.waitForIdle()
        assertTrue("Save role is under the keyboard", save.fetchSemanticsNode().boundsInWindow.bottom <= keyboardTop)
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "fleet").apply { mkdirs() }
            .resolve("settings-keyboard.png").outputStream().use {
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
    }
}
