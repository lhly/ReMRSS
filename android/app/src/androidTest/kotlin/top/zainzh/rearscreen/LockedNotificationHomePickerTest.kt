package top.zainzh.rearscreen

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LockedNotificationHomeFixtureActivity : Activity()

class LockedNotificationHomePickerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun theLockedHomePickerRequiresIndividualChoiceAndRemovingSourceRevokesIt() {
        val activity = compose.activity
        val prefs = activity.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
        val sourceKey = "notification_selected_apps"
        val homeKey = RearNotificationCastRequest.HOME_APPS_PREF
        val fixture = instrumentation.context.packageName
        val settings = "com.android.settings"
        val fixtureTag = "picker_app_" + fixture
        val lockedTag = "picker_locked_" + fixture
        val oldSources = prefs.getStringSet(sourceKey, emptySet()).orEmpty().toSet()
        val oldHomes = prefs.getStringSet(homeKey, emptySet()).orEmpty().toSet()
        val sources = setOf(fixture, settings)
        var model: AppPickerModel? = null
        var permissionReady = false

        fun render(restored: Bundle? = null) {
            compose.runOnUiThread {
                model?.destroy()
                val modal = MiuixDialogUi(activity)
                val pickerModel = AppPickerModel(activity, restored, Runnable {}, modal, Runnable {},
                    lockedHomeSupported = true, canUseLockedHome = { permissionReady })
                model = pickerModel
                val picker = ComposeView(activity).apply {
                    setContent {
                        AppTheme {
                            Box(Modifier.fillMaxSize().background(AppPalette.background())
                                .windowInsetsPadding(WindowInsets.safeDrawing)) {
                                pickerModel.Content()
                            }
                        }
                    }
                }
                activity.setContentView(android.widget.FrameLayout(activity).apply {
                    addView(picker, android.widget.FrameLayout.LayoutParams(-1, -1))
                    addView(modal.view, android.widget.FrameLayout.LayoutParams(-1, -1))
                })
            }
            compose.waitUntil(5_000) { model?.loading == false }
        }
        fun fixtureCheckbox() = compose.onNodeWithTag(fixtureTag)
        fun lockedSwitch() = compose.onNodeWithTag(lockedTag)
        fun waitForLockedSwitch() = compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(lockedTag)).fetchSemanticsNodes().isNotEmpty()
        }

        try {
            prefs.edit().putStringSet(sourceKey, sources).putStringSet(homeKey, setOf(fixture)).commit()
            render(Bundle().apply { putBoolean("native_locked_home_picker", true) })
            compose.onNodeWithTag("picker_selected").assertDoesNotExist()
            compose.onNodeWithTag("picker_selected_heading").assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.app_catalog_locked_column)).assertIsDisplayed()
            compose.onNodeWithTag("picker_app_$settings").assertIsDisplayed()
            compose.onNodeWithTag("picker_app_$settings").assertIsOn()
            waitForLockedSwitch()
            captureSelected()
            lockedSwitch().assertIsOn().performTouchInput { click() }
            lockedSwitch().assertIsOff()
            fixtureCheckbox().assertIsOn()
            assertEquals(sources, prefs.getStringSet(sourceKey, emptySet()))
            assertEquals(emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))

            lockedSwitch().performTouchInput { click() }
            compose.onNodeWithText(activity.getString(R.string.ui_notification_locked_home_connection_required)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.ui_cancel)).performClick()
            lockedSwitch().assertIsOff()
            assertEquals(emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))

            compose.runOnIdle { permissionReady = true }
            lockedSwitch().performTouchInput { click() }
            compose.onNodeWithText(activity.getString(R.string.ui_notification_locked_home_warning)).assertIsDisplayed()
            val appInfo = activity.packageManager.getApplicationInfo(fixture, 0)
            val name = activity.packageManager.getApplicationLabel(appInfo).toString()
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked_title, name)).assertIsDisplayed()
            assertEquals(emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked)).performClick()
            lockedSwitch().assertIsOn()
            assertEquals(setOf(fixture), prefs.getStringSet(homeKey, emptySet()))

            fixtureCheckbox().assertIsOn().performClick()
            compose.onNodeWithText(activity.getString(R.string.ui_notification_disable_source_revokes_home)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.ui_cancel)).performClick()
            assertEquals(sources, prefs.getStringSet(sourceKey, emptySet()))
            assertEquals(setOf(fixture), prefs.getStringSet(homeKey, emptySet()))
            fixtureCheckbox().assertIsOn().performClick()
            compose.onNodeWithText(activity.getString(R.string.ui_notification_disable_source_confirm)).performClick()
            assertEquals(setOf(settings), prefs.getStringSet(sourceKey, emptySet()))
            assertEquals(emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            lockedSwitch().assertDoesNotExist()
        } finally {
            compose.runOnUiThread { model?.destroy() }
            prefs.edit().putStringSet(sourceKey, oldSources).putStringSet(homeKey, oldHomes).commit()
        }
    }

    @Test fun productionPickerResumesLockedHomeChoiceOnlyOnItsOriginalPageAndStillConfirms() {
        val activity = compose.activity
        val prefs = activity.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
        val sourceKey = "notification_selected_apps"
        val homeKey = RearNotificationCastRequest.HOME_APPS_PREF
        val fixture = instrumentation.context.packageName
        val oldSources = prefs.getStringSet(sourceKey, emptySet()).orEmpty().toSet()
        val oldHomes = prefs.getStringSet(homeKey, emptySet()).orEmpty().toSet()
        val oldAction = prefs.getString(NotificationTapAction.PREF, null)
        val oldServiceEnabled = prefs.getBoolean("notification_service_enabled", false)
        val listener = java.util.concurrent.atomic.AtomicBoolean(false)
        val backendReady = java.util.concurrent.atomic.AtomicBoolean(true)
        class Signals : SettingsController.NotificationGateSignals {
            override fun listenerGranted() = listener.get()
            override fun taskServiceReady() = true
            override fun lockedHomeSupported() = true
            override fun lockedHomeReady() = backendReady.get()
        }
        var controller: SettingsController? = null
        try {
            prefs.edit().putStringSet(sourceKey, setOf(fixture)).putStringSet(homeKey, emptySet())
                .putBoolean("notification_service_enabled", true)
                .putString(NotificationTapAction.PREF, NotificationTapAction.REAR.value).commit()
            compose.runOnUiThread {
                val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
                (field.get(activity) as SettingsController).destroy()
                val state = Bundle().apply { putInt("native_page", 0); putInt("native_route_version", 2) }
                controller = SettingsController(activity, state, ReleaseUpdateChecker(), false, Signals())
                field.set(activity, controller)
                activity.setContentView(controller!!.view)
                controller!!.onResume()
            }

            fun openPicker() {
                compose.onNodeWithContentDescription(NativeStrings.get(activity, "notifications_title")).performClick()
                compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_apps_entry"))
                compose.onNodeWithTag("notification_apps_entry").performClick()
            }
            fun lockedSwitch() = compose.onNodeWithTag("picker_locked_$fixture")
            fun startListenerRecovery() {
                openPicker()
                compose.waitUntil(8_000) {
                    compose.onAllNodes(hasTestTag("picker_locked_$fixture")).fetchSemanticsNodes().isNotEmpty()
                }
                lockedSwitch().assertIsOff().performTouchInput { click() }
                compose.onNodeWithTag("modal_message").assertTextContains(
                    activity.getString(R.string.ui_notification_listener_missing))
                compose.onNodeWithTag("modal_action_0").performClick()
                compose.waitUntil(8_000) {
                    instrumentation.uiAutomation.rootInActiveWindow?.packageName == "com.android.settings"
                }
            }

            startListenerRecovery()
            listener.set(true)
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(8_000) {
                compose.onAllNodesWithText(activity.getString(R.string.ui_notification_locked_home_warning))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_locked_home_warning))
            assertEquals("returning through the host must still require explicit confirmation",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))

            listener.set(false)
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked)).performClick()
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_listener_missing))
            assertEquals("a revoked prerequisite must block a stale confirmation",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            compose.onNodeWithTag("modal_action_0").performClick()
            compose.waitUntil(8_000) {
                instrumentation.uiAutomation.rootInActiveWindow?.packageName == "com.android.settings"
            }
            listener.set(true)
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(8_000) {
                compose.onAllNodesWithText(activity.getString(R.string.ui_notification_locked_home_warning))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_locked_home_warning))
            assertEquals("restoring access returns to a fresh final confirmation",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            backendReady.set(false)
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked)).performClick()
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_connection_missing))
            assertEquals("loss of backend readiness also blocks a stale confirmation",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            compose.onNodeWithText(activity.getString(R.string.ui_cancel)).performClick()
            backendReady.set(true)
            lockedSwitch().assertIsOff().performTouchInput { click() }
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked)).performClick()
            lockedSwitch().assertIsOn()
            assertEquals(setOf(fixture), prefs.getStringSet(homeKey, emptySet()))

            lockedSwitch().performTouchInput { click() }
            assertEquals(emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
            compose.onNodeWithTag("app_picker_back").performClick()
            listener.set(false)
            startListenerRecovery()
            compose.activityRule.scenario.onActivity { resumedActivity ->
                val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
                (field.get(resumedActivity) as SettingsController).openNavigationTarget(0)
            }
            listener.set(true)
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("home_list").assertIsDisplayed()
            compose.onAllNodesWithText(activity.getString(R.string.ui_notification_locked_home_warning))
                .assertCountEquals(0)
            assertEquals("leaving the package-selection page cancels the pending locked-home choice",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))

            listener.set(true)
            openPicker()
            compose.waitUntil(8_000) {
                compose.onAllNodes(hasTestTag("picker_locked_$fixture")).fetchSemanticsNodes().isNotEmpty()
            }
            lockedSwitch().assertIsOff().performTouchInput { click() }
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_locked_home_warning))
            compose.activityRule.scenario.onActivity { resumedActivity ->
                val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
                (field.get(resumedActivity) as SettingsController).openNavigationTarget(0)
            }
            compose.onNodeWithTag("modal_message").assertTextContains(
                activity.getString(R.string.ui_notification_locked_home_warning))
            compose.onNodeWithText(activity.getString(R.string.app_catalog_allow_locked)).assertIsDisplayed().performClick()
            compose.onNodeWithTag("home_list").assertIsDisplayed()
            assertEquals("a confirmation left open across navigation cannot grant the package",
                emptySet<String>(), prefs.getStringSet(homeKey, emptySet()))
        } finally {
            controller?.let { compose.runOnUiThread { it.destroy() } }
            val edit = prefs.edit().putStringSet(sourceKey, oldSources).putStringSet(homeKey, oldHomes)
                .putBoolean("notification_service_enabled", oldServiceEnabled)
            if (oldAction == null) edit.remove(NotificationTapAction.PREF)
            else edit.putString(NotificationTapAction.PREF, oldAction)
            edit.commit()
        }
    }

    private fun captureSelected() {
        val full = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val scaled = Bitmap.createScaledBitmap(full, 400, full.height * 400 / full.width, true)
        try {
            val bytes = ByteArrayOutputStream().use {
                check(scaled.compress(Bitmap.CompressFormat.JPEG, 77, it))
                it.toByteArray()
            }
            instrumentation.addResults(Bundle().apply {
                putString("notification-selected", Base64.encodeToString(bytes, Base64.NO_WRAP))
            })
        } finally {
            if (scaled !== full) scaled.recycle()
            full.recycle()
        }
    }
}
