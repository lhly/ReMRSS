package top.zainzh.rearscreen.platform.mods

import android.app.LocaleManager
import android.content.res.Configuration
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.RowTitleProgressKey
import java.io.ByteArrayOutputStream
import java.security.KeyPairGenerator

/** Exercise the signed Mod data boundary and the actual standalone detail route. */
class ModSettingsTitleLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val target = instrument.targetContext

    @Test fun longNamesLeaveRoomForActionsAndHostTextFollowsLocale() {
        val locales = target.getSystemService(LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        val oldFont = shell("settings get system font_scale")
        val oldNight = shell("cmd uimode night").substringAfterLast(' ')
        val oldAuto = shell("settings get system accelerometer_rotation")
        val oldRotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        val longName = "背屏智能日程与会议提醒、专注计时、天气及电量信息面板（支持离线工作、跨屏同步、通勤模式、多账户日历与不同时间区域的个性化显示设置以及多设备独立通知提醒策略）"
        val longAuthor = "North Atlantic Open Source Mobile Accessibility and Ambient Displays Collective"
        val longVersion = "4.0.0-rc.1.20261130.mobile-ambient-display-accessibility"
        check(longName.length <= 80 && longAuthor.length <= 80 && longVersion.length <= 64)
        val author = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        try {
            shell("cmd uimode night yes")
            shell("settings put system font_scale 2.0")
            shell("wm user-rotation -d 0 lock 1")
            for ((locale, name) in listOf("en" to "背屏信息面板", "en" to longName, "en" to "Calendar",
                "zh-CN" to longName, "zh-HK" to longName, "zh-TW" to longName)) {
                locales.applicationLocales = LocaleList.forLanguageTags(locale)
                val base = instrument.context.assets.open("platform/mods/no-script-info.zip").use { it.readBytes() }
                val entries = readModTestEntries(base)
                val manifest = JSONObject(entries.getValue("manifest.json").decodeToString())
                    .put("id", "audit.ui.title.layout").put("name", name)
                if (name != "背屏信息面板") {
                    manifest.getJSONObject("author").put("name", longAuthor)
                    manifest.put("version", longVersion)
                }
                val archive = signModTestArchive(manifest, entries, author)
                val pkg = ModPackageReader.read(archive.inputStream())
                check(ModPackageStore.installed(target, pkg.id) == null)
                ModPackageStore.install(target, archive,
                    ModInstallDecision(pkg.authorFingerprint, pkg.requiredCapabilities.map { it.name }.toSet()))
                try {
                    ActivityScenario.launch<ModSettingsActivity>(ModSettingsActivity.open(target, pkg.id)).use { scenario ->
                        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                        var density = 1f
                        var management = ""
                        var settings = ""
                        val expectedLocale = LocaleList.forLanguageTags(locale)[0]
                        var actual = ""
                        try {
                            compose.waitUntil(10_000) {
                                var ready = false
                                scenario.onActivity { activity ->
                                    val config = activity.resources.configuration
                                    val actualLocale = config.locales[0]
                                    actual = "orientation=${config.orientation}, font=${config.fontScale}, locale=$actualLocale, window=${config.screenWidthDp}x${config.screenHeightDp}"
                                    ready = config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale >= 1.99f &&
                                        actualLocale.language == expectedLocale.language &&
                                        (expectedLocale.country.isEmpty() || actualLocale.country == expectedLocale.country)
                                    density = activity.resources.displayMetrics.density
                                    management = activity.getString(R.string.mod_management_title)
                                    settings = activity.getString(R.string.mod_detail_settings)
                                }
                                ready
                            }
                        } catch (failure: Throwable) {
                            throw AssertionError("Expected landscape/2.0/$locale but got $actual", failure)
                        }
                        compose.onNodeWithText(management).assertIsDisplayed()
                        val rowTag = "mod_detail_entry_${pkg.id}"
                        compose.waitUntil(10_000) { compose.onAllNodesWithTag("mod_management_scroll").fetchSemanticsNodes().isNotEmpty() }
                        compose.onNodeWithTag("mod_management_scroll").performScrollToNode(hasTestTag(rowTag))
                        compose.onNodeWithTag(rowTag).performScrollTo().performClick()
                        compose.waitUntil(10_000) { compose.onAllNodesWithTag("mod_detail_back").fetchSemanticsNodes().isNotEmpty() }
                        compose.waitForIdle()
                        compose.onNodeWithTag("mod_detail_back").assertIsDisplayed()
                        compose.onNodeWithTag("mod_detail_enabled").assertIsDisplayed().assertIsOff()
                        val list = compose.onNodeWithTag("mod_detail_scroll")
                        val bodyHeight = list.fetchSemanticsNode().boundsInRoot.height
                        assertTrue("scrolling body must have at least two complete touch targets", bodyHeight >= 96 * density)
                        instrument.addResults(Bundle().apply {
                            putString("mod-title-body-${locale}-${name.length}", "${bodyHeight / density} dp")
                        })
                        if (name == longName) {
                            list.performScrollToNode(hasTestTag("mod_detail_full_name"))
                            compose.onNodeWithTag("mod_detail_full_name").assertIsDisplayed().assertTextEquals(name)
                        } else compose.onNodeWithTag("mod_detail_full_name").assertDoesNotExist()
                        if (locale == "en" && name != "Calendar") capture(if (name == longName) "long-detail" else "short-detail")
                        val previewTag = "mod_preview_${pkg.id}"
                        list.performScrollToNode(hasTestTag(previewTag))
                        val preview = compose.onNodeWithTag(previewTag).performScrollTo().assertIsDisplayed().fetchSemanticsNode()
                        assertTrue("preview must be fully reachable", preview.boundsInRoot.height >= 48 * density)
                        if (locale == "en" && name == longName) capture("long-actions")
                        val configTag = "mod_config_${pkg.id}"
                        list.performScrollToNode(hasTestTag(configTag))
                        compose.onNodeWithTag(configTag).performScrollTo().assertIsDisplayed().assertTextContains(settings)
                        if (name != "背屏信息面板") {
                            list.performScrollToNode(hasTestTag("mod_detail_identity"))
                            compose.onNodeWithTag("mod_detail_identity").assertIsDisplayed()
                                .assertTextContains("$longAuthor · $longVersion")
                        }
                        compose.onNodeWithTag("mod_detail_back").performClick()
                        compose.onNodeWithTag(rowTag).assertIsDisplayed()
                    }
                } finally {
                    ModPackageStore.uninstall(target, pkg.id)
                }
            }
        } finally {
            locales.applicationLocales = oldLocales
            shell("cmd uimode night $oldNight")
            shell(if (oldFont == "null") "settings delete system font_scale" else "settings put system font_scale $oldFont")
            shell(if (oldAuto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $oldRotation")
        }
    }

    @Test fun narrowInstalledListKeepsIndependentSwitchAndRestoresFullIdentity() {
        val oldFont = shell("settings get system font_scale")
        val oldNight = shell("cmd uimode night").substringAfterLast(' ')
        val oldAuto = shell("settings get system accelerometer_rotation")
        val oldRotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        val oldSize = shell("wm size").lineSequence().firstOrNull { it.startsWith("Override size: ") }?.substringAfter(": ")
        val density = target.resources.displayMetrics.density
        val width = (320 * density).toInt()
        val height = (640 * density).toInt()
        val name = "背屏智能日程与会议提醒、专注计时、天气及电量信息面板（支持离线工作、跨屏同步、通勤模式、多账户日历与不同时间区域的个性化显示设置以及多设备独立通知提醒策略）"
        val author = "North Atlantic Open Source Mobile Accessibility and Ambient Displays Collective"
        val version = "4.0.0-rc.1.20261130.mobile-ambient-display-accessibility"
        val base = instrument.context.assets.open("platform/mods/no-script-info.zip").use { it.readBytes() }
        val entries = readModTestEntries(base)
        val manifest = JSONObject(entries.getValue("manifest.json").decodeToString())
            .put("id", "audit.ui.narrow.installed").put("name", name).put("version", version)
        manifest.getJSONObject("author").put("name", author)
        val archive = signModTestArchive(manifest, entries)
        val pkg = ModPackageReader.read(archive.inputStream())
        ModPackageStore.install(target, archive, ModInstallDecision(pkg.authorFingerprint, pkg.requiredCapabilities.map { it.name }.toSet()))
        try {
            shell("wm size ${width}x${height}")
            shell("wm user-rotation -d 0 lock 0")
            shell("settings put system font_scale 2.0")
            shell("cmd uimode night no")
            ActivityScenario.launch<ModSettingsActivity>(ModSettingsActivity.open(target, pkg.id)).use { scenario ->
                compose.waitUntil(10_000) {
                    var ready = false
                    scenario.onActivity {
                        val config = it.resources.configuration
                        ready = config.screenWidthDp in 300..330 && config.orientation == Configuration.ORIENTATION_PORTRAIT &&
                            config.fontScale >= 1.99f
                    }
                    ready
                }
                val rowTag = "mod_detail_entry_${pkg.id}"
                val toggleTag = "mod_enabled_${pkg.id}"
                compose.waitUntil(10_000) { compose.onAllNodesWithTag(rowTag).fetchSemanticsNodes().isNotEmpty() }
                val row = compose.onNodeWithTag(rowTag).assertIsDisplayed()
                val toggle = compose.onNodeWithTag(toggleTag).performScrollTo().assertIsDisplayed().assertIsOff()
                val rowBounds = row.fetchSemanticsNode().boundsInRoot
                val toggleBounds = toggle.fetchSemanticsNode().boundsInRoot
                assertTrue("narrow switch must leave the title its own row", toggleBounds.center.y > rowBounds.center.y)
                assertTrue("switch is at least 48dp", toggleBounds.height >= 48 * density)
                capture("narrow-installed")
                row.performScrollTo()
                compose.mainClock.autoAdvance = false
                try {
                    row.performClick()
                    compose.mainClock.advanceTimeBy(64)
                    val moving = compose.onNodeWithTag("mod_row_title_transition", useUnmergedTree = true)
                        .fetchSemanticsNode().config[RowTitleProgressKey]
                    assertTrue("the title handoff remains active mid-transition", moving > 0f && moving < 1f)
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("mod_detail_scroll").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("mod_detail_enabled").assertIsOff()
                val list = compose.onNodeWithTag("mod_detail_scroll")
                list.performScrollToNode(hasTestTag("mod_detail_identity"))
                compose.onNodeWithTag("mod_detail_identity").assertTextContains("$author · $version")
                scenario.recreate()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("mod_detail_scroll").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("mod_detail_identity").assertIsDisplayed()
                compose.onNodeWithTag("mod_detail_back").performClick()
                compose.onNodeWithTag(rowTag).assertIsDisplayed()
                compose.onNodeWithTag(toggleTag).performScrollTo().assertIsOff()
            }
        } finally {
            ModPackageStore.uninstall(target, pkg.id)
            shell("cmd uimode night $oldNight")
            shell(if (oldFont == "null") "settings delete system font_scale" else "settings put system font_scale $oldFont")
            shell(if (oldAuto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $oldRotation")
            shell(if (oldSize == null) "wm size reset" else "wm size $oldSize")
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrument.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }

    private fun capture(key: String) {
        val full = requireNotNull(instrument.uiAutomation.takeScreenshot())
        val bitmap = Bitmap.createScaledBitmap(full, 960, full.height * 960 / full.width, true)
        try {
            val bytes = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes))
            instrument.addResults(Bundle().apply {
                putString("mod-title-$key", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (bitmap !== full) bitmap.recycle()
            full.recycle()
        }
    }
}
