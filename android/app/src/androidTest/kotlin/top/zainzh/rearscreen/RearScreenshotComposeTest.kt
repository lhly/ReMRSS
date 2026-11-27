package top.zainzh.rearscreen

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import android.os.Bundle
import android.os.LocaleList
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Uses the exact production page with a preview-only device catalog on emulators. */
class RearScreenshotComposeTest {
    @get:Rule val compose = createAndroidComposeRule<FixtureRearScreenshotActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var saved: Map<String, *> = emptyMap<String, Any?>()
    private var night = "auto"
    private var font = "1.0"
    private var rotation = "0"
    private var animation = "1.0"
    private var snapshotted = false
    private var locales = LocaleList.getEmptyLocaleList()
    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
        .use { it.readBytes().toString(Charsets.UTF_8).trim() }
    @Before fun snapshot() {
        saved = RearScreenshotPreferences.preferences(compose.activity).all.toMap()
        locales = compose.activity.getSystemService(LocaleManager::class.java).applicationLocales
        val mode = shell("cmd uimode night")
        night = if (mode.contains("auto")) "auto" else if (mode.contains("yes")) "yes" else "no"
        font = shell("settings get system font_scale")
        rotation = shell("settings get system user_rotation")
        animation = shell("settings get global animator_duration_scale")
        snapshotted = true
    }
    @After fun restore() {
        if (!snapshotted) return
        val context = instrumentation.targetContext
        context.getSystemService(LocaleManager::class.java).applicationLocales = locales
        val editor = RearScreenshotPreferences.preferences(context).edit().clear()
        saved.forEach { (key, value) -> when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is String -> editor.putString(key, value)
        } }
        editor.commit()
        shell("wm user-rotation -d 0 lock ${rotation.toIntOrNull() ?: 0}")
        shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
        shell(if (animation == "null") "settings delete global animator_duration_scale" else "settings put global animator_duration_scale $animation")
        shell("cmd uimode night $night")
    }
    private fun enable() {
        val label = compose.activity.getString(R.string.rear_screenshot_shell)
        if (!RearScreenshotPreferences.read(compose.activity).shell) compose.onNodeWithText(label).performClick()
        compose.onNode(hasText(label) and isToggleable()).assertIsOn()
    }
    private fun preview(expectedDescription: String? = null) {
        val previewTag = hasTestTag("screenshot_preview")
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasText(compose.activity.getString(R.string.rear_screenshot_preview)))
        val accepted = if (expectedDescription == null) previewTag else previewTag and hasContentDescription(expectedDescription)
        compose.waitUntil(45000) { compose.onAllNodes(accepted).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun currentGreenCloseup() = compose.activity.getString(R.string.rear_screenshot_preview_description,
        compose.activity.getString(R.string.rear_screenshot_green), compose.activity.getString(R.string.rear_screenshot_half))

    private fun choose(tag: String) = compose.onNodeWithTag("screenshot_scroll")
        .performScrollToNode(hasTestTag(tag)).let { compose.onNodeWithTag(tag).performScrollTo().performClick() }

    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = if (bitmap.width > bitmap.height) 650 else 420
        val image = android.graphics.Bitmap.createScaledBitmap(bitmap, width, bitmap.height * width / bitmap.width, true)
        try {
            val output = ByteArrayOutputStream()
            check(image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 84, output))
            instrumentation.addResults(Bundle().apply {
                putString("polish-$name", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (image !== bitmap) image.recycle()
            bitmap.recycle()
        }
    }
    @Test fun settingsChoicesPreviewAndRecreationPersistTogether() {
        compose.activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("zh-CN")
        compose.waitUntil(10_000) { compose.activity.resources.configuration.locales[0].language == "zh" }
        enable()
        choose("screenshot_style_half").assertIsSelected()
        choose("screenshot_color_LG").assertIsSelected()
        val original = compose.activity.getString(R.string.rear_screenshot_keep_original)
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasText(original))
        if (!RearScreenshotPreferences.read(compose.activity).keepOriginal) compose.onNodeWithText(original).performClick()
        compose.onNodeWithTag("screenshot_output_location").performScrollTo()
        compose.onNode(hasText(RearScreenshotPipeline.SAVE_LOCATION) and
            hasAnyAncestor(hasTestTag("screenshot_output_location"))).assertIsDisplayed()
        preview(currentGreenCloseup())
        val selected = RearScreenshotPreferences.read(compose.activity)
        assertEquals("half", selected.style); assertEquals("LG", selected.color); assertTrue(selected.keepOriginal)
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasTestTag("screenshot_style"))
        compose.onNodeWithTag("screenshot_style_half").assertIsSelected()
        compose.onNodeWithTag("screenshot_color_LG").assertIsSelected()
        preview(currentGreenCloseup())
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasTestTag("screenshot_preview"))
        shot("screenshot")
        val shell = hasText(compose.activity.getString(R.string.rear_screenshot_shell)) and isToggleable()
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(shell)
        compose.onNode(shell).performClick().assertIsOff()
        compose.onNodeWithTag("screenshot_preview").assertDoesNotExist()
        compose.onNodeWithText(RearScreenshotPipeline.SAVE_LOCATION).assertIsDisplayed()
        assertTrue(RearScreenshotPreferences.read(compose.activity).keepOriginal)
        compose.onNodeWithTag("setting_recovery_link").performClick()
        compose.onNodeWithTag("setting_guide_sheet").assertIsDisplayed()
        compose.onNode(shell and hasAnyAncestor(hasTestTag("setting_guide_sheet"))).assertIsOff().performClick()
        compose.onNodeWithTag("setting_guide_sheet").assertDoesNotExist()
        preview(currentGreenCloseup())
        assertTrue(RearScreenshotPreferences.read(compose.activity).keepOriginal)
    }
    @Test fun lightDarkLargeTextLandscapeAndReducedMotionStayUsable() {
        enable(); preview()
        shell("cmd uimode night no")
        compose.waitUntil(10000) { compose.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO }
        shell("settings put system font_scale 1.5")
        compose.waitUntil(10000) { compose.activity.resources.configuration.fontScale > 1.4f }
        preview()
        shell("cmd uimode night yes")
        compose.waitUntil(10000) { compose.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }
        preview()
        shell("settings put global animator_duration_scale 0")
        shell("wm user-rotation -d 0 lock 1")
        compose.waitUntil(10000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        choose("screenshot_style_half").assertIsSelected()
        choose("screenshot_color_LG").assertIsSelected()
        preview(currentGreenCloseup())
        compose.onNodeWithTag("screenshot_scroll").performScrollToNode(hasTestTag("screenshot_preview"))
        shot("screenshot-landscape")
    }
}
