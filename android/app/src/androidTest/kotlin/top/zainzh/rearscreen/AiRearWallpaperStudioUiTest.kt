package top.zainzh.rearscreen

import android.app.LocaleManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.os.Looper
import android.util.Base64
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class AiRearWallpaperStudioUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrument get() = InstrumentationRegistry.getInstrumentation()
    private val contentId = View.generateViewId()

    @Test fun sparsePreviewStaysCenteredAndCanReplaceAcrossRecreation() {
        val apps = demoApps()
        val model = mutableStateOf(studio(apps).copy(grid = AiRearGrid(),
            work = AiRearStudioWork("林间微光", "11月19日 · 91ae27")))
        var edits = 0
        var requested: AiRearStudioAction? = null
        ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
            fun install(dark: Boolean, font: Float = 1f) = scene.onActivity { activity ->
                present(activity, dark, font) {
                    AiRearWallpaperStudio(model.value, rememberLazyListState(), {}, { edits++ },
                        {}, { requested = it }, thumbnail = {})
                }
            }
            fun checkRow(slots: List<Int>) {
                val canvas = compose.onNodeWithTag("ai_rear_canvas").performScrollTo().fetchSemanticsNode().boundsInRoot
                val area = slots.map { compose.onNodeWithTag("ai_rear_tile_$it").fetchSemanticsNode().boundsInRoot }
                val viewport = model.value.viewport
                val expectedX = canvas.left + canvas.width *
                    (viewport.left + viewport.width - viewport.right) / (2 * viewport.width)
                assertTrue(abs((area.first().left + area.last().right) / 2 - expectedX) < 3f)
                assertTrue(abs(area.first().center.y - canvas.center.y) < 3f)
                assertTrue(area.all { abs(it.center.y - area.first().center.y) < 2f })
            }

            install(dark = false)
            compose.onNodeWithTag("ai_rear_add_shortcuts").performClick()
            assertEquals(1, edits)
            compose.onNodeWithTag("ai_rear_primary_action").performScrollTo().assertIsNotEnabled()
            compose.runOnIdle {
                model.value = model.value.copy(grid = AiRearGrid().bind(0, apps[0].component).bind(2, apps[2].component))
            }
            checkRow(listOf(0, 2))
            compose.onNodeWithTag("ai_rear_tile_1").assertDoesNotExist()
            compose.onNodeWithTag("ai_rear_tile_5").assertDoesNotExist()
            capture("adaptive-grid-light-two")
            compose.onNodeWithTag("ai_rear_primary_action").performScrollTo().assertIsEnabled().performClick()
            assertEquals(AiRearStudioAction.REPLACE, requested)

            compose.runOnIdle { model.value = model.value.copy(grid = model.value.grid.copy(allApps = true)) }
            scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) {
                var landscape = false
                scene.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                landscape
            }
            install(dark = true, font = 1.6f)
            checkRow(listOf(0, 2, 5))
            compose.onNodeWithTag("ai_rear_tile_5").assertHasClickAction().performClick()
            assertEquals(2, edits)
            capture("adaptive-grid-dark-large-with-list")
            compose.onNodeWithTag("ai_rear_primary_action").performScrollTo().assertIsEnabled()
        }
    }

    @Test fun previewTilesEditDirectlyAndWorkActionsStayTogether() {
        val apps = demoApps()
        val model = mutableStateOf(studio(apps))
        var editRequests = 0
        var requested: AiRearStudioAction? = null
        ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
            fun install() = scene.onActivity { activity ->
                present(activity, dark = false) {
                    AiRearWallpaperStudio(model.value, rememberLazyListState(), {}, { editRequests++ },
                        { model.value = model.value.copy(allowUnlocked = it) },
                        {
                            requested = it
                            if (it == AiRearStudioAction.PICK_WORK)
                                model.value = model.value.copy(work = AiRearStudioWork("林间微光", "11月19日 · 91ae27"))
                            if (it == AiRearStudioAction.REPLACE)
                                model.value = model.value.copy(installed = true)
                        }, thumbnail = {})
                }
            }
            install()
            compose.onNodeWithText("背屏启动器").assertIsDisplayed()
            val canvas = compose.onNodeWithTag("ai_rear_canvas").assertIsDisplayed()
            val appearance = compose.onNodeWithTag("ai_rear_appearance").assertIsDisplayed()
            assertTrue("appearance belongs above the artwork", appearance.fetchSemanticsNode().boundsInRoot.bottom <=
                canvas.fetchSemanticsNode().boundsInRoot.top)
            assertTrue("appearance belongs on the trailing side of the preview",
                appearance.fetchSemanticsNode().boundsInRoot.center.x > canvas.fetchSemanticsNode().boundsInRoot.center.x)
            compose.onNodeWithTag("ai_rear_tile_5").assertHasClickAction()
            capture("wallpaper-studio-light")
            appearance.performTouchInput { click(center) }
            assertEquals(AiRearStudioAction.APPEARANCE, requested)
            val tile = compose.onNodeWithTag("ai_rear_tile_2")
            tile.performTouchInput { swipeUp() }
            assertEquals(0, editRequests)
            tile.performScrollTo().performTouchInput { click(center) }
            compose.onNodeWithTag("ai_rear_tile_5").performScrollTo().performTouchInput { click(center) }
            assertEquals("both an app tile and the All apps tile open the same editor", 2, editRequests)
            compose.onNodeWithTag("ai_rear_pick_work").performScrollTo().performClick()
            assertEquals(AiRearStudioAction.PICK_WORK, requested)
            compose.onNodeWithTag("ai_rear_primary_action").performScrollTo().performClick()
            assertEquals(AiRearStudioAction.REPLACE, requested)
            val actions = compose.onNodeWithTag("ai_rear_work_actions").performScrollTo()
            val restore = compose.onNodeWithTag("ai_rear_restore").assertIsDisplayed()
            val prepare = compose.onNodeWithTag("ai_rear_primary_action").assertTextContains("准备快捷启动")
            assertButtonsInsideSafeWindow(scene, restore, prepare)
            assertAlignedActions(restore.fetchSemanticsNode().boundsInRoot, prepare.fetchSemanticsNode().boundsInRoot)
            actions.assertIsDisplayed()
            capture("wallpaper-prepare-light")
            prepare.performTouchInput { click(center) }
            assertEquals(AiRearStudioAction.PREPARE, requested)
            restore.performTouchInput { click(center) }
            assertEquals(AiRearStudioAction.RESTORE, requested)
            compose.onNodeWithTag("ai_rear_allow_unlocked").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(true, model.value.allowUnlocked) }
            scene.recreate()
            install()
            compose.onNodeWithTag("ai_rear_restore").performScrollTo().assertIsDisplayed()
            assertEquals(true, model.value.allowUnlocked)
        }
    }

    @Test fun oneEditorCanParkReorderRemoveAndAddWithoutLeaving() {
        val apps = demoApps()
        val original = AiRearShortcutDraft.fromGrid(AiRearGrid(apps.take(6).map { it.component }))
        val draft = mutableStateOf(original)
        val editing = mutableStateOf(false)
        val fifthKey = original.entries[4].key
        val sixthKey = original.entries[5].key
        val parkedText = "暂不显示 · 第六格由「全部应用」占用"
        ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
            fun install(dark: Boolean = false, font: Float = 1f) = scene.onActivity { activity ->
                present(activity, dark, font) {
                    val studioScroll = rememberLazyListState()
                    if (editing.value) {
                        AiRearShortcutEditor(draft.value, apps, loading = false, back = { editing.value = false }) {
                            draft.value = it
                        }
                    } else {
                        val model = studio(apps).copy(grid = draft.value.grid)
                        AiRearWallpaperStudio(model, studioScroll, {}, { editing.value = true },
                            {}, {}, thumbnail = {})
                    }
                }
            }
            install()
            compose.onNodeWithTag("ai_rear_tile_0").performTouchInput { click(center) }
            val list = compose.onNodeWithTag("ai_rear_shortcuts").assertIsDisplayed()
            val library = compose.onNodeWithTag("ai_rear_library")
            library.performClick()
            assertTrue(draft.value.allApps)
            compose.onNodeWithText("已选 5 / 5").assertIsDisplayed()
            assertEquals(original.entries, draft.value.entries)
            list.performScrollToIndex(2)
            compose.onNodeWithText(parkedText).assertIsDisplayed()

            val fifth = compose.onNodeWithTag("ai_rear_drag_$fifthKey", useUnmergedTree = true).assertIsDisplayed()
            val sixth = compose.onNodeWithTag("ai_rear_drag_$sixthKey", useUnmergedTree = true).assertIsDisplayed()
            val distance = sixth.fetchSemanticsNode().boundsInRoot.center.y - fifth.fetchSemanticsNode().boundsInRoot.center.y
            assertTrue(distance > 0)
            compose.mainClock.autoAdvance = false
            try {
                sixth.performTouchInput {
                    down(center)
                    repeat(8) { moveBy(Offset(0f, -distance / 8f), delayMillis = 22L) }
                }
                compose.mainClock.advanceTimeBy(64)
                compose.onNodeWithTag("ai_rear_dragging_$sixthKey").assertIsDisplayed()
                sixth.performTouchInput { up() }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.runOnIdle {
                assertEquals(sixthKey, draft.value.entries[4].key)
                assertEquals(fifthKey, draft.value.entries[5].key)
                assertTrue(draft.value.parked(5))
            }
            list.performScrollToIndex(0)
            library.performClick()
            assertEquals(AiRearGrid.Tile.App(original.entries[4].component), draft.value.grid.tile(5))
            library.performClick()
            list.performScrollToIndex(2)
            capture("launcher-shortcuts-configured")
            list.performScrollToIndex(3)
            compose.onNodeWithTag("ai_rear_available_${apps[6].component}").assertIsNotEnabled()
            list.performScrollToIndex(2)
            compose.onNodeWithTag("ai_rear_remove_0").performClick()
            compose.onNodeWithTag("ai_rear_remove_1").performClick()
            assertEquals(4, draft.value.entries.size)
            list.performScrollToIndex(3)
            capture("launcher-shortcuts-available")
            val search = compose.onNodeWithTag("ai_rear_search")
            fun finishTyping() {
                scene.onActivity { activity ->
                    WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                        .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
                }
                compose.waitUntil(5_000) {
                    var visible = false
                    scene.onActivity { activity ->
                        visible = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                            ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                    }
                    !visible
                }
            }
            search.performTextReplacement(apps[6].component)
            finishTyping()
            val addContact = "ai_rear_available_${apps[6].component}"
            list.performScrollToKey("available:${apps[6].component}")
            compose.onNodeWithTag(addContact).assertIsDisplayed().performClick()
            assertEquals(5, draft.value.entries.size)
            compose.onNodeWithTag(addContact).assertIsDisplayed().assertIsNotEnabled()
            assertTrue("adding an app should not exit the configuration page", editing.value)
            list.performScrollToIndex(3)
            search.performTextReplacement(apps[7].component)
            scene.recreate()
            install()
            search.assertTextContains(apps[7].component)
            finishTyping()
            list.performScrollToKey("available:${apps[7].component}")
            compose.onNodeWithTag("ai_rear_available_${apps[7].component}").assertIsDisplayed().performClick()
            assertEquals(6, draft.value.entries.size)
            assertEquals(apps[7].component, draft.value.entries[5].component)
            assertTrue(draft.value.parked(5))
            compose.onNodeWithTag("ai_rear_shortcuts_back").performClick()
            compose.onNodeWithTag("ai_rear_tile_5").performTouchInput { click(center) }
            compose.onNodeWithTag("ai_rear_shortcuts").assertIsDisplayed()

            scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) {
                var landscape = false
                scene.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                landscape
            }
            install(dark = true, font = 1.6f)
            compose.onNodeWithTag("ai_rear_shortcuts").performScrollToIndex(0)
            compose.onNodeWithTag("ai_rear_library").assertIsDisplayed()
            compose.onNodeWithTag("ai_rear_shortcuts").performScrollToIndex(3)
            compose.onNodeWithTag("ai_rear_search").assertIsDisplayed()
            capture("launcher-shortcuts-dark-large", screenshot = captureActivityWindow(scene))
        }
    }

    @Test fun launcherPreviewEditsAndAddsWithoutLeavingThePage() {
        val context = instrument.targetContext
        val localeManager = context.getSystemService(LocaleManager::class.java)
        val originalLocales = localeManager.applicationLocales
        val prefs = context.getSharedPreferences(AiRearWallpaperBinding.PREFS, Context.MODE_PRIVATE)
        val keys = (0..5).map { "app_$it" }
        val oldSlots = keys.map { prefs.getString(it, null) }
        val oldAllApps = prefs.getBoolean("all_apps", false)
        val hadAllApps = prefs.contains("all_apps")
        val castable = AiRearAppCatalog.list(context).filter { it.canCast }
        val preferred = listOf("com.android.settings", "com.google.android.apps.photos", "com.google.android.calculator")
        val seeded = (preferred.mapNotNull { pkg ->
            castable.firstOrNull { it.component.substringBefore('/') == pkg }
        } + castable).distinctBy { it.component }.take(3)
        assertEquals(3, seeded.size)
        val seededComponents = seeded.map { it.component }
        try {
            localeManager.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            check(prefs.edit().apply {
                keys.forEachIndexed { i, key -> putString(key, seededComponents.getOrNull(i)) }
                putBoolean("all_apps", false)
            }.commit())

            ActivityScenario.launch(FixtureWallpaperEditorActivity::class.java).use { scene ->
                val add = compose.onNodeWithTag("ai_rear_preview_add")
                val allApps = compose.onNodeWithTag("ai_rear_preview_all_apps")
                val sheet = compose.onNodeWithTag("ai_rear_picker_sheet")
                val list = compose.onNodeWithTag("ai_rear_picker_list")
                val search = compose.onNodeWithTag("ai_rear_search")
                val done = compose.onNodeWithTag("ai_rear_picker_done")
                val systemApps = compose.onNodeWithTag("ai_rear_picker_system_apps")
                fun appRow(component: String) = compose.onNodeWithTag("ai_rear_available_$component")
                fun closeThroughSystemBack() {
                    instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    // When the search keyboard is open, Android handles Back before the sheet.
                    if (compose.onAllNodesWithTag("ai_rear_picker_sheet").fetchSemanticsNodes().isNotEmpty()) {
                        instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    }
                    sheet.assertDoesNotExist()
                }
                add.performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("ai_rear_edit_shortcuts").assertDoesNotExist()
                val first = compose.onNodeWithTag("ai_rear_tile_0").performScrollTo()
                val second = compose.onNodeWithTag("ai_rear_tile_1")
                first.performTouchInput { swipeUp() }
                compose.onNodeWithTag("ai_rear_tile_replace").assertDoesNotExist()
                first.performScrollTo()
                val step = (second.fetchSemanticsNode().boundsInRoot.center -
                    first.fetchSemanticsNode().boundsInRoot.center) / 8f
                first.performTouchInput {
                    down(center)
                    advanceEventTime(650)
                    repeat(8) { moveBy(step, delayMillis = 24) }
                    cancel()
                }
                compose.runOnIdle { assertEquals(seededComponents[0], prefs.getString("app_0", null)) }
                first.performTouchInput {
                    down(center)
                    advanceEventTime(650)
                    repeat(8) { moveBy(step, delayMillis = 24) }
                    up()
                }
                compose.runOnIdle {
                    assertEquals(seededComponents[1], prefs.getString("app_0", null))
                    assertEquals(seededComponents[0], prefs.getString("app_1", null))
                }
                compose.onNodeWithTag("ai_rear_tile_replace").assertDoesNotExist()
                allApps.performScrollTo().performClick()
                compose.onNodeWithTag("ai_rear_tile_5").assertHasNoClickAction()
                add.performClick()
                sheet.assertIsDisplayed()
                done.assertDoesNotExist()
                systemApps.assertIsOff().performClick()
                capture("launcher-checkbox-sheet")
                systemApps.assertIsOn().performClick()
                compose.onNodeWithTag("app_alphabet_rail").assertDoesNotExist()
                val existing = seeded.first { it.isSystem }
                search.performTextReplacement(existing.component)
                list.performScrollToKey(existing.component)
                appRow(existing.component).assertIsOn()
                val selected = castable.filter { it.isSystem && it.component !in seededComponents }.take(5)
                assertEquals(5, selected.size)
                search.performTextReplacement(selected[0].component)
                compose.onNodeWithText("没有匹配的应用。").assertIsDisplayed()
                appRow(selected[0].component).assertDoesNotExist()

                systemApps.performClick().assertIsOn()
                list.performScrollToKey(selected[0].component)
                val row = appRow(selected[0].component).assertIsDisplayed().assertIsOff()
                val rowPosition = row.fetchSemanticsNode().boundsInRoot.top - list.fetchSemanticsNode().boundsInRoot.top
                row.performTouchInput { click(center) }
                row.assertIsOn().assertIsEnabled()
                assertEquals(rowPosition, row.fetchSemanticsNode().boundsInRoot.top -
                    list.fetchSemanticsNode().boundsInRoot.top, 1f)
                assertEquals(selected[0].component, prefs.getString("app_3", null))
                row.performTouchInput { click(center) }
                row.assertIsOff()
                assertEquals(null, prefs.getString("app_3", null))
                row.performClick()

                scene.recreate()
                search.assertTextContains(selected[0].component)
                systemApps.assertIsOn()
                row.assertIsOn()
                search.performTextClearance()
                search.performImeAction()
                list.performScrollToIndex(0)
                list.performScrollToKey(selected[1].component)
                appRow(selected[1].component).performClick().assertIsOn()
                list.performScrollToKey(selected[2].component)
                appRow(selected[2].component).performClick().assertIsOn()
                list.performScrollToKey(selected[3].component)
                appRow(selected[3].component).assertIsOff().assertIsNotEnabled()
                assertEquals(selected[2].component, prefs.getString("app_5", null))
                closeThroughSystemBack()

                // At capacity the same picker stays openable, and checked apps stay editable.
                add.performScrollTo().assertIsEnabled().performClick()
                search.performTextReplacement(selected[2].component)
                list.performScrollToKey(selected[2].component)
                systemApps.performClick().assertIsOff()
                val sixth = appRow(selected[2].component).assertIsOn().assertIsEnabled()
                sixth.performClick()
                assertEquals(null, prefs.getString("app_5", null))
                sixth.assertDoesNotExist()
                systemApps.performClick().assertIsOn()
                sixth.assertIsOff().assertIsEnabled().performClick()
                assertEquals(selected[2].component, prefs.getString("app_5", null))
                search.performImeAction()
                closeThroughSystemBack()

                val parked = compose.onNodeWithTag("ai_rear_preview_parked").performScrollTo().assertIsDisplayed()
                allApps.performClick()
                parked.assertDoesNotExist()
                compose.onNodeWithTag("ai_rear_tile_5").assertHasClickAction()
                assertEquals(selected[2].component, prefs.getString("app_5", null))
                first.performScrollTo().performTouchInput { click(center) }
                compose.onNodeWithTag("ai_rear_tile_replace").assertIsDisplayed().performClick()
                sheet.assertIsDisplayed()
                done.assertIsDisplayed()
                systemApps.assertDoesNotExist()
                search.performTextReplacement(selected[3].component)
                compose.onNodeWithTag("ai_rear_available_${selected[3].component}").performClick()
                sheet.assertDoesNotExist()
                assertEquals(selected[3].component, prefs.getString("app_0", null))
                assertEquals(selected[2].component, prefs.getString("app_5", null))
                first.performTouchInput { click(center) }
                compose.onNodeWithTag("ai_rear_tile_remove").performClick()
                assertEquals(seededComponents[0], prefs.getString("app_0", null))

                add.performScrollTo().assertIsEnabled().performClick()
                search.performTextReplacement(selected[4].component)
                compose.onNodeWithTag("ai_rear_available_${selected[4].component}").performClick()
                closeThroughSystemBack()
                add.performScrollTo().assertIsEnabled()
                assertEquals(selected[4].component, prefs.getString("app_5", null))

                first.performScrollTo().performTouchInput { click(center) }
                compose.onNodeWithTag("ai_rear_tile_remove").performClick()
                add.performScrollTo().performClick()
                list.performTouchInput { swipeDown(startY = height * .14f, endY = height * .90f, durationMillis = 220) }
                sheet.assertDoesNotExist()
                compose.onNodeWithTag("ai_rear_tile_replace").assertDoesNotExist()
                add.assertIsEnabled()
                assertEquals(5, keys.count { prefs.getString(it, null) != null })
            }
        } finally {
            prefs.edit().apply {
                keys.forEachIndexed { i, key -> putString(key, oldSlots[i]) }
                if (hadAllApps) putBoolean("all_apps", oldAllApps) else remove("all_apps")
            }.commit()
            localeManager.applicationLocales = originalLocales
        }
    }

    @Test fun shortcutSheetKeepsSearchAndSystemFilterReachableInDarkLargeLandscape() {
        val apps = demoApps()
        val draft = mutableStateOf(AiRearShortcutDraft.fromGrid(AiRearGrid(List(AiRearShortcutDraft.LIMIT) { index ->
            if (index < 3) apps[index].component else null
        })))
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrument.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val oldFont = shell("settings get system font_scale")
        val oldMode = shell("cmd uimode night").substringAfterLast(' ')
        val locales = instrument.targetContext.getSystemService(LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        try {
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            locales.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
                scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                compose.waitUntil(10_000) {
                    var ready = false
                    scene.onActivity {
                        val config = it.resources.configuration
                        ready = config.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                            config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES &&
                            config.fontScale == 1.6f
                    }
                    ready
                }
                scene.onActivity { activity ->
                    activity.miuixContent {
                        AiRearArtworkScope {
                            AiRearShortcutPickerSheet(show = true, replacing = false, draft.value, AiRearShortcutPickerCatalog(apps),
                                loading = false, dismiss = {}) {
                                draft.value = draft.value.toggleSelection(it)
                            }
                        }
                    }
                }
                val search = compose.onNodeWithTag("ai_rear_search").assertIsDisplayed()
                compose.onNodeWithTag("ai_rear_picker_system_apps").assertIsDisplayed()
                    .performTouchInput { click(center) }
                compose.onNodeWithTag("ai_rear_picker_done").assertDoesNotExist()
                compose.onNodeWithTag("app_alphabet_open").assertDoesNotExist()
                val list = compose.onNodeWithTag("ai_rear_picker_list")
                val configured = draft.value.entries.map { it.component }.toSet()
                apps.filter { it.canCast || it.component in configured }.forEach { app ->
                    list.performScrollToKey(app.component)
                    compose.onNodeWithTag("ai_rear_available_${app.component}").assertIsDisplayed()
                }
                val candidate = apps[3]
                search.performTouchInput { click(center) }
                search.performTextReplacement(candidate.label)
                search.assertTextContains(candidate.label)
                // Android Back first gives the landscape keyboard its own dismissal.
                instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                list.performScrollToKey(candidate.component)
                compose.onNodeWithTag("ai_rear_available_${candidate.component}").assertIsOff().assertIsDisplayed()
                    .performTouchInput { click(center) }
                compose.onNodeWithTag("ai_rear_available_${candidate.component}").assertIsOn()
                capture("launcher-checkbox-landscape")
                compose.runOnIdle { assertEquals(candidate.component, draft.value.grid.apps[3]) }
            }
        } finally {
            locales.applicationLocales = oldLocales
            shell("cmd uimode night $oldMode")
            shell(if (oldFont == "null") "settings delete system font_scale" else "settings put system font_scale $oldFont")
        }
    }

    @Test fun shortcutPickerHandlesNarrowLargeTextAndThousandApps() {
        val apps = List(1000) { index ->
            val label = when (index) {
                0, 1 -> "Twin"
                2 -> "日程提醒与跨屏信息面板"
                3 -> "🌦 Weather"
                else -> "App %04d".format(java.util.Locale.ROOT, index)
            }
            AiRearApp("example.audit.app$index/.Main", label, canCast = true)
        }
        val draft = mutableStateOf(AiRearShortcutDraft.fromGrid(AiRearGrid(List(AiRearShortcutDraft.LIMIT) { apps[it].component })))
        val show = mutableStateOf(true)
        val catalog = AiRearShortcutPickerCatalog(apps)
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrument.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val oldFont = shell("settings get system font_scale")
        val oldMode = shell("cmd uimode night").substringAfterLast(' ')
        val oldSize = shell("wm size").lineSequence().firstOrNull { it.startsWith("Override size: ") }?.substringAfter(": ")
        val locales = instrument.targetContext.getSystemService(LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        val pixels = (320 * instrument.targetContext.resources.displayMetrics.density).toInt()
        try {
            shell("wm size ${pixels}x${pixels}")
            shell("settings put system font_scale 2.0")
            shell("cmd uimode night yes")
            locales.applicationLocales = LocaleList.forLanguageTags("en")
            ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
                var density = 1f
                var emptyMessage = ""
                compose.waitUntil(10_000) {
                    var ready = false
                    scene.onActivity {
                        val config = it.resources.configuration
                        ready = config.screenWidthDp in 300..330 && config.fontScale >= 1.99f
                        density = it.resources.displayMetrics.density
                        emptyMessage = it.getString(R.string.ai_rear_picker_no_match)
                    }
                    ready
                }
                scene.onActivity { activity ->
                    activity.miuixContent {
                        AiRearArtworkScope {
                            AiRearShortcutPickerSheet(show.value, false, draft.value, catalog,
                                loading = false, dismiss = { show.value = false }) {
                                draft.value = draft.value.toggleSelection(it)
                            }
                        }
                    }
                }
                val search = compose.onNodeWithTag("ai_rear_search").assertIsDisplayed()
                val filter = compose.onNodeWithTag("ai_rear_picker_system_apps").assertIsDisplayed()
                val searchWidth = search.fetchSemanticsNode().boundsInRoot.width / density
                val list = compose.onNodeWithTag("ai_rear_picker_list")
                val listHeight = list.fetchSemanticsNode().boundsInRoot.height / density
                instrument.addResults(Bundle().apply {
                    putString("shortcut-narrow-search-width", "$searchWidth dp")
                    putString("shortcut-narrow-list-height", "$listHeight dp")
                })
                assertTrue("search field must be usable", searchWidth >= 120)
                assertTrue("at least one complete list action must fit", listHeight >= 48)
                capture("shortcut-narrow-search")
                filter.performTouchInput { click(center) }.assertIsOn()
                fun enterQuery(query: String) {
                    search.performTouchInput { click(center) }
                    search.performTextReplacement(query)
                    search.assertTextContains(query)
                    // Exercise Android's actual IME dismissal, not the Compose-only semantics action.
                    instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    compose.waitUntil(5_000) {
                        show.value && runCatching {
                            list.fetchSemanticsNode().boundsInRoot.height >= 48 * density
                        }.getOrDefault(false)
                    }
                }
                enterQuery("Twin")
                list.performScrollToKey(apps[0].component)
                val first = compose.onNodeWithTag("ai_rear_available_${apps[0].component}").assertIsOn()
                    .assertTextContains("example.audit.app0")
                first.performScrollTo()
                capture("shortcut-narrow-twin")
                instrument.addResults(Bundle().apply {
                    putString("shortcut-narrow-twin-bounds", "row=${first.fetchSemanticsNode().boundsInRoot}; list=${list.fetchSemanticsNode().boundsInRoot}")
                })
                first.assertIsDisplayed()
                first.performTouchInput { click(center) }
                compose.waitUntil(5_000) { draft.value.entries.none { it.component == apps[0].component } }
                list.performScrollToKey(apps[0].component)
                compose.onNodeWithTag("ai_rear_available_${apps[0].component}").assertIsOff()
                list.performScrollToKey(apps[1].component)
                compose.onNodeWithTag("ai_rear_available_${apps[1].component}").assertIsOn()
                    .assertTextContains("example.audit.app1")
                enterQuery("App 0999")
                list.performScrollToKey(apps.last().component)
                compose.onNodeWithTag("ai_rear_available_${apps.last().component}").assertIsOff()
                    .performScrollTo().assertIsEnabled().performTouchInput { click(center) }
                compose.waitUntil(5_000) { draft.value.full && draft.value.entries.any { it.component == apps.last().component } }
                list.performScrollToKey(apps.last().component)
                compose.onNodeWithTag("ai_rear_available_${apps.last().component}").assertIsOn()
                enterQuery("no matching application 123456")
                compose.onNodeWithText(emptyMessage).assertIsDisplayed()
                capture("shortcut-narrow-empty")
                instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                // An IME, when present, consumes the first Back; the sheet must be closable afterward.
                if (show.value) instrument.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                compose.waitUntil(5_000) { !show.value }
            }
        } finally {
            locales.applicationLocales = oldLocales
            shell("cmd uimode night $oldMode")
            shell(if (oldFont == "null") "settings delete system font_scale" else "settings put system font_scale $oldFont")
            shell(if (oldSize == null) "wm size reset" else "wm size $oldSize")
        }
    }

    @Test fun largeLandscapeKeepsActionsAndTheRearShelfCanScrollSelectAndClose() {
        val apps = demoApps()
        val model = mutableStateOf(studio(apps).copy(work = AiRearStudioWork("林间微光", "11月19日 · 91ae27"),
            installed = true))
        var selected: String? = null
        var requested: AiRearStudioAction? = null
        var closed = false
        ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
            scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) {
                var landscape = false
                scene.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                landscape
            }
            scene.onActivity { activity ->
                present(activity, dark = true, font = 1.6f) {
                    AiRearWallpaperStudio(model.value, rememberLazyListState(), {}, {}, {}, { requested = it }, thumbnail = {})
                }
            }
            compose.onNodeWithTag("ai_rear_canvas").assertIsDisplayed()
            capture("wallpaper-studio-dark-large")
            val restore = compose.onNodeWithTag("ai_rear_restore")
            val prepare = compose.onNodeWithTag("ai_rear_primary_action")
            compose.onNodeWithTag("ai_rear_work_actions").performScrollTo()
            assertButtonsInsideSafeWindow(scene, restore, prepare)
            assertAlignedActions(restore.fetchSemanticsNode().boundsInRoot, prepare.fetchSemanticsNode().boundsInRoot)
            capture("wallpaper-prepare-dark-large")
            prepare.performTouchInput { click(center) }
            assertEquals(AiRearStudioAction.PREPARE, requested)
            compose.runOnIdle { model.value = model.value.copy(ready = true) }
            compose.onNodeWithTag("ai_rear_work_actions").performScrollTo()
            val disarm = compose.onNodeWithTag("ai_rear_primary_action").assertTextContains("停用快捷启动")
            disarm.performTouchInput { click(center) }
            assertEquals(AiRearStudioAction.DISARM, requested)
            scene.onActivity { activity ->
                present(activity, dark = true, pageWindow = false) {
                    CompositionLocalProvider(LocalDensity provides Density(2.8125f, 1f)) {
                        Box(Modifier.fillMaxSize().background(AppPalette.background()), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(347.dp, 212.dp).testTag("ai_rear_shelf_fixture")) {
                                AiRearAppShelf(RearCastViewport.safe(976, 596, 0, 450, 296, 0, 0, 0),
                                    apps, loadFailed = false, selectionFailed = false, dismiss = { closed = true }) {
                                    selected = it.component
                                }
                            }
                        }
                    }
                }
            }
            compose.onNodeWithTag("ai_rear_shelf_grid").assertIsDisplayed()
            capture("wallpaper-rear-shelf", cropRear = true)
            val eligible = apps.first()
            val eligibleTag = "ai_rear_shelf_${eligible.component}"
            compose.onNodeWithTag("ai_rear_shelf_grid").performScrollToNode(hasTestTag(eligibleTag))
            compose.onNodeWithTag(eligibleTag).performTouchInput { click(center) }
            assertEquals(eligible.component, selected)
            val unavailableTag = "ai_rear_shelf_${apps.last().component}"
            compose.onNodeWithTag("ai_rear_shelf_grid").performScrollToNode(hasTestTag(unavailableTag))
            compose.onNodeWithTag(unavailableTag).assertIsNotEnabled()
            compose.onNodeWithTag("ai_rear_shelf_back").performClick()
            assertEquals(true, closed)
        }
    }

    @Test fun rearAlphabetDragKeepsTheGridAndTapStillOpensLetterChoices() {
        val names = listOf("Alpha", "Chrome", "Firefox", "Maps", "微信", "支付宝", "123")
        val primaryApps = names.flatMapIndexed { index, name ->
            List(3) { item -> AiRearApp("fixture.app.p${index}_$item/.Main", "$name $item", true) }
        }
        assertEquals(listOf("A", "C", "F", "M", "W", "Z", "#"), appLetterGroups(
            primaryApps, { it.label }, { it.component }).map { it.letter })
        val apps = primaryApps + ('A'..'Z').filterNot { it in "ACFMWZ" }.map { letter ->
            AiRearApp("fixture.app.${letter.lowercaseChar()}/.Main", "$letter App", true)
        }
        val expected = apps.first { it.label == "微信 0" }
        val letters = ('A'..'Z').toList() + '#'
        var launched: String? = null
        var closed = false
        ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
            scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) {
                var landscape = false
                scene.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                landscape
            }
            scene.onActivity { activity ->
                present(activity, dark = true, pageWindow = false) {
                    CompositionLocalProvider(LocalDensity provides Density(2.8125f, 1f)) {
                        Box(Modifier.fillMaxSize().background(AppPalette.background()), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(347.dp, 212.dp)) {
                                AiRearAppShelf(RearCastViewport.safe(976, 596, 0, 450, 296, 0, 0, 0),
                                    apps, loadFailed = false, selectionFailed = false, dismiss = { closed = true },
                                    backDispatcher = activity.onBackPressedDispatcher) { launched = it.component }
                            }
                        }
                    }
                }
            }
            val handle = compose.onNodeWithTag("app_alphabet_open").assertIsDisplayed()
            val grid = compose.onNodeWithTag("ai_rear_shelf_grid").assertIsDisplayed()
            val bubble = compose.onNodeWithTag("ai_rear_alphabet_preview")
            val originalGridBounds = grid.fetchSemanticsNode().boundsInRoot
            val handleBounds = handle.fetchSemanticsNode().boundsInRoot
            val shelfBottom = compose.onNodeWithTag("ai_rear_shelf").fetchSemanticsNode().boundsInRoot.bottom
            val travel = shelfBottom - handleBounds.center.y
            fun fraction(letter: Char) = (letters.indexOf(letter) + .5f) / letters.size

            handle.performTouchInput {
                down(center)
                advanceEventTime(40)
                moveTo(center + Offset(-30f, travel * fraction('W')))
            }
            bubble.assertIsDisplayed().assertTextContains("W")
            grid.assertIsDisplayed()
            compose.onNodeWithTag("app_alphabet_choices").assertDoesNotExist()
            compose.onNodeWithTag("ai_rear_shelf_${expected.component}").assertIsDisplayed()
            assertEquals(originalGridBounds, grid.fetchSemanticsNode().boundsInRoot)
            assertEquals(null, launched)
            capture("app-index-rear-drag", cropRear = true)

            handle.performTouchInput { moveTo(center + Offset(-50f, travel * fraction('C'))) }
            bubble.assertTextContains("C")
            handle.performTouchInput {
                moveTo(center + Offset(-50f, travel * fraction('W')))
                up()
            }
            bubble.assertDoesNotExist()
            compose.onNodeWithTag("ai_rear_shelf_${expected.component}").assertIsDisplayed()
            assertEquals(null, launched)

            handle.performTouchInput {
                down(center)
                moveTo(center + Offset(0f, travel * fraction('M')))
                cancel()
            }
            bubble.assertDoesNotExist()
            grid.assertIsDisplayed()
            assertEquals(null, launched)

            handle.performTouchInput { click(center) }
            grid.assertDoesNotExist()
            scene.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("ai_rear_shelf_grid").assertIsDisplayed()
            assertEquals(false, closed)

            // Accessibility can still activate the same button without a gesture.
            handle.performClick()
            val jump = "app_alphabet_jump_W"
            compose.onNodeWithTag("app_alphabet_choices").performScrollToNode(hasTestTag(jump))
            compose.onNodeWithTag(jump).assertIsDisplayed().performClick()
            val tile = compose.onNodeWithTag("ai_rear_shelf_${expected.component}")
            tile.assertIsDisplayed()
            assertEquals(null, launched)
            tile.performTouchInput { click(center) }
            assertEquals(expected.component, launched)
            compose.onNodeWithTag("ai_rear_shelf_back").performClick()
            assertEquals(true, closed)
        }
    }

    private fun assertButtonsInsideSafeWindow(
        scenario: ActivityScenario<ComposeTestHostActivity>,
        vararg buttons: SemanticsNodeInteraction,
    ) {
        var safeBottom = 0
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val bars = requireNotNull(decor.rootWindowInsets).getInsets(android.view.WindowInsets.Type.systemBars())
            safeBottom = decor.height - bars.bottom
        }
        for (button in buttons) {
            val node = button.assertIsDisplayed().fetchSemanticsNode()
            assertTrue("button is clipped or crosses the system gesture area",
                node.boundsInRoot.height + 1f >= node.size.height && node.boundsInRoot.bottom <= safeBottom + 1f)
        }
    }

    private fun assertAlignedActions(a: androidx.compose.ui.geometry.Rect, b: androidx.compose.ui.geometry.Rect) {
        assertTrue("action widths must match: $a and $b", kotlin.math.abs(a.width - b.width) <= 1f)
        assertTrue("actions must form one aligned row or stack: $a and $b",
            (a.top == b.top && a.right <= b.left) || (a.left == b.left && b.bottom <= a.top))
    }

    private fun studio(apps: List<AiRearApp>) = AiRearStudioModel(
        AiRearGrid(apps.take(6).map { it.component }, allApps = true),
        apps.associateBy { it.component }, AiRearWallpaperArt.referenceViewport, background = null, work = null,
        connected = true, installed = false, ready = false, applying = false, preparing = false,
        editingImage = false, allowUnlocked = false, message = "",
    )

    @Test fun hiddenPackagesManageAndFilterTheRearShelf() {
        val context = instrument.targetContext
        val prefs = context.getSharedPreferences(AiRearWallpaperBinding.PREFS, android.content.Context.MODE_PRIVATE)
        val catalog = AiRearAppCatalog.list(context)
        val groups = appLetterGroups(catalog, { it.label }, { it.component })
        val group = groups.first { it.apps.map { app -> app.packageName }.distinct().size == 1 && it.apps.first().canCast }
        val app = group.apps.first()
        val previousSlot = prefs.getString("app_0", null)
        val previousAllApps = prefs.getBoolean("all_apps", false)
        val hadAllApps = prefs.contains("all_apps")
        val wasHidden = app.packageName in AiRearAppCatalog.hiddenPackages(context)
        val rowTag = "ai_rear_hidden_" + app.packageName
        val search = compose.onNodeWithTag("ai_rear_hidden_search")

        fun editor(change: Boolean) {
            ActivityScenario.launch(FixtureWallpaperEditorActivity::class.java).use { scene ->
                compose.onNodeWithTag("ai_rear_hidden_entry").performScrollTo().performClick()
                search.performTextReplacement(app.packageName)
                compose.waitUntil(10_000) { compose.onAllNodesWithTag(rowTag).fetchSemanticsNodes().isNotEmpty() }
                val row = compose.onNodeWithTag(rowTag)
                if (change) row.assertIsOff() else row.assertIsOn()
                row.performClick()
                scene.recreate()
                search.performTextReplacement(app.packageName)
                compose.waitUntil(10_000) { compose.onAllNodesWithTag(rowTag).fetchSemanticsNodes().isNotEmpty() }
                if (change) {
                    row.assertIsOn()
                    capture("hidden-light")
                } else row.assertIsOff()
                compose.onNodeWithTag("ai_rear_hidden_back").performClick()
                compose.onNodeWithTag("ai_rear_hidden_entry").performScrollTo().assertIsDisplayed()
                assertEquals(app.component, prefs.getString("app_0", null))
            }
        }

        fun shelf(hidden: Boolean) {
            val apps = AiRearAppCatalog.forRearShelf(context)
            assertEquals(catalog.filterNot { hidden && it.packageName == app.packageName }, apps)
            ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
                scene.onActivity { activity ->
                    val remote = object : ITaskService.Default() {
                        override fun getRearCastViewport() =
                            RearCastGeometry.encode(RearCastViewport.safe(976, 596, 0, 450, 0, 0, 0, 0))
                    }
                    activity.setContentView(AiRearAppPickerView.create(activity, remote, true, false, {}, { true }))
                }
                val grid = compose.onNodeWithTag("ai_rear_shelf_grid")
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("ai_rear_shelf_grid").fetchSemanticsNodes().isNotEmpty() }
                val target = compose.onNodeWithTag("ai_rear_shelf_" + app.component)
                if (hidden) {
                    target.assertDoesNotExist()
                    grid.performTouchInput { swipeUp() }
                    target.assertDoesNotExist()
                }
                compose.onNodeWithTag("app_alphabet_open").performClick()
                val letter = compose.onNodeWithTag("app_alphabet_jump_" + group.letter)
                if (hidden) letter.assertDoesNotExist() else {
                    compose.onNodeWithTag("app_alphabet_choices").performScrollToKey(group.letter)
                    letter.performClick()
                    target.assertIsDisplayed()
                }
            }
        }

        try {
            AiRearAppCatalog.setHidden(context, app.packageName, false)
            prefs.edit().putString("app_0", app.component).putBoolean("all_apps", true).apply()
            editor(true)
            shelf(true)
            ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scene ->
                scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                compose.waitUntil(10_000) {
                    var landscape = false
                    scene.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                    landscape
                }
                scene.onActivity { activity ->
                    present(activity, dark = true, font = 1.5f) { AiRearHiddenAppsPage(catalog, false, {}, {}) }
                }
                compose.onNodeWithTag("ai_rear_hidden_list").performScrollToKey(app.packageName)
                compose.onNodeWithTag(rowTag).assertIsOn().assertIsDisplayed()
                capture("hidden-dark-landscape")
            }
            editor(false)
            shelf(false)
        } finally {
            AiRearAppCatalog.setHidden(context, app.packageName, wasHidden)
            prefs.edit().putString("app_0", previousSlot).apply {
                if (hadAllApps) putBoolean("all_apps", previousAllApps) else remove("all_apps")
            }.apply()
        }
    }

    @Test fun hiddenEntryFollowsAllAppsToggle() {
        val prefs = instrument.targetContext.getSharedPreferences(
            AiRearWallpaperBinding.PREFS, android.content.Context.MODE_PRIVATE)
        val hadAllApps = prefs.contains("all_apps")
        val previousAllApps = prefs.getBoolean("all_apps", false)
        try {
            prefs.edit().putBoolean("all_apps", false).commit()
            ActivityScenario.launch(FixtureWallpaperEditorActivity::class.java).use {
                val toggle = compose.onNodeWithTag("ai_rear_preview_all_apps")
                compose.onNodeWithTag("ai_rear_hidden_entry").assertDoesNotExist()
                toggle.performScrollTo().performClick()
                compose.onNodeWithTag("ai_rear_hidden_entry").performScrollTo().assertIsDisplayed()
                toggle.performScrollTo().performClick()
                compose.onNodeWithTag("ai_rear_hidden_entry").assertDoesNotExist()
            }
        } finally {
            prefs.edit().apply {
                if (hadAllApps) putBoolean("all_apps", previousAllApps) else remove("all_apps")
            }.apply()
        }
    }

    private fun demoApps(): List<AiRearApp> {
        val context = instrument.targetContext
        val locale = Configuration(context.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("zh-CN"))
        }
        val catalog = AiRearAppCatalog.list(context.createConfigurationContext(locale))
        val preferred = listOf("com.android.settings", "com.google.android.calculator", "com.google.android.deskclock",
            "com.google.android.apps.maps", "com.android.chrome", "com.google.android.calendar")
        val sorted = catalog.sortedBy { preferred.indexOf(it.component.substringBefore('/')).takeIf { order -> order >= 0 } ?: 20 }
        check(sorted.size >= 6)
        return sorted.take(18).mapIndexed { index, app -> app.copy(canCast = index != sorted.take(18).lastIndex) }
    }

    private fun present(activity: ComposeTestHostActivity, dark: Boolean, font: Float = 1f,
        pageWindow: Boolean = true, body: @Composable () -> Unit,
    ) {
        activity.prepareMiuixWindow()
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        val configuration = Configuration(activity.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            fontScale = font
            setLocales(LocaleList.forLanguageTags("zh-CN"))
        }
        activity.setContentView(ComposeView(activity.createConfigurationContext(configuration)).apply {
            id = contentId
            setContent {
                AppTheme {
                    AiRearArtworkScope {
                        if (pageWindow) AppPageWindow(body) else body()
                    }
                }
            }
        })
    }

    private fun <A : ComponentActivity> captureActivityWindow(scene: ActivityScenario<A>): Bitmap {
        compose.waitForIdle()
        val ready = CountDownLatch(1)
        var frame: Bitmap? = null
        var status = PixelCopy.ERROR_UNKNOWN
        scene.onActivity { activity ->
            val window = activity.window
            val destination = Bitmap.createBitmap(window.decorView.width, window.decorView.height, Bitmap.Config.ARGB_8888)
            frame = destination
            PixelCopy.request(window, destination, { result ->
                status = result
                ready.countDown()
            }, Handler(Looper.getMainLooper()))
        }
        check(ready.await(5, TimeUnit.SECONDS) && status == PixelCopy.SUCCESS) { "Window frame copy failed: $status" }
        return requireNotNull(frame)
    }

    private fun capture(name: String, cropRear: Boolean = false, screenshot: Bitmap? = null) {
        compose.waitForIdle()
        val frame = screenshot ?: requireNotNull(instrument.uiAutomation.takeScreenshot())
        val area = if (cropRear) Bitmap.createBitmap(frame, (frame.width - 976) / 2,
            (frame.height - 596) / 2, 976, 596) else frame
        val width = if (area.width > area.height) 700 else 460
        val preview = Bitmap.createScaledBitmap(area, width, area.height * width / area.width, true)
        try {
            val buffer = ByteArrayOutputStream()
            check(preview.compress(Bitmap.CompressFormat.JPEG, 86, buffer))
            instrument.addResults(Bundle().apply { putString(name, Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)) })
        } finally {
            if (preview !== area) preview.recycle()
            if (area !== frame) area.recycle()
            frame.recycle()
        }
    }
}
