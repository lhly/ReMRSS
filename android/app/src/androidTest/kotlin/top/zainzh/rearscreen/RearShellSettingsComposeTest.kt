package top.zainzh.rearscreen

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Preview-only model selection exercises the exact production page and preference reader. */
class RearShellSettingsComposeTest {
    @get:Rule val compose = createAndroidComposeRule<FixtureRearScreenshotActivity>()
    private fun preview() {
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasText(compose.activity.getString(R.string.rear_screenshot_preview)))
        compose.waitUntil(45_000) { compose.onAllNodesWithTag("screenshot_preview").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun perModelPaletteRestoredColorPreviewAndRecreationStayConsistent() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val orientation = InstrumentationRegistry.getArguments().getString("orientation", "")
        if (orientation.isNotEmpty()) {
            inst.uiAutomation.setRotation(if (orientation == "landscape") android.app.UiAutomation.ROTATION_FREEZE_90 else android.app.UiAutomation.ROTATION_FREEZE_0)
            compose.waitUntil(5_000) {
                (compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) == (orientation == "landscape")
            }
        }
        val prefs = RearScreenshotPreferences.preferences(compose.activity)
        val saved = prefs.all.toMap()
        try {
            for (device in listOf("pandora", "popsicle", "hongkong", "madrid", "unknown")) {
                compose.runOnIdle {
                    prefs.edit().putBoolean("shell", false).putBoolean("keep_original", true)
                        .putString("style", "full").putString("color", "LG").commit()
                    compose.activity.intent.putExtra("template_device", device)
                }
                compose.activityRule.scenario.recreate()
                val switchTitle = compose.activity.getString(R.string.rear_screenshot_shell)
                compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasText(switchTitle))
                val toggle = compose.onNode(hasText(switchTitle) and isToggleable())
                if (device == "unknown") {
                    toggle.assertIsNotEnabled()
                    compose.onNodeWithTag("screenshot_color").assertDoesNotExist()
                    assertEquals("LG", prefs.getString("color", null))
                    continue
                }
                toggle.assertIsEnabled().performClick()
                val palette = RearShellCatalog.colors(device)
                val restored = if (device in listOf("hongkong", "madrid")) "BK" else "LG"
                compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasTestTag("screenshot_color"))
                compose.onNodeWithTag("screenshot_color_$restored").assertIsSelected()
                for (color in listOf("BK", "WH", "PU", "LG", "PK", "DB", "RD", "CY")) {
                    val node = compose.onNodeWithTag("screenshot_color_$color")
                    if (color in palette) node.assertExists() else node.assertDoesNotExist()
                }
                val selected = if (device in listOf("hongkong", "madrid")) "CY" else "WH"
                compose.onNodeWithTag("screenshot_color_$selected").performScrollTo().performClick().assertIsSelected()
                compose.onNodeWithTag("screenshot_style_half").performScrollTo().performClick().assertIsSelected()
                preview()
                compose.activityRule.scenario.recreate()
                preview()
                val options = RearScreenshotPreferences.readForDevice(compose.activity, device)
                assertEquals(selected, options.color); assertEquals("half", options.style); assertTrue(options.keepOriginal)
                compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasTestTag("screenshot_preview"))
                val snapshot = InstrumentationRegistry.getArguments().getString("snapshot")
                if (orientation.isNotEmpty() || snapshot != null) {
                    val bitmap = inst.uiAutomation.takeScreenshot()
                    try {
                        if (orientation.isNotEmpty()) assertEquals(orientation == "landscape", bitmap.width > bitmap.height)
                        if (snapshot != null) {
                            val suffix = snapshot.replace(Regex("[^A-Za-z0-9_-]"), "")
                            compose.activity.openFileOutput("$suffix-shell-ui-$device.png", 0).use {
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                            }
                        }
                    } finally { bitmap.recycle() }
                }
            }
        } finally {
            compose.runOnIdle {
                prefs.edit().clear().apply {
                    saved.forEach { (key, value) -> when (value) {
                        is Boolean -> putBoolean(key, value)
                        is String -> putString(key, value)
                    } }
                }.commit()
            }
            if (orientation.isNotEmpty()) inst.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE)
        }
    }
}
