package top.zainzh.rearscreen

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import android.app.LocaleManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.LocaleList
import android.util.Base64
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsOff
import java.io.ByteArrayOutputStream
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RearDensityBulkUiTest {
    @get:Rule val compose = createAndroidComposeRule<DensityCompatibilityActivity>()

    @Test fun filterAndBulkActionsStaySeparateAndResetOnlyCatalogApps() {
        val context = compose.activity
        val preferences = RearDensityPreferences.preferences(context)
        val original = preferences.all.toMap()
        val localeManager = context.getSystemService(LocaleManager::class.java)
        val originalLocales = localeManager.applicationLocales

        try {
            val packages = context.packageManager
                .queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }
                .filter { it != context.packageName }
                .distinct()
            assertTrue("test requires multiple castable apps", packages.size > 1)

            localeManager.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            compose.waitUntil(10_000) { compose.activity.resources.configuration.locales[0].language == "zh" }
            val settings = "com.android.settings"
            val otherApp = packages.first { it != settings }
            val outsideCatalog = "rearscreen.fixture.notinstalled"
            assertTrue(outsideCatalog !in packages)
            RearDensityPreferences.setAllEnabled(context, packages, false)
            RearDensityPreferences.setLayoutDensity(context, settings, 240)
            RearDensityPreferences.setLayoutDensity(context, otherApp, 280)
            RearDensityPreferences.setEnabled(context, outsideCatalog, true)
            RearDensityPreferences.setLayoutDensity(context, outsideCatalog, 300)

            val search = compose.onNodeWithTag("density_app_search")
            val openSearch = compose.onNodeWithTag("density_open_search")
            val more = compose.onNodeWithTag("density_more")
            val filter = compose.onNodeWithTag("density_filter")
            val list = compose.onNodeWithTag("density_app_list")
            val settingsRow = "density_app_$settings"
            fun reveal(tag: String) = list.performScrollToNode(hasTestTag(tag))
            fun chooseMore(tag: String) {
                more.assertIsDisplayed().performClick()
                compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
            }
            fun chooseFilter(tag: String) {
                filter.assertIsDisplayed().performClick()
                compose.onNodeWithTag("density_bulk_reset").assertDoesNotExist()
                compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
            }

            val order = compose.onNodeWithText(compose.activity.getString(R.string.rear_density_name_order)).assertIsDisplayed()
            val orderBounds = order.fetchSemanticsNode().boundsInRoot
            val filterBounds = filter.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val listWidth = list.fetchSemanticsNode().boundsInRoot.width
            assertTrue("filter must be on the same line and to the right of the sort label",
                filterBounds.left >= orderBounds.right && filterBounds.center.y in orderBounds.top..orderBounds.bottom)
            compose.onNodeWithTag("app_alphabet_rail").assertDoesNotExist()
            compose.onNodeWithTag("app_alphabet_open").assertDoesNotExist()
            search.assertDoesNotExist()
            more.assertIsDisplayed()
            assertTrue(more.fetchSemanticsNode().boundsInRoot.left >= openSearch.fetchSemanticsNode().boundsInRoot.right)
            val title = compose.onNodeWithText(compose.activity.getString(R.string.rear_density_title)).assertIsDisplayed()
            val back = compose.onNodeWithTag("density_back").fetchSemanticsNode().boundsInRoot
            val headingGap = title.fetchSemanticsNode().boundsInRoot.left - back.right
            assertEquals("title starts directly after the shared header gap",
                16f * compose.activity.resources.displayMetrics.density, headingGap, 2f)
            val titleLayouts = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
            assertEquals("title text uses start alignment", 0f, titleLayouts.single().getLineLeft(0), .5f)
            filter.performClick()
            compose.onNodeWithTag("density_disabled_group").assertIsDisplayed()
            val menuBounds = compose.onNodeWithTag("density_filter_menu").fetchSemanticsNode().boundsInRoot
            assertTrue("three short filter choices should not cover half the portrait list", menuBounds.width < listWidth / 2)
            captureScreenshot("density-filter", includePopup = true)
            compose.onNodeWithTag("density_all_apps").performClick()
            more.performClick()
            compose.onNodeWithTag("density_bulk_reset").assertIsDisplayed()
            captureScreenshot("density-more", includePopup = true)
            compose.onNodeWithTag("density_bulk_reset").performClick()
            compose.onNodeWithTag("density_bulk_reset_cancel").performClick()

            packages.forEach { packageName ->
                val tag = "density_app_$packageName"
                reveal(tag)
                compose.onNodeWithTag(tag).assertIsDisplayed()
            }

            val playStore = compose.activity.packageManager.getApplicationInfo("com.android.vending", 0)
            val longLabel = compose.activity.packageManager.getApplicationLabel(playStore).toString()
            reveal("density_app_com.android.vending")
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(longLabel, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals("ordinary long title should fit without breaking", 1, layouts.single().lineCount)

            openSearch.assertIsDisplayed().performClick()
            search.assertIsDisplayed().performTextReplacement(settings)
            val row = compose.onNodeWithTag(settingsRow).assertIsDisplayed()
            val switch = compose.onNodeWithTag("density_toggle_$settings").assertIsDisplayed()
            val rowBounds = row.fetchSemanticsNode().boundsInRoot
            val switchBounds = switch.fetchSemanticsNode().boundsInRoot
            assertTrue("switch must occupy the trailing side", switchBounds.center.x > rowBounds.center.x)
            compose.onNodeWithTag("density_open_search").assertDoesNotExist()
            switch.assertIsOff()
            val dpiEditor = compose.onNodeWithTag("density_dpi_$settings")
            fun assertDpi(value: Int) = dpiEditor.assertIsDisplayed().assert(SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription, compose.activity.getString(R.string.rear_density_layout_value, value)))
            assertDpi(240)
            dpiEditor.performClick()
            val dpiInput = compose.onNodeWithTag("density_dpi_input").assertTextContains("240")
            compose.onNodeWithText(compose.activity.getString(R.string.rear_density_layout_off_help)).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.rear_density_layout_input)).assertIsDisplayed()
            dpiInput.performTextReplacement("260")
            compose.onNodeWithTag("density_dpi_save").performClick()
            assertEquals(260, RearDensityPreferences.layoutDensity(context, settings))
            switch.assertIsOff()
            assertDpi(260)
            more.assertIsDisplayed().performClick()
            compose.onNodeWithTag("density_enabled_group").assertDoesNotExist()
            compose.onNodeWithTag("density_bulk_disable").assertIsDisplayed()
            compose.onNodeWithTag("density_bulk_reset").assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.rear_density_bulk_summary, packages.size)).assertIsDisplayed()
            compose.onNodeWithTag("density_bulk_enable").assertIsDisplayed().performClick()
            waitUntil { packages.all { RearDensityPreferences.enabled(context, it) } }
            assertEquals(260, RearDensityPreferences.layoutDensity(context, settings))
            chooseMore("density_bulk_disable")
            waitUntil { packages.none { RearDensityPreferences.enabled(context, it) } }
            assertEquals(280, RearDensityPreferences.layoutDensity(context, otherApp))
            search.assertTextContains(settings)

            chooseFilter("density_enabled_group")
            row.assertDoesNotExist()
            chooseFilter("density_disabled_group")
            reveal("density_toggle_$settings")
            switch.assertIsOff().performClick()
            waitUntil { RearDensityPreferences.enabled(context, settings) }
            row.assertDoesNotExist()
            chooseFilter("density_all_apps")
            reveal("density_dpi_$settings")
            compose.onNodeWithTag("density_dpi_$settings").performClick()
            compose.onNodeWithTag("density_dpi_input").assertTextContains("260")
            compose.onNodeWithText(compose.activity.getString(R.string.rear_density_layout_cancel)).performClick()
            assertTrue(RearDensityPreferences.enabled(context, settings))

            chooseFilter("density_enabled_group")
            compose.activityRule.scenario.recreate()
            search.assertIsDisplayed().assertTextContains(settings)
            row.assertIsDisplayed()
            chooseMore("density_bulk_reset")
            compose.onNodeWithText(compose.activity.getString(R.string.rear_density_bulk_reset_message,
                packages.size, VirtualCastRequest.DEFAULT_DENSITY_DPI)).assertIsDisplayed()
            compose.onNodeWithTag("density_bulk_reset_cancel").performClick()
            assertTrue(RearDensityPreferences.enabled(context, settings))
            assertEquals(260, RearDensityPreferences.layoutDensity(context, settings))
            chooseMore("density_bulk_reset")
            compose.onNodeWithTag("density_bulk_reset_confirm").performClick()
            waitUntil { packages.none { RearDensityPreferences.enabled(context, it) || RearDensityPreferences.layoutDensity(context, it) != 0 } }
            assertTrue(RearDensityPreferences.enabled(context, outsideCatalog))
            assertEquals(300, RearDensityPreferences.layoutDensity(context, outsideCatalog))
            row.assertDoesNotExist()
            chooseFilter("density_all_apps")
            switch.assertIsOff()
            assertDpi(VirtualCastRequest.DEFAULT_DENSITY_DPI)
            row.assertIsDisplayed()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            search.assertDoesNotExist()
            openSearch.assertIsDisplayed()
            more.assertIsDisplayed()

        } finally {
            val editor = preferences.edit().clear()
            original.forEach { (key, value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is String -> editor.putString(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            editor.commit()
            localeManager.applicationLocales = originalLocales
        }
    }

    @Test fun toolbarMenuAndTrailingSwitchFitInDarkLargeLandscape() {
        val scene = compose.activityRule.scenario
        scene.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        scene.onActivity { activity ->
            val densityPage = DensityCompatibilityPage(activity, null)
            val darkLarge = Configuration(activity.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
                fontScale = 1.6f
                setLocales(LocaleList.forLanguageTags("zh-CN"))
            }
            val themed = activity.createConfigurationContext(darkLarge)
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            activity.setContentView(ComposeView(activity).apply {
                setContent {
                    CompositionLocalProvider(
                        LocalContext provides themed,
                        LocalConfiguration provides darkLarge,
                        LocalDensity provides Density(themed.resources.displayMetrics.density, darkLarge.fontScale),
                    ) { AppTheme { AppPageWindow { densityPage.Content({}) } } }
                }
            })
        }
        val openSearch = compose.onNodeWithTag("density_open_search").assertIsDisplayed()
        val more = compose.onNodeWithTag("density_more").assertIsDisplayed()
        val list = compose.onNodeWithTag("density_app_list")
        val rowTag = "density_app_com.android.settings"
        list.performScrollToIndex(2)
        list.performScrollToNode(hasTestTag(rowTag))
        val appBounds = compose.onNodeWithTag(rowTag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val toggleBounds = compose.onNodeWithTag("density_toggle_com.android.settings")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(toggleBounds.center.x > appBounds.center.x)
        assertTrue(more.fetchSemanticsNode().boundsInRoot.left >= openSearch.fetchSemanticsNode().boundsInRoot.right)
        captureScreenshot("density-dark-large")
        list.performScrollToIndex(0)
        compose.onNodeWithTag("density_filter").assertIsDisplayed().performClick()
        compose.onNodeWithTag("density_disabled_group").assertIsDisplayed().performClick()
        openSearch.performClick()
        compose.onNodeWithTag("density_app_search").assertIsDisplayed()
        more.performClick()
        compose.onNodeWithTag("density_bulk_enable").assertIsDisplayed()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue("bulk preference update did not complete", condition())
    }

    private fun captureScreenshot(label: String, includePopup: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = if (includePopup) checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            else compose.onRoot().captureToImage().asAndroidBitmap()
        val width = when {
            includePopup -> 360
            image.width > image.height -> 760
            else -> 470
        }
        val bitmap = Bitmap.createScaledBitmap(image, width, image.height * width / image.width, true)
        try {
            val stream = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, if (includePopup) 69 else 83, stream))
            instrumentation.addResults(Bundle().apply {
                putString(label, Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (bitmap !== image) bitmap.recycle()
            if (includePopup) image.recycle()
        }
    }
}
