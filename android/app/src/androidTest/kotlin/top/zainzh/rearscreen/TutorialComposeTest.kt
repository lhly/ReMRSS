package top.zainzh.rearscreen

import android.app.Instrumentation
import android.app.LocaleManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

class TutorialComposeTest {
    @get:Rule val compose = createAndroidComposeRule<TutorialActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun header(section: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("tutorial_scroll").performScrollToNode(hasTestTag("tutorial_header_$section"))
        return compose.onNodeWithTag("tutorial_header_$section")
    }
    private fun state(section: String, expanded: Boolean) {
        header(section).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
            compose.activity.getString(if (expanded) R.string.tutorial_expanded else R.string.tutorial_collapsed)))
    }
    @Test fun localGuideIncludesAllChaptersAndAttribution() = withChineseLocale {
        assertTrue(TutorialActivity.sections.containsAll(listOf("launcher", "mods", "automation")))
        val expectedSteps = mapOf(
            "notifications" to "点通知后",
            "launcher" to "准备快捷启动",
            "mods" to "选择 ZIP 文件",
            "automation" to "${BuildConfig.URI_SCHEME}://switch?current=1",
        )
        var previous: String? = null
        TutorialActivity.sections.forEach { section ->
            state(section, false)
            compose.onNodeWithTag("tutorial_body_$section").assertDoesNotExist()
            header(section).performClick()
            state(section, true)
            compose.onNodeWithTag("tutorial_body_$section").assertExists()
            previous?.let { compose.onNodeWithTag("tutorial_body_$it").assertDoesNotExist() }
            expectedSteps[section]?.let { excerpt ->
                compose.onNode(hasText(excerpt, substring = true) and
                    hasAnyAncestor(hasTestTag("tutorial_body_$section"))).assertExists()
            }
            if (section == "launcher") capture("launcher")
            previous = section
        }
        header("source").performClick()
        compose.onNodeWithTag("tutorial_scroll").performScrollToNode(hasText(compose.activity.getString(R.string.tutorial_source_help)))
        compose.onNodeWithText(compose.activity.getString(R.string.tutorial_source_help)).assertExists()
    }

    @Test fun newInstructionsRemainReachableInDarkLargeLandscape() = withChineseLocale {
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val night = shell("cmd uimode night").substringAfterLast(' ')
        val font = shell("settings get system font_scale")
        val auto = shell("settings get system accelerometer_rotation")
        val rotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        try {
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            shell("wm user-rotation -d 0 lock 1")
            compose.waitUntil(10_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale == 1.6f &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            header("notifications").performClick()
            val duration = compose.onNode(hasText("最多两分钟", substring = true))
            duration.performScrollTo().assertIsDisplayed()
            capture("notifications-landscape")
            header("notifications").performClick()
            compose.onNodeWithTag("tutorial_body_notifications").assertDoesNotExist()
        } finally {
            shell("cmd uimode night $night")
            shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
            shell(if (auto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $rotation")
        }
    }

    private fun withChineseLocale(body: () -> Unit) {
        val manager = compose.activity.getSystemService(LocaleManager::class.java)
        val old = manager.applicationLocales
        try {
            manager.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            compose.waitUntil(10_000) { compose.activity.resources.configuration.locales[0].language == "zh" }
            body()
        } finally { manager.applicationLocales = old }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = if (screenshot.width > screenshot.height) 660 else 420
        val scaled = Bitmap.createScaledBitmap(screenshot, width, screenshot.height * width / screenshot.width, true)
        try {
            val bytes = ByteArrayOutputStream()
            check(scaled.compress(Bitmap.CompressFormat.JPEG, 85, bytes))
            instrumentation.addResults(Bundle().apply {
                putString("tutorial-$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (scaled !== screenshot) scaled.recycle()
            screenshot.recycle()
        }
    }

    private fun saved(): Bundle {
        val bundle = Bundle()
        compose.runOnIdle {
            val list = compose.activity.guide.list
            bundle.putInt("tutorial_scroll_index", list.firstVisibleItemIndex)
            bundle.putInt("tutorial_scroll_offset", list.firstVisibleItemScrollOffset)
        }
        return bundle
    }
    @Test fun chapterExpansionAndRecreationKeepStateAndAllowCollapse() {
        header("capture").performClick()
        val before = saved()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("tutorial_body_capture").assertExists()
        assertEquals(before.getInt("tutorial_scroll_index"), saved().getInt("tutorial_scroll_index"))
        assertEquals(before.getInt("tutorial_scroll_offset"), saved().getInt("tutorial_scroll_offset"))
        state("capture", true)
        header("capture").performClick()
        state("capture", false)
        compose.onNodeWithTag("tutorial_body_capture").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        try {
            header("display").performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithTag("tutorial_header_display").performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithTag("tutorial_header_display").performClick()
            compose.mainClock.advanceTimeBy(400)
        } finally { compose.mainClock.autoAdvance = true }
        state("display", true)
        compose.onNodeWithTag("tutorial_body_display").assertExists()
        compose.onNodeWithTag("tutorial_body_capture").assertDoesNotExist()
    }
    @Test fun permissionShortcutOpensInternalPageAndBackReturnsToGuide() {
        header("permissions").performClick()
        compose.onNodeWithTag("tutorial_scroll").performScrollToNode(hasTestTag("tutorial_permissions"))
        compose.onNodeWithTag("tutorial_permissions").performClick()
        compose.onNodeWithTag("permissions_scroll").assertIsDisplayed()
        compose.onNodeWithTag("permissions_back").performClick()
        compose.onNodeWithTag("tutorial_permissions").assertIsDisplayed()
    }
    @Test fun originalDocumentOnlyOpensOnExplicitClick() {
        val opened = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                opened.set(intent); return Instrumentation.ActivityResult(0, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            header("source").performClick()
            compose.onNodeWithTag("tutorial_scroll").performScrollToNode(hasTestTag("tutorial_original"))
            assertNull(opened.get())
            compose.onNodeWithTag("tutorial_original").performClick()
            assertEquals(ProjectInfo.TUTORIAL_SOURCE, opened.get().dataString)
        } finally { instrumentation.removeMonitor(monitor) }
    }
}
