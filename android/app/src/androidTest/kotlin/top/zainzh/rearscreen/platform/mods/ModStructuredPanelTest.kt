package top.zainzh.rearscreen.platform.mods

import android.app.LocaleManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import top.zainzh.rearscreen.R
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class ModStructuredPanelTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun signedPanelUsesSameRoleRulesAsTheAuthorKit() {
        val panel = ModPackageReader.read(archive().inputStream()).panel
        assertEquals("在主屏记录阅读进度，并设置目标页数。", panel?.summary)
        assertNotNull(panel?.settingsScene)
        assertEquals("root.2", panel?.firstActionPath)

        val legacy = ModPackageReader.read(archive(legacyOnly = true).inputStream())
        assertNull(legacy.panel)
        assertNotNull(legacy.settingsScene)

        val readOnly = ModPackageReader.read(archive {
            remove("actions")
            remove("settings")
        }.inputStream()).panel
        assertNotNull(readOnly?.useScene)
        assertNull(readOnly?.settingsScene)

        val invalid: List<JSONObject.() -> Unit> = listOf(
            { put("layout", JSONObject().put("type", "layout.column")) },
            { getJSONArray("status").getJSONObject(0).put("onPress", getJSONArray("actions").getJSONObject(0).getJSONObject("onPress")) },
            { getJSONArray("settings").put(JSONObject().put("type", "settings.save").put("label", "保存")) },
            { getJSONArray("actions").getJSONObject(0).put("enabled", false) },
            { getJSONArray("status").getJSONObject(0).put("value", JSONObject().put("bind", "data.battery.level")) },
        )
        for (edit in invalid) {
            assertEquals(ModPackageError.INVALID_UI, assertThrows(ModPackageException::class.java) {
                ModPackageReader.read(archive(edit = edit).inputStream())
            }.code)
        }
    }

    @Test fun readingLogHasLiveActionsAndOptionalTransactionalPreferences() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val bytes = archive()
        val pkg = ModPackageReader.read(bytes.inputStream())
        check(ModPackageStore.installed(app, pkg.id) == null)
        assertTrue(ModPackageStore.install(app, bytes, ModInstallDecision(pkg.authorFingerprint, emptySet())).hasPanelContract)
        try {
            ModPackageStore.setEnabled(app, pkg.id, true)
            ActivityScenario.launch(ModSettingsActivity::class.java).use { scenario ->
                openDetail(pkg.id)
                compose.waitUntil(15_000) { compose.onAllNodesWithText("记一页").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("mod_panel_summary").assertIsDisplayed()
                compose.onNodeWithTag("mod_detail_enabled").assertIsOn()
                compose.onNodeWithTag("mod_show_rear_${pkg.id}").assertDoesNotExist()
                compose.onNodeWithTag("mod_preview_${pkg.id}").assertDoesNotExist()
                compose.onNodeWithTag("mod_permissions_fold").assertDoesNotExist()

                compose.onNodeWithText("记一页").assertIsDisplayed().performClick()
                waitForModel(pkg.id, pages = 1, goal = 20)
                compose.waitUntil(15_000) { compose.onAllNodesWithText("1").fetchSemanticsNodes().isNotEmpty() }
                capture("mod-panel-use")

                val preferences = "mod_config_${pkg.id}"
                compose.onNodeWithTag("mod_detail_scroll").performScrollToNode(hasTestTag(preferences))
                compose.onNodeWithTag(preferences).performClick()
                compose.waitUntil(15_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
                val field = compose.onNode(hasSetTextAction())
                val save = compose.onNodeWithText(app.getString(R.string.mod_panel_save))
                save.assertIsNotEnabled()
                field.performTextReplacement("30")
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                // The keyboard can use the first back; the next back reaches the settings page.
                if (compose.onAllNodesWithText(app.getString(R.string.mod_panel_discard_title)).fetchSemanticsNodes().isEmpty()) {
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                }
                compose.onNodeWithText(app.getString(R.string.mod_panel_discard_title)).assertIsDisplayed()
                compose.onNodeWithText(app.getString(R.string.mod_panel_keep_editing)).performClick()
                save.performScrollTo().performClick()
                waitForModel(pkg.id, pages = 1, goal = 30)
                save.assertIsNotEnabled()
                capture("mod-panel-settings")
                compose.onNodeWithTag("mod_back_${pkg.id}").performClick()

                scenario.recreate()
                compose.waitUntil(15_000) { compose.onAllNodesWithText("清空进度").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("清空进度").performClick()
                compose.onNodeWithText("清空阅读进度？").assertIsDisplayed()
                compose.onNodeWithText(app.getString(R.string.mod_review_cancel)).performClick()
                waitForModel(pkg.id, pages = 1, goal = 30)
                compose.onNodeWithText("清空进度").performClick()
                compose.onNodeWithText(app.getString(R.string.mod_panel_confirm)).performClick()
                waitForModel(pkg.id, pages = 0, goal = 30)
            }
        } finally {
            ModPackageStore.uninstall(app, pkg.id)
        }
    }

    @Test fun rearLaunchIsInlineAndPermissionsUseOneFoldedSection() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = archive(rearVariant = "example.reading-log-rear")
        val pkg = ModPackageReader.read(bytes.inputStream())
        check(ModPackageStore.installed(app, pkg.id) == null)
        ModPackageStore.install(app, bytes, ModInstallDecision(pkg.authorFingerprint, emptySet()))
        try {
            ModPackageStore.setEnabled(app, pkg.id, true)
            ActivityScenario.launch(ModSettingsActivity::class.java).use {
                openDetail(pkg.id)
                val launch = compose.onNodeWithTag("mod_show_rear_${pkg.id}")
                launch.assertIsDisplayed().assertTextEquals(app.getString(R.string.mod_panel_grant_rear))
                val details = compose.onNodeWithTag("mod_detail_scroll")
                val fold = compose.onNodeWithTag("mod_permissions_fold")
                val sceneGrant = compose.onNodeWithTag("mod_permission_rear.scene")
                val keepGrant = compose.onNodeWithTag("mod_permission_rear.scene.keep_visible")
                details.performScrollToNode(hasTestTag("mod_permissions_fold"))
                sceneGrant.assertDoesNotExist()
                keepGrant.assertDoesNotExist()
                fold.performClick()
                details.performScrollToNode(hasTestTag("mod_permission_rear.scene"))
                sceneGrant.assertTextEquals(app.getString(R.string.mod_panel_grant))
                keepGrant.assertTextEquals(app.getString(R.string.mod_panel_grant))
                keepGrant.performScrollTo().assertIsDisplayed()
                capture("mod-panel-permissions")
                sceneGrant.performScrollTo().performClick()
                compose.waitUntil(15_000) {
                    "rear.scene" in ModPackageStore.installed(app, pkg.id)!!.grantedCapabilities &&
                        compose.onAllNodesWithText(app.getString(R.string.mod_panel_revoke)).fetchSemanticsNodes().isNotEmpty()
                }
                sceneGrant.assertTextEquals(app.getString(R.string.mod_panel_revoke))
                details.performScrollToNode(hasTestTag("mod_show_rear_${pkg.id}"))
                launch.assertTextEquals(app.getString(R.string.mod_review_rear))
            }
        } finally {
            ModPackageStore.uninstall(app, pkg.id)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun controlsStayReachableAtLargeTextInDarkLandscape() {
        // This configuration test only touches the dedicated emulator.
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
                .bufferedReader().use { it.readText().trim() }
        val app = instrumentation.targetContext
        val locale = app.getSystemService(LocaleManager::class.java)
        val oldLocale = locale.applicationLocales
        val oldFont = shell("settings get system font_scale")
        val oldNight = shell("cmd uimode night").substringAfterLast(' ').let { if (it in setOf("yes", "no", "auto")) it else "auto" }
        val bytes = archive(rearVariant = "example.reading-log-stress")
        val pkg = ModPackageReader.read(bytes.inputStream())
        check(ModPackageStore.installed(app, pkg.id) == null)
        try {
            locale.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            shell("settings put system font_scale 1.6")
            shell("cmd uimode night yes")
            ModPackageStore.install(app, bytes, ModInstallDecision(pkg.authorFingerprint, emptySet()))
            ModPackageStore.setEnabled(app, pkg.id, true)
            ActivityScenario.launch(ModSettingsActivity::class.java).use { scenario ->
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                compose.waitUntil(15_000) {
                    var ready = false
                    scenario.onActivity {
                        val config = it.resources.configuration
                        ready = config.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                            (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES &&
                            config.fontScale >= 1.59f && config.locales[0].language == "zh"
                    }
                    ready
                }
                openDetail(pkg.id)
                val details = compose.onNodeWithTag("mod_detail_scroll")
                compose.onNodeWithTag("mod_detail_enabled").assertIsOn()
                val launch = "mod_show_rear_${pkg.id}"
                details.performScrollToNode(hasTestTag(launch))
                compose.waitUntil(15_000) {
                    compose.onAllNodes(hasTestTag(launch) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag(launch).assertIsDisplayed()
                capture("mod-panel-dark-launch")
                details.performScrollToNode(hasTestTag("mod_permissions_fold"))
                compose.onNodeWithTag("mod_permissions_fold").performScrollTo().performClick()
                val grant = "mod_permission_rear.scene"
                details.performScrollToNode(hasTestTag(grant))
                compose.onNodeWithTag(grant).performScrollTo().assertTextEquals("授权")
                capture("mod-panel-dark-permissions")
            }
        } finally {
            if (ModPackageStore.installed(app, pkg.id) != null) ModPackageStore.uninstall(app, pkg.id)
            locale.applicationLocales = oldLocale
            shell(if (oldFont.toFloatOrNull() != null) "settings put system font_scale $oldFont" else "settings delete system font_scale")
            shell("cmd uimode night $oldNight")
        }
    }

    private fun openDetail(id: String) {
        val entry = "mod_detail_entry_$id"
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("mod_management_scroll").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("mod_management_scroll").performScrollToNode(hasTestTag(entry))
        compose.onNodeWithTag(entry).performScrollTo().performClick()
    }

    private fun waitForModel(id: String, pages: Int, goal: Int) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        compose.waitUntil(15_000) {
            val model = ModPackageStore.model(app, id)
            model?.state?.optInt("pages") == pages && model.config.optInt("goal") == goal
        }
    }

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = if (screenshot.width > screenshot.height) 820 else 540
        val image = Bitmap.createScaledBitmap(screenshot, width, screenshot.height * width / screenshot.width, true)
        try {
            val jpeg = ByteArrayOutputStream()
            check(image.compress(Bitmap.CompressFormat.JPEG, 83, jpeg))
            instrumentation.addResults(Bundle().apply {
                putString("mod_panel_image_$name", Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (image !== screenshot) image.recycle()
            screenshot.recycle()
        }
    }

    private fun archive(legacyOnly: Boolean = false, rearVariant: String? = null, edit: JSONObject.() -> Unit = {}): ByteArray {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        fun file(path: String) = assets.open("reading-log/$path").use { it.readBytes() }
        val manifest = JSONObject(file("manifest.json").toString(Charsets.UTF_8))
        if (rearVariant != null) {
            manifest.put("id", rearVariant)
            val optional = manifest.getJSONObject("capabilities").getJSONArray("optional")
            for (name in listOf("rear.scene", "rear.scene.keep_visible")) {
                optional.put(JSONObject().put("name", name).put("minimumVersion", 1))
            }
        }
        val entries = listOf("settings.ui.json", "rear.ui.json", "main.js").associateWithTo(linkedMapOf(), ::file)
        if (!legacyOnly) {
            val path = "panel.v1.json"
            val panel = JSONObject(file(path).toString(Charsets.UTF_8)).apply(edit)
            entries[path] = panel.toString().toByteArray(Charsets.UTF_8)
        }
        val payloads = JSONArray()
        entries.forEach { (path, bytes) ->
            payloads.put(JSONObject().put("path", path).put("bytes", bytes.size).put("sha256", manifestDigest(bytes)))
        }
        return signModTestArchive(manifest.put("payloads", payloads), entries)
    }
}
