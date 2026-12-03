package top.zainzh.rearscreen

import android.app.Instrumentation
import android.app.LocaleManager
import android.content.ClipboardManager
import android.os.Bundle
import android.os.LocaleList
import android.util.Base64
import android.graphics.Bitmap
import android.content.Intent
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream

class SettingsComposeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun s(key: String) = NativeStrings.get(compose.activity, key)
    private fun s(resource: Int) = compose.activity.getString(resource)
    private fun tab(key: String) { compose.onNodeWithContentDescription(s(key)).performClick() }
    private fun row(key: String, list: String): SemanticsNodeInteraction {
        compose.onNodeWithTag(list).performScrollToNode(hasText(s(key)))
        val node = compose.onNodeWithText(s(key))
        val bottom = node.fetchSemanticsNode().boundsInRoot.bottom
        val top = compose.onNodeWithContentDescription(s("screen_title")).fetchSemanticsNode().boundsInRoot.top
        if (bottom > top - 16f) compose.onNodeWithTag(list).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, bottom - top + 32f) }
        return node
    }
    @Test fun aboutKeepsCreditsAndCompleteSelectableOfflineLicense() {
        tab("nav_settings")
        compose.onNodeWithText(s("diagnostics")).performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText(s("license")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(s("license")).performScrollTo().performClick()
        compose.onNodeWithText("GNU GENERAL PUBLIC LICENSE", substring = true).assertExists()
        compose.onNodeWithText("https://www.gnu.org/licenses/why-not-lgpl.html", substring = true).assertExists()
        compose.onNodeWithText("MIUIX-LICENSE.txt", substring = true).assertExists()
        compose.onNodeWithText(s("confirm")).performClick()
        compose.onNodeWithText(s("about")).performClick()
        compose.onNodeWithText(s(R.string.app_name)).assertExists()
        compose.onNodeWithText("ReMRSS", substring = true).assertDoesNotExist()
        compose.onNodeWithText(s("version_label").replace("{0}", BuildConfig.VERSION_NAME)).assertExists()
        compose.onNodeWithText(s("author_anti")).assertExists()
    }
    @Test fun aboutLinksAndAutomationKeepTheirDestinations() {
        val opened = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                opened.set(intent); return Instrumentation.ActivityResult(0, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            tab("nav_settings")
            compose.onNodeWithText(s("about")).performClick()
            listOf("project_repository" to ProjectInfo.REPOSITORY, "issue_feedback" to ProjectInfo.urlForAction("openFeedback"),
                "author_anti" to ProjectInfo.urlForAction("openOriginalProject")).forEach { (key, target) ->
                compose.onNodeWithText(s(key)).performClick(); assertEquals(target, opened.get().dataString)
            }
            compose.onNodeWithTag("about_details_back").performClick()
            compose.onNodeWithText(s("uri_title")).performClick()
            compose.onNodeWithText(BuildConfig.URI_SCHEME + "://switch?current=1", substring = true).assertExists()
            compose.onNodeWithTag("automation_copy_switch").assertExists()
        } finally { instrumentation.removeMonitor(monitor) }
    }
    @Test fun automationCopiesEachExactUriAndReturnsToMore() = withChineseLocale {
        tab("nav_settings")
        row("uri_title", "settings_list").performClick()
        compose.onNodeWithTag("automation_sheet").assertIsDisplayed()
        capturePagePolish("automation")
        val clipboard = compose.activity.getSystemService(ClipboardManager::class.java)
        for ((tag, suffix) in listOf("switch" to "switch?current=1", "return" to "return?current=1",
                "screenshot" to "screenshot", "config" to "config?dpi=300&rotation=0")) {
            compose.onNodeWithTag("automation_copy_$tag").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals("${BuildConfig.URI_SCHEME}://$suffix", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            }
            compose.onNodeWithTag("automation_copy_$tag").assertTextContains(s("copied"))
        }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("automation_sheet").assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("automation_sheet").assertDoesNotExist()
        compose.onNodeWithTag("settings_list").assertIsDisplayed()
    }

    @Test fun pausedNotificationForwardingHasOneContextualGrantAction() = withChineseLocale {
        org.junit.Assume.assumeFalse(PermissionChecks.listenerGranted(compose.activity))
        val prefs = NativePreferences(compose.activity)
        val original = prefs.getBoolean("notification_service_enabled")
        val opened = AtomicReference<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS &&
                    intent.action != android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) return null
                opened.set(intent)
                return Instrumentation.ActivityResult(0, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            prefs.putBoolean("notification_service_enabled", true)
            compose.activityRule.scenario.recreate()
            tab("notifications_title")
            compose.onNodeWithTag("notification_service_switch").assertIsOn()
            compose.onNodeWithTag("notification_forwarding_status")
                .assertTextContains(s(R.string.ui_notification_forwarding_paused))
                .assertTextContains(s(R.string.ui_notification_listener_missing))
            compose.onNodeWithTag("notification_apps_entry").assertIsDisplayed()
            compose.onNodeWithText(s("notification_permission")).assertDoesNotExist()
            capturePagePolish("notification")
            compose.onNodeWithTag("notification_grant_listener").performClick()
            compose.runOnIdle {
                assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, opened.get()?.action)
                assertEquals(android.content.ComponentName(compose.activity, NotificationService::class.java).flattenToString(),
                    opened.get()?.getStringExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME))
                assertTrue(prefs.getBoolean("notification_service_enabled"))
            }
            compose.onNodeWithTag("notification_service_switch").performClick().assertIsOff()
            compose.onNodeWithText(s(R.string.ui_notification_forwarding_paused)).assertDoesNotExist()
            compose.onNodeWithTag("notification_grant_listener").assertIsDisplayed()
        } finally {
            instrumentation.removeMonitor(monitor)
            prefs.putBoolean("notification_service_enabled", original)
        }
    }

    @Test fun notificationAutomationAndRecoveryFitInDarkLargeLandscape() {
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val night = shell("cmd uimode night").substringAfterLast(' ')
        val font = shell("settings get system font_scale")
        val auto = shell("settings get system accelerometer_rotation")
        val rotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        val prefs = NativePreferences(compose.activity)
        val oldAnimation = prefs.getBoolean("charging_animation_enabled")
        val oldAlways = prefs.getBoolean("charging_always_on_enabled")
        try {
            prefs.putBoolean("charging_animation_enabled", false)
            prefs.putBoolean("charging_always_on_enabled", true)
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            shell("wm user-rotation -d 0 lock 1")
            compose.waitUntil(10_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES &&
                    config.fontScale == 1.6f
            }
            tab("notifications_title")
            if (!PermissionChecks.listenerGranted(compose.activity)) {
                compose.onNodeWithTag("notification_grant_listener").assertIsDisplayed()
            }
            compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_apps_entry"))
            compose.onNodeWithTag("notification_apps_entry").assertIsDisplayed()
            compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_click_action_entry"))
            compose.onNodeWithTag("notification_click_action_entry").performClick()
            compose.onNodeWithTag("modal_action_3").performScrollTo().assertIsDisplayed()
            capturePagePolish("guide-landscape")
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("setting_guide_sheet").assertDoesNotExist()
            tab("screen_title")
            compose.onNodeWithTag("home_list").performScrollToNode(hasTestTag("charging_settings_entry"))
            compose.onNodeWithTag("charging_settings_entry").performClick()
            compose.onNodeWithTag("rear_settings_12_list").performScrollToNode(hasTestTag("setting_recovery_link"))
            val link = compose.onNodeWithTag("setting_recovery_link").assertIsDisplayed()
            // Navigation semantics publish before the last visual transition frame.
            android.os.SystemClock.sleep(300)
            capturePagePolish("paused-link-landscape")
            link.performClick()
            compose.onNodeWithTag("modal_action_0").performScrollTo().assertIsDisplayed().assertIsOff()
            capturePagePolish("prerequisite-switch-landscape")
            compose.onNodeWithTag("modal_action_1").performScrollTo().assertIsDisplayed().performClick()
            assertFalse(prefs.getBoolean("charging_animation_enabled"))
            assertTrue(prefs.getBoolean("charging_always_on_enabled"))
            compose.onNodeWithTag("charging_settings_back").performClick()
            compose.onNodeWithTag("home_list").assertIsDisplayed()

            tab("nav_settings")
            row("uri_title", "settings_list").performClick()
            compose.onNodeWithTag("automation_copy_config").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("automation_copy_config").assertTextContains(s("copied"))
            capturePagePolish("automation-landscape")
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("automation_sheet").assertDoesNotExist()
            compose.onNodeWithTag("settings_list").assertIsDisplayed()
        } finally {
            prefs.putBoolean("charging_animation_enabled", oldAnimation)
            prefs.putBoolean("charging_always_on_enabled", oldAlways)
            shell("cmd uimode night $night")
            shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
            shell(if (auto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $rotation")
        }
    }

    private fun withChineseLocale(body: () -> Unit) {
        val locales = compose.activity.getSystemService(LocaleManager::class.java)
        val old = locales.applicationLocales
        try {
            locales.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            compose.waitUntil(10_000) { compose.activity.resources.configuration.locales[0].language == "zh" }
            body()
        } finally {
            locales.applicationLocales = old
        }
    }

    private fun capturePagePolish(name: String) {
        compose.waitForIdle()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = if (bitmap.width > bitmap.height) 660 else 420
        val image = Bitmap.createScaledBitmap(bitmap, width, bitmap.height * width / bitmap.width, true)
        try {
            val buffer = ByteArrayOutputStream()
            check(image.compress(Bitmap.CompressFormat.JPEG, 82, buffer))
            instrumentation.addResults(Bundle().apply {
                putString("polish-$name", Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (image !== bitmap) image.recycle()
            bitmap.recycle()
        }
    }

    @Test fun proxyChoiceSurvivesPageAndActivityRecreation() {
        val prefs = compose.activity.getSharedPreferences("mrss_settings", 0)
        val old = UpdateNetwork.proxyEnabled(compose.activity)
        try {
            tab("nav_settings"); row("update_proxy", "settings_list").performClick()
            assertEquals(!old, UpdateNetwork.proxyEnabled(compose.activity))
            tab("notifications_title"); tab("nav_settings")
            compose.activityRule.scenario.recreate()
            row("update_proxy", "settings_list").let { if (old) it.assertIsOff() else it.assertIsOn() }
        } finally { prefs.edit().putBoolean("update_proxy_enabled", old).commit() }
    }
    @Test fun privacyTogglePreservesServicePreferencesOnRecreation() {
        val prefs = NativePreferences(compose.activity)
        val old = prefs.getBoolean("notification_privacy_hide_title")
        try {
            tab("notifications_title")
            compose.onNodeWithText(s("privacy_section")).performClick()
            compose.onNodeWithTag("notification_privacy_list").performScrollToNode(hasText(s("hide_notification_title")))
            compose.onNodeWithText(s("hide_notification_title")).performClick()
            assertEquals(!old, prefs.getBoolean("notification_privacy_hide_title"))
            assertEquals(!old, compose.activity.getSharedPreferences("FlutterSharedPreferences", 0).getBoolean("flutter.notification_privacy_hide_title", old))
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("notification_privacy_list").performScrollToNode(hasText(s("hide_notification_title")))
            compose.onNodeWithText(s("hide_notification_title")).let { if (old) it.assertIsOff() else it.assertIsOn() }
        } finally { prefs.putBoolean("notification_privacy_hide_title", old) }
    }
    @Test fun appSearchSystemFilterAndBulkActionsOnlyAffectVisibleApps() {
        val prefs = compose.activity.getSharedPreferences("mrss_settings", 0)
        val old = prefs.getStringSet("notification_selected_apps", emptySet())!!.toSet()
        val locales = compose.activity.getSystemService(android.app.LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        try {
            locales.applicationLocales = android.os.LocaleList.forLanguageTags("zh-CN")
            compose.waitUntil(10_000) { compose.activity.resources.configuration.locales[0].language == "zh" }
            prefs.edit().putStringSet("notification_selected_apps", setOf("outside.app")).commit()
            tab("notifications_title"); row("notification_apps", "notifications_list").performClick()
            val more = compose.onNodeWithTag("picker_more")
            val searchButton = compose.onNodeWithTag("picker_open_search").assertIsDisplayed()
            compose.onNodeWithTag("app_search").assertDoesNotExist()
            assertTrue(searchButton.fetchSemanticsNode().boundsInRoot.right <= more.fetchSemanticsNode().boundsInRoot.left)
            compose.onNodeWithTag("picker_select_visible").assertDoesNotExist()
            more.performClick()
            compose.onNodeWithTag("picker_system_apps_toggle").performClick().assertIsOn()
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").close()
            compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("picker_more_menu")).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("app_alphabet_open").assertDoesNotExist()
            compose.onNodeWithTag("app_alphabet_rail").assertDoesNotExist()
            compose.onNodeWithTag("picker_selected").assertDoesNotExist()
            compose.onNodeWithTag("picker_selected_heading").assertDoesNotExist()
            captureNotificationPicker("notification-full")
            searchButton.performClick()
            compose.onNodeWithTag("app_search").performTextReplacement("com.android.settings")
            compose.runOnIdle {
                compose.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    .hideSoftInputFromWindow(compose.activity.window.decorView.windowToken, 0)
            }
            compose.waitUntil(5000) { compose.onAllNodes(hasText("com.android.settings") and isToggleable()).fetchSemanticsNodes().isNotEmpty() }
            more.performClick()
            val selectVisible = compose.onNodeWithTag("picker_select_visible")
            selectVisible.assertTextContains(s(R.string.app_catalog_select_all))
            compose.onNodeWithText(s(R.string.app_catalog_batch_search)).assertIsDisplayed()
            captureNotificationPicker("notification-menu")
            selectVisible.performClick()
            compose.waitForIdle()
            val selected = prefs.getStringSet("notification_selected_apps", emptySet())!!
            assertTrue(selected.containsAll(setOf("outside.app", "com.android.settings")))
            assertTrue(selected.all { it == "outside.app" || it.contains("com.android.settings") })
            compose.onNodeWithTag("picker_selected_heading").assertIsDisplayed()
            compose.onNodeWithTag("picker_app_com.android.settings").assertIsOn()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("app_search").assertTextContains("com.android.settings")
            more.performClick()
            compose.onNodeWithTag("picker_system_apps_toggle").assertIsOn()
            compose.onNodeWithTag("picker_clear_visible").assertTextContains(
                s(R.string.app_catalog_clear_all)
            ).performClick()
            assertEquals(setOf("outside.app"), prefs.getStringSet("notification_selected_apps", emptySet()))
            compose.onNodeWithTag("picker_selected_heading").assertDoesNotExist()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("app_search").assertDoesNotExist()
            compose.onNodeWithTag("app_picker_list").assertIsDisplayed()
            searchButton.assertIsDisplayed()
        } finally {
            prefs.edit().putStringSet("notification_selected_apps", old).commit()
            locales.applicationLocales = oldLocales
        }
    }

    private fun captureNotificationPicker(label: String) {
        val full = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val scaled = Bitmap.createScaledBitmap(full, 400, full.height * 400 / full.width, true)
        try {
            val bytes = java.io.ByteArrayOutputStream().use {
                check(scaled.compress(Bitmap.CompressFormat.JPEG, 76, it))
                it.toByteArray()
            }
            instrumentation.addResults(android.os.Bundle().apply {
                putString(label, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            })
        } finally {
            if (scaled !== full) scaled.recycle()
            full.recycle()
        }
    }

    @Test fun notificationTapModeKeepsLegacyChoicesAndPersistsRearChoice() {
        val prefs = NativePreferences(compose.activity)
        org.junit.Assume.assumeTrue(PermissionChecks.listenerGranted(compose.activity) && prefs.getBoolean("notification_service_enabled"))
        compose.waitUntil(10_000) { compose.activity.isTaskServiceReady() }
        val saved = compose.activity.getSharedPreferences("mrss_settings", android.content.Context.MODE_PRIVATE)
        val savedAction = saved.getString(NotificationTapAction.PREF, null)
        val oldAction = prefs.notificationClickAction()
        assertEquals(s(R.string.ui_notification_click_open_rear_idle), s("notification_click_open_rear_idle"))
        fun scrollToChoice() {
            compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_click_action_entry"))
        }
        fun openChoices() {
            scrollToChoice()
            compose.onNodeWithTag("notification_click_action_entry").performClick()
        }
        fun pick(index: Int, label: String) {
            compose.onNodeWithTag("modal_action_$index").assertTextContains(s(label)).performScrollTo().performClick()
        }
        try {
            tab("notifications_title")
            openChoices()
            pick(2, "notification_click_open_rear_idle")
            assertTrue(prefs.getBoolean(RearNotificationCastRequest.PREF))
            assertFalse(prefs.isNotificationDismissOnly())
            compose.activityRule.scenario.recreate()
            scrollToChoice()
            compose.onNodeWithText(s("notification_click_open_rear_idle")).assertIsDisplayed()
            openChoices()
            pick(3, "notification_click_dismiss")
            assertTrue(prefs.isNotificationDismissOnly())
            assertFalse(prefs.getBoolean(RearNotificationCastRequest.PREF))
            openChoices()
            pick(0, "notification_click_open")
            assertFalse(prefs.isNotificationDismissOnly())
            assertFalse(prefs.getBoolean(RearNotificationCastRequest.PREF))
        } finally {
            prefs.setNotificationClickAction(oldAction)
            if (savedAction == null) saved.edit().remove(NotificationTapAction.PREF).commit()
        }
    }

    @Test fun cancellingChargingAnimationStopKeepsBothPreferences() {
        val prefs = NativePreferences(compose.activity)
        val oldAnimation = prefs.getBoolean("charging_animation_enabled")
        val oldAlways = prefs.getBoolean("charging_always_on_enabled")
        try {
            prefs.putBoolean("charging_animation_enabled", true)
            prefs.putBoolean("charging_always_on_enabled", true)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("charging_settings_entry").performScrollTo().performClick()
            compose.onNodeWithText(s("charging_animation")).assertIsOn().performClick()
            compose.onNodeWithText(s(R.string.ui_charging_pause_always_confirm)).assertIsDisplayed()
            compose.onNodeWithText(s("cancel")).performClick()
            assertTrue(prefs.getBoolean("charging_animation_enabled"))
            assertTrue(prefs.getBoolean("charging_always_on_enabled"))
        } finally {
            prefs.putBoolean("charging_animation_enabled", oldAnimation)
            prefs.putBoolean("charging_always_on_enabled", oldAlways)
        }
    }

    @Test fun turningOnChargingAlwaysOnOffersTheActualPrerequisiteSwitch() = withChineseLocale {
        val prefs = NativePreferences(compose.activity)
        val oldAnimation = prefs.getBoolean("charging_animation_enabled")
        val oldAlways = prefs.getBoolean("charging_always_on_enabled")
        try {
            prefs.putBoolean("charging_animation_enabled", false)
            prefs.putBoolean("charging_always_on_enabled", false)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("charging_settings_entry").performScrollTo().performClick()
            compose.onNodeWithTag("charging_always_on_enabled").assertIsOff().performClick()
            compose.onNodeWithTag("setting_guide_sheet").assertIsDisplayed()
            compose.onNodeWithTag("modal_action_0").assertIsOff().assertTextContains(s("charging_animation"))
            capturePagePolish("prerequisite-switch")
            compose.onNodeWithTag("modal_action_1").performClick()
            compose.onNodeWithTag("charging_always_on_enabled").assertIsOff()
            assertFalse(prefs.getBoolean("charging_animation_enabled"))
            assertFalse(prefs.getBoolean("charging_always_on_enabled"))
        } finally {
            prefs.putBoolean("charging_animation_enabled", oldAnimation)
            prefs.putBoolean("charging_always_on_enabled", oldAlways)
        }
    }

    @Test fun pausedChargingKeepsSavedStateAndLinkOpensTheSameSwitch() = withChineseLocale {
        val prefs = NativePreferences(compose.activity)
        val oldAnimation = prefs.getBoolean("charging_animation_enabled")
        val oldAlways = prefs.getBoolean("charging_always_on_enabled")
        try {
            prefs.putBoolean("charging_animation_enabled", true)
            prefs.putBoolean("charging_always_on_enabled", true)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("charging_settings_entry").performScrollTo().performClick()
            compose.onNodeWithText(s("charging_animation")).assertIsOn().performClick()
            compose.onNodeWithTag("modal_action_0").assertTextContains(s(R.string.setting_close_anyway)).performClick()
            compose.onNodeWithTag("charging_always_on_enabled").assertIsOn()
            compose.onNodeWithTag("setting_recovery_link").assertTextContains(s(R.string.setting_enable_charging))
            capturePagePolish("paused-link")
            compose.onNodeWithTag("setting_recovery_link").performClick()
            compose.onNodeWithTag("modal_action_0").assertIsOff().assertTextContains(s("charging_animation"))
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("setting_guide_sheet").assertDoesNotExist()
            assertFalse(prefs.getBoolean("charging_animation_enabled"))
            assertTrue(prefs.getBoolean("charging_always_on_enabled"))
        } finally {
            prefs.putBoolean("charging_animation_enabled", oldAnimation)
            prefs.putBoolean("charging_always_on_enabled", oldAlways)
        }
    }

    @Test fun choosingANotificationOpenActionWithoutAccessDoesNotReplaceTheSavedChoice() {
        org.junit.Assume.assumeFalse(PermissionChecks.listenerGranted(compose.activity))
        val prefs = NativePreferences(compose.activity)
        val saved = compose.activity.getSharedPreferences("mrss_settings", android.content.Context.MODE_PRIVATE)
        val savedAction = saved.getString(NotificationTapAction.PREF, null)
        val oldAction = prefs.notificationClickAction()
        fun openChoices() {
            compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_click_action_entry"))
            compose.onNodeWithTag("notification_click_action_entry").performClick()
        }
        try {
            tab("notifications_title")
            openChoices()
            compose.onNodeWithText(s("notification_click_dismiss")).performScrollTo().performClick()
            for (choice in listOf("notification_click_open_rear", "notification_click_open_rear_idle", "notification_click_open")) {
                openChoices()
                compose.onNodeWithText(s(choice)).performScrollTo().performClick()
                compose.onNodeWithTag("modal_message").assertIsDisplayed().assertTextContains(s(R.string.ui_notification_listener_missing))
                compose.onNodeWithText(s("cancel")).performClick()
                assertTrue(prefs.isNotificationDismissOnly())
                assertFalse(prefs.getBoolean(RearNotificationCastRequest.PREF))
            }
        } finally {
            prefs.setNotificationClickAction(oldAction)
            if (savedAction == null) saved.edit().remove(NotificationTapAction.PREF).commit()
        }
    }
    @Test fun grantingNotificationAccessReturnsToTheNextPrerequisiteOnTheSamePage() {
        org.junit.Assume.assumeFalse(PermissionChecks.listenerGranted(compose.activity))
        org.junit.Assume.assumeFalse(compose.activity.isTaskServiceReady())
        val prefs = NativePreferences(compose.activity)
        val wasEnabled = prefs.getBoolean("notification_service_enabled")
        val storedAction = compose.activity.getSharedPreferences("mrss_settings", android.content.Context.MODE_PRIVATE)
            .getString(NotificationTapAction.PREF, null)
        val oldAction = prefs.notificationClickAction()
        val component = android.content.ComponentName(compose.activity, NotificationService::class.java).flattenToString()
        fun setGrant(granted: Boolean) {
            val verb = if (granted) "allow_listener" else "disallow_listener"
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation
                .executeShellCommand("cmd notification $verb $component")).use { it.readBytes() }
        }
        try {
            prefs.putBoolean("notification_service_enabled", false)
            compose.activityRule.scenario.recreate()
            tab("notifications_title")
            compose.onNodeWithTag("notifications_list").performScrollToNode(hasTestTag("notification_click_action_entry"))
            compose.onNodeWithTag("notification_click_action_entry").performClick()
            compose.onNodeWithText(s("notification_click_open_rear")).performScrollTo().performClick()
            compose.onNodeWithTag("modal_message").assertTextContains(s(R.string.ui_notification_listener_missing))
            compose.onNodeWithTag("modal_action_0").performClick()
            compose.waitUntil(8_000) {
                instrumentation.uiAutomation.rootInActiveWindow?.packageName == "com.android.settings"
            }
            setGrant(true)
            assertTrue(PermissionChecks.listenerGranted(compose.activity))
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("modal_message").assertTextContains(s(R.string.ui_notification_connection_missing))
            compose.onNodeWithTag("modal_action_1").performClick()
            compose.onNodeWithTag("notification_service_switch").assertIsOff()
            assertFalse(prefs.getBoolean("notification_service_enabled"))
            assertEquals("the selected global action waits for all shared prerequisites", oldAction,
                prefs.notificationClickAction())
        } finally {
            setGrant(false)
            prefs.putBoolean("notification_service_enabled", wasEnabled)
            val saved = compose.activity.getSharedPreferences("mrss_settings", android.content.Context.MODE_PRIVATE)
            if (storedAction == null) saved.edit().remove(NotificationTapAction.PREF).apply()
            else saved.edit().putString(NotificationTapAction.PREF, storedAction).apply()
        }
    }

    @Test fun leavingNotificationPageWhileGrantingListenerCancelsThePendingAction() {
        org.junit.Assume.assumeFalse(PermissionChecks.listenerGranted(compose.activity))
        org.junit.Assume.assumeFalse(compose.activity.isTaskServiceReady())
        val prefs = NativePreferences(compose.activity)
        val wasEnabled = prefs.getBoolean("notification_service_enabled")
        val component = android.content.ComponentName(compose.activity, NotificationService::class.java).flattenToString()
        fun setGrant(granted: Boolean) {
            val verb = if (granted) "allow_listener" else "disallow_listener"
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation
                .executeShellCommand("cmd notification $verb $component")).use { it.readBytes() }
        }
        try {
            prefs.putBoolean("notification_service_enabled", false)
            compose.activityRule.scenario.recreate()
            tab("notifications_title")
            compose.onNodeWithTag("notification_service_switch").assertIsOff().performClick()
            compose.onNodeWithTag("modal_action_0").performClick()
            compose.waitUntil(8_000) {
                instrumentation.uiAutomation.rootInActiveWindow?.packageName == "com.android.settings"
            }

            // Simulate the user switching to another in-app destination while system settings is open.
            compose.activityRule.scenario.onActivity { activity ->
                val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
                (field.get(activity) as SettingsController).openNavigationTarget(0)
            }
            setGrant(true)
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("home_list").assertIsDisplayed()
            compose.onAllNodesWithTag("setting_guide_sheet").assertCountEquals(0)
            assertFalse("the canceled enable action must not start the notification service",
                prefs.getBoolean("notification_service_enabled"))
        } finally {
            setGrant(false)
            prefs.putBoolean("notification_service_enabled", wasEnabled)
        }
    }

    @Test fun notificationDurationDraftSurvivesRecreationAndInvalidInputStaysOpen() {
        tab("notifications_title")
        compose.onNodeWithText(s("notification_rules")).performClick()
        compose.onNodeWithTag("notification_rules_list").performScrollToNode(hasText(s("auto_destroy_time")))
        compose.onNodeWithText(s("auto_destroy_time")).performClick()
        compose.onNodeWithTag("number_input").performTextReplacement("0")
        assertEquals("0", compose.onNodeWithTag("number_input").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
        compose.onNodeWithText(s("apply")).performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.onNodeWithTag("number_input").assertExists().performTextReplacement("137")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("number_input").assertTextContains("137")
    }
    @Test fun dpiDraftSurvivesRecreation() {
        val mode = RearCastMode.preferences(compose.activity)
        val saved = mode.all[RearCastMode.VIRTUAL]
        try {
            compose.runOnIdle { RearCastMode.setVirtual(compose.activity, false) }
            compose.onNodeWithTag("cast_settings_entry").performClick()
            compose.onNodeWithText(s("screen_size")).performClick()
            compose.onNodeWithTag("number_input").performTextReplacement("420")
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("number_input").assertTextContains("420")
        } finally {
            compose.runOnIdle {
                val edit = mode.edit().remove(RearCastMode.VIRTUAL)
                if (saved is Boolean) edit.putBoolean(RearCastMode.VIRTUAL, saved)
                edit.apply()
            }
        }
    }
    private fun checker(automatic: Boolean = false, fetch: ReleaseUpdateChecker.Fetcher): SettingsController {
        val result = AtomicReference<SettingsController>()
        compose.runOnIdle {
            val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
            (field.get(compose.activity) as SettingsController).destroy()
            val state = android.os.Bundle().apply { putInt("native_page", 2) }
            val ui = SettingsController(compose.activity, state, ReleaseUpdateChecker(fetch), automatic)
            field.set(compose.activity, ui); compose.activity.setContentView(ui.view); ui.onResume(); result.set(ui)
        }
        return result.get()
    }
    @Test fun updateCheckPreventsDuplicateRequestsAndHasSingleTargetVersion() {
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val target = "v${BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1}.0.0"
        val ui = checker { attempts.incrementAndGet(); release.await(); ReleaseUpdateChecker.Response(200, ReleaseUpdateCheckerTest.release(target)) }
        try {
            compose.runOnIdle { ui.checkForUpdates(); ui.checkForUpdates() }
            row("check_updates", "settings_list").assertIsNotEnabled()
            compose.runOnIdle { release.countDown() }
            compose.waitUntil(5000) { compose.onAllNodesWithText(compose.activity.getString(R.string.ui_download_update)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, attempts.get())
            compose.onNode(hasText(target, substring = true) and hasAnyAncestor(isDialog())).assertExists()
            compose.onNodeWithText(s(R.string.ui_view_release)).assertExists()
        } finally { release.countDown() }
    }
    @Test fun automaticCheckRunsOnceAcrossResumeAndShowsGroupedReleaseNotes() {
        val attempts = AtomicInteger()
        val target = "v${BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1}.0.0"
        val args = InstrumentationRegistry.getArguments()
        val longNotes = args.getString("longNotes") == "true"
        val added = if (longNotes) "新增背屏提醒，" + "详细功能说明。".repeat(28) else "新增背屏提醒"
        val improved = if (longNotes) "优化更新流程，" + "兼容性与稳定性优化。".repeat(20) else "优化更新流程"
        val fixed = if (longNotes) "修复状态恢复，" + "覆盖异常退出和页面重建。".repeat(16) else "修复状态恢复"
        val body = ReleaseUpdateCheckerTest.withNotes(ReleaseUpdateCheckerTest.release(target),
            "{\"added\":[\"$added\"],\"improved\":[\"$improved\"],\"fixed\":[\"$fixed\"]}")
        val ui = checker(automatic = true) { attempts.incrementAndGet(); ReleaseUpdateChecker.Response(200, body) }
        try {
            compose.runOnIdle { ui.onResume(); ui.onResume() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("新增背屏提醒", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, attempts.get())
            compose.onNodeWithText(s(R.string.ui_release_notes_added)).assertExists()
            compose.onNodeWithText(s(R.string.ui_release_notes_improved)).assertExists()
            compose.onNodeWithText(s(R.string.ui_release_notes_fixed)).assertExists()
            compose.onNodeWithText("修复状态恢复", substring = true).assertExists()
            if (longNotes) compose.onNodeWithText(s(R.string.ui_download_update)).performScrollTo()
            compose.waitForIdle()
            Thread.sleep(600)
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            assertNotNull(screenshot)
            val filename = args.getString("screenshotName", "update-notes-zh-normal.png")
            val file = java.io.File(instrumentation.targetContext.cacheDir, filename)
            FileOutputStream(file).use { screenshot!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { compose.runOnIdle { ui.destroy() } }
    }
    @Test fun updateChannelSwitchRetainsPreferenceAndNeverOffersDowngrade() {
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val locales = compose.activity.getSystemService(LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        val night = shell("cmd uimode night").substringAfterLast(' ')
        val font = shell("settings get system font_scale")
        val auto = shell("settings get system accelerometer_rotation")
        val rotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        val prefs = compose.activity.getSharedPreferences("mrss_settings", android.content.Context.MODE_PRIVATE)
        val oldChannel = prefs.getString("update_channel", null)
        val installed = BuildConfig.SOURCE_TAG
        val core = installed.substringBefore('-')
        val rc = installed.substringAfter("-rc.", "").toIntOrNull()
        val cycle = if (rc != null) core else "v${core.removePrefix("v").substringBefore('.').toInt() + 1}.0.0"
        val middle = "$cycle-rc.${(rc ?: 0) + 1}"
        val target = "$cycle-rc.${(rc ?: 0) + 2}"
        fun notes(item: String) = org.json.JSONObject().put("added", org.json.JSONArray().put(item))
            .put("improved", org.json.JSONArray()).put("fixed", org.json.JSONArray())
        fun entry(tag: String, note: String) = org.json.JSONObject().put("tag", tag).put("releaseNotes", notes(note))
        val history = org.json.JSONArray().put(entry("v3.3.3", "历史旧功能"))
        if (installed != "v3.3.3") history.put(entry(installed, "已经安装的功能"))
        history.put(entry(middle, "中间预览新增功能")).put(entry(target, "最新版预览新增功能"))
        val preview = org.json.JSONObject(ReleaseUpdateCheckerTest.manifest(target, BuildConfig.VERSION_CODE + 2))
            .put("minSdk", 36).put("releaseNotes", notes("最新版预览新增功能"))
            .put("releaseHistory", history).toString()
        val stable = ReleaseUpdateCheckerTest.manifest("v3.6.2", 2021)
        val channels = java.util.Collections.synchronizedList(mutableListOf<UpdateChannel>())
        val previewGate = CountDownLatch(1)
        try {
            locales.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            shell("cmd uimode night no")
            shell("settings put system font_scale 1.0")
            shell("wm user-rotation -d 0 lock 0")
            compose.waitUntil(10_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_PORTRAIT && config.fontScale == 1f && config.locales[0].language == "zh"
            }
            UpdateChannel.STABLE.save(compose.activity)
            checker(automatic = false, fetch = object : ReleaseUpdateChecker.Fetcher {
                override fun fetch(): ReleaseUpdateChecker.Response = error("channel must be bound to request")
                override fun fetch(channel: UpdateChannel): ReleaseUpdateChecker.Response {
                    channels.add(channel)
                    if (channel == UpdateChannel.PREVIEW) previewGate.await()
                    return ReleaseUpdateChecker.Response(200, if (channel == UpdateChannel.PREVIEW) preview else stable)
                }
            })
            fun channelRow(): SemanticsNodeInteraction {
                val list = compose.onNodeWithTag("settings_list")
                list.performScrollToNode(hasTestTag("update_channel"))
                val node = compose.onNodeWithTag("update_channel")
                val bottom = node.fetchSemanticsNode().boundsInRoot.bottom
                val nav = compose.onNodeWithContentDescription(s("screen_title")).fetchSemanticsNode().boundsInRoot.top
                if (bottom > nav - 16f) list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, bottom - nav + 32f) }
                return node.assertIsDisplayed()
            }
            channelRow().assertTextContains("正式版").assertIsEnabled()
            capturePagePolish("channel-settings")
            channelRow().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("modal_action_0").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("modal_action_0").assertIsSelected()
            capturePagePolish("channel-light-choice")
            compose.onNodeWithTag("modal_action_1").performClick()
            compose.waitUntil(10_000) { channels.size == 1 }
            channelRow().assertIsNotEnabled()
            previewGate.countDown()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("update_dialog_action_0").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasText("发现预览版：$target") and hasAnyAncestor(isDialog())).assertExists()
            compose.onNodeWithTag("update_release_notes_scope").assertTextEquals("包含 2 个版本的更新说明")
            compose.onNodeWithText("中间预览新增功能", substring = true).assertExists()
            compose.onNodeWithText("已经安装的功能", substring = true).assertDoesNotExist()
            compose.onNodeWithText(s(R.string.ui_download_update)).assertIsDisplayed()
            assertEquals(UpdateChannel.PREVIEW, UpdateChannel.read(compose.activity))
            capturePagePolish("channel-preview-update")
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            shell("wm user-rotation -d 0 lock 1")
            compose.waitUntil(15_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale == 1.6f &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("update_release_notes_scope").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(UpdateChannel.PREVIEW, UpdateChannel.read(compose.activity))
            compose.onNodeWithText(s(R.string.ui_cancel)).performClick()
            tab("nav_settings")
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("settings_list").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) { runCatching { channelRow().assertIsEnabled(); true }.getOrDefault(false) }
            channelRow().assertTextContains("预览版（不稳定）").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("modal_action_1").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("modal_action_1").performScrollTo().assertIsSelected()
            capturePagePolish("channel-dark-landscape")
            compose.onNodeWithTag("modal_action_0").performScrollTo().performClick()
            compose.waitUntil(10_000) { channels.size == 2 }
            val stableSummary = when {
                installed == "v3.6.2" -> R.string.ui_update_current
                UpdateChannel.defaultForTag(installed) == UpdateChannel.PREVIEW -> R.string.ui_update_wait_for_stable
                else -> R.string.ui_update_local_newer
            }
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText(s(stableSummary)) and hasAnyAncestor(isDialog()))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(s(R.string.ui_download_update)).assertDoesNotExist()
            assertEquals(listOf(UpdateChannel.PREVIEW, UpdateChannel.STABLE), channels.toList())
            assertEquals(UpdateChannel.STABLE, UpdateChannel.read(compose.activity))
            capturePagePolish("channel-wait-stable")
            compose.onNodeWithText(s(R.string.ui_cancel)).performClick()
        } finally {
            previewGate.countDown()
            if (oldChannel == null) prefs.edit().remove("update_channel").apply()
            else prefs.edit().putString("update_channel", oldChannel).apply()
            locales.applicationLocales = oldLocales
            shell("cmd uimode night $night")
            shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
            shell(if (auto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $rotation")
        }
    }

    @Test fun cumulativeUpdateNotesKeepActionsVisibleInLightAndDarkLargeLandscape() {
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val locales = compose.activity.getSystemService(LocaleManager::class.java)
        val oldLocales = locales.applicationLocales
        val night = shell("cmd uimode night").substringAfterLast(' ')
        val font = shell("settings get system font_scale")
        val auto = shell("settings get system accelerometer_rotation")
        val rotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        val version = BuildConfig.SOURCE_TAG.removePrefix("v").substringBefore('-').split('.').map(String::toInt)
        val intermediateTag = "v${version[0]}.${version[1]}.${version[2] + 1}"
        val latestTag = "v${version[0] + 1}.0.0"
        fun notes(added: List<String>, improved: List<String> = emptyList(), fixed: List<String> = emptyList()) =
            org.json.JSONObject().put("added", org.json.JSONArray(added))
                .put("improved", org.json.JSONArray(improved)).put("fixed", org.json.JSONArray(fixed))
        fun entry(tag: String, notes: org.json.JSONObject) = org.json.JSONObject().put("tag", tag).put("releaseNotes", notes)
        val latest = notes(listOf("新版新增 **粗体** 与 `行内代码` 内容：支持系统输入法。") +
            (1..6).map { "新版新增功能 $it：支持独立配置并保留原有操作习惯。" },
            listOf("新版优化通知与背屏显示"), listOf("新版修复状态恢复"))
        val history = org.json.JSONArray().put(entry("v3.3.3", notes(listOf("已安装的旧功能"))))
        if (!BuildConfig.SOURCE_TAG.contains('-') && BuildConfig.SOURCE_TAG != "v3.3.3") {
            history.put(entry(BuildConfig.SOURCE_TAG, notes(listOf("当前版本已有功能"))))
        }
        history.put(entry(intermediateTag, notes((1..7).map { "中间版本新增功能 $it：改善跨屏的使用体验。" },
            listOf("中间版本优化密度兼容"), listOf("中间版本修复投放退出"))))
        history.put(entry(latestTag, latest))
        val body = org.json.JSONObject(ReleaseUpdateCheckerTest.release(latestTag))
            .put("releaseNotes", latest).put("releaseHistory", history).toString()
        val attempts = AtomicInteger()
        try {
            locales.applicationLocales = LocaleList.forLanguageTags("zh-CN")
            shell("cmd uimode night no")
            shell("settings put system font_scale 1.0")
            shell("wm user-rotation -d 0 lock 0")
            compose.waitUntil(10_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_PORTRAIT && config.fontScale == 1f &&
                    config.locales[0].language == "zh" &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO
            }
            checker(automatic = true) { attempts.incrementAndGet(); ReleaseUpdateChecker.Response(200, body) }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("update_release_notes_scope").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("update_release_notes_scope").assertTextEquals("包含 2 个正式版本的更新说明")
            compose.onNodeWithTag("update_dialog_action_0").assertIsDisplayed()
            compose.onNodeWithText("已安装的旧功能", substring = true).assertDoesNotExist()
            compose.onNodeWithText("当前版本已有功能", substring = true).assertDoesNotExist()
            compose.onNodeWithTag("update_dialog_action_1").assertIsDisplayed()
            capturePagePolish("cumulative-light-home")
            fun assertRichReleaseNote(): androidx.compose.ui.text.AnnotatedString {
                compose.onNodeWithText("新版新增 粗体 与 行内代码 内容", substring = true).assertExists()
                compose.onNodeWithText("**粗体**", substring = true).assertDoesNotExist()
                compose.onNodeWithText("`行内代码`", substring = true).assertDoesNotExist()
                val note = compose.onNodeWithText("粗体", substring = true).fetchSemanticsNode()
                    .config[SemanticsProperties.Text].first { it.text.contains("粗体") }
                assertTrue(note.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.SemiBold })
                assertTrue(note.spanStyles.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace })
                return note
            }
            val lightRichNote = assertRichReleaseNote()
            compose.onNodeWithText("中间版本修复投放退出", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("update_dialog_action_0").assertIsDisplayed()
            capturePagePolish("cumulative-light-end")
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            shell("wm user-rotation -d 0 lock 1")
            compose.waitUntil(15_000) {
                val config = compose.activity.resources.configuration
                config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale == 1.6f &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("update_release_notes_scope").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("update_release_notes_scope").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("update_dialog_action_0").assertIsDisplayed()
            val darkRichNote = assertRichReleaseNote()
            val lightStrongColor = lightRichNote.spanStyles
                .first { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.SemiBold }.item.color
            val darkStrongColor = darkRichNote.spanStyles
                .first { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.SemiBold }.item.color
            assertNotEquals("strong color must refresh across light/dark theme change", lightStrongColor, darkStrongColor)
            capturePagePolish("cumulative-dark-landscape")
            compose.onNodeWithText("中间版本修复投放退出", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("update_dialog_action_0").assertIsDisplayed()
            capturePagePolish("cumulative-dark-end")
            assertEquals("configuration changes must retain the previous result", 1, attempts.get())
            compose.onNodeWithText(s(R.string.ui_cancel)).performClick()
            compose.onNodeWithTag("update_release_notes_scope").assertDoesNotExist()
        } finally {
            locales.applicationLocales = oldLocales
            shell("cmd uimode night $night")
            shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
            shell(if (auto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $rotation")
        }
    }

    @Test fun automaticCheckIsRetainedAcrossActivityRecreation() {
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val target = "v${BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1}.0.0"
        val ui = checker(automatic = true) {
            attempts.incrementAndGet()
            release.await()
            ReleaseUpdateChecker.Response(200, ReleaseUpdateCheckerTest.release(target))
        }
        try {
            compose.waitUntil(5000) { attempts.get() == 1 }
            compose.activityRule.scenario.recreate()
            compose.waitForIdle()
            row("check_updates", "settings_list").assertIsEnabled().performClick()
            release.countDown()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(compose.activity.getString(R.string.ui_download_update)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("recreation/manual takeover must reuse the automatic request", 1, attempts.get())
            compose.onNode(hasText(target, substring = true) and hasAnyAncestor(isDialog())).assertExists()
        } finally { release.countDown() }
    }
    @Test fun automaticNetworkFailureStaysSilent() {
        val attempts = AtomicInteger()
        val ui = checker(automatic = true) { attempts.incrementAndGet(); ReleaseUpdateChecker.Response(503, "") }
        try {
            compose.waitUntil(5000) { attempts.get() == 1 && !ui.isCheckingUpdates() }
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            assertEquals(1, attempts.get())
        } finally { compose.runOnIdle { ui.destroy() } }
    }
    /** A fresh Activity-scoped store models process loss without manufacturing Session flags. */
    private fun freshUpdateController(
        state: Bundle? = null,
        canOffer: () -> Boolean = { true },
        fetch: ReleaseUpdateChecker.Fetcher,
    ): UpdateDialogController = compose.runOnIdle {
        val activity = compose.activity
        val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
        (field.get(activity) as SettingsController).destroy()
        activity.viewModelStore.clear()
        UpdateDialogController(activity, state, ReleaseUpdateChecker(fetch), true, false, Runnable {},
            java.util.function.BooleanSupplier { canOffer() }).also {
            activity.setContentView(it.view)
            it.onResume(true)
        }
    }

    @Test fun lateAutomaticOfferDoesNotReplaceExistingDialogResult() {
        val attempts = AtomicInteger()
        val major = BuildConfig.VERSION_NAME.substringBefore('.').toInt()
        val automaticTag = "v${major + 2}.0.0"
        val manualTag = "v${major + 1}.1.0"
        val manualResponse = CountDownLatch(1)
        var canOffer = false
        val ui = freshUpdateController(canOffer = { canOffer }) {
            val tag = if (attempts.incrementAndGet() == 1) automaticTag else {
                manualResponse.await()
                manualTag
            }
            ReleaseUpdateChecker.Response(200, ReleaseUpdateCheckerTest.release(tag))
        }
        try {
            compose.waitUntil(5000) { attempts.get() == 1 && !ui.isChecking }
            compose.runOnIdle { ui.checkManually() }
            val manualDialog = compose.onNode(hasText(manualTag, substring = true) and hasAnyAncestor(isDialog()))
            // Unblock the stale automatic offer while the explicit check is still in flight.
            compose.runOnIdle { canOffer = true; ui.offerAutomaticResultIfReady() }
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            manualResponse.countDown()
            compose.waitUntil(5000) { !ui.isChecking }
            compose.runOnIdle { ui.offerAutomaticResultIfReady() }
            manualDialog.assertIsDisplayed()
            compose.onNode(hasText(automaticTag, substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
            compose.onNodeWithText(s(R.string.ui_cancel)).performClick()
            compose.runOnIdle { ui.offerAutomaticResultIfReady() }
            compose.onAllNodes(isDialog()).assertCountEquals(0)
            assertEquals(2, attempts.get())
        } finally { manualResponse.countDown(); compose.runOnIdle { ui.destroy(false) } }
    }

    @Test fun processRestoreRetriesInterruptedCheckAndRestoresPendingNotesWithoutReplacingLegacyDialog() {
        val attempts = AtomicInteger()
        val major = BuildConfig.VERSION_NAME.substringBefore('.').toInt() + 1
        val manifest = ReleaseUpdateCheckerTest.withNotes(ReleaseUpdateCheckerTest.release("v$major.0.0"),
            "{\"added\":[\"进程恢复后保留说明\"],\"improved\":[],\"fixed\":[]}")
        // A persisted in-flight automatic request lost its worker with the previous process.
        val interrupted = Bundle().apply {
            putBoolean("update_session_checking", true)
            putBoolean("update_session_auto_claimed", true)
            putBoolean("update_session_current_auto", true)
        }
        val first = freshUpdateController(interrupted, canOffer = { false }) {
            attempts.incrementAndGet()
            ReleaseUpdateChecker.Response(200, manifest)
        }
        compose.waitUntil(5000) { attempts.get() == 1 && !first.isChecking }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        val snapshot = compose.runOnIdle { Bundle().also { first.saveState(it); first.destroy(true) } }
        val noRepeat = ReleaseUpdateChecker.Fetcher {
            attempts.incrementAndGet()
            ReleaseUpdateChecker.Response(500, "unexpected repeat")
        }
        val restored = freshUpdateController(snapshot, fetch = noRepeat)
        try {
            compose.onNodeWithText("进程恢复后保留说明", substring = true).assertExists()
            assertEquals(1, attempts.get())
        } finally { compose.runOnIdle { restored.destroy(true) } }

        val oldTag = "v$major.1.0"
        val legacy = Bundle().apply {
            putBoolean("update_dialog_visible", true)
            putString("update_dialog_manifest", ReleaseUpdateCheckerTest.release(oldTag))
        }
        val finalController = freshUpdateController(legacy, fetch = noRepeat)
        try {
            compose.onNode(hasText(oldTag, substring = true) and hasAnyAncestor(isDialog())).assertExists()
            assertEquals("the restored legacy dialog suppresses a new check", 1, attempts.get())
        } finally { compose.runOnIdle { finalController.destroy(false) } }
    }

    private fun retryCheck(first: ReleaseUpdateChecker.Response, expected: String) {
        val attempts = AtomicInteger()
        val ui = checker { if (attempts.incrementAndGet() == 1) first else ReleaseUpdateChecker.Response(200, ReleaseUpdateCheckerTest.manifest(BuildConfig.SOURCE_TAG, BuildConfig.VERSION_CODE)) }
        compose.runOnIdle { ui.checkForUpdates() }
        compose.waitUntil(5000) { compose.onAllNodesWithText(s(R.string.ui_retry)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(s(expected)) and hasAnyAncestor(isDialog())).assertExists()
        compose.onNodeWithText(s(R.string.ui_retry)).performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(s("update_current")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, attempts.get())
    }
    @Test fun networkFailureOffersRetryToCurrentVersion() = retryCheck(ReleaseUpdateChecker.Response(500, ""), "update_network_error")
    @Test fun missingManifestNeverClaimsCurrentVersionAndCanRetry() = retryCheck(ReleaseUpdateChecker.Response(404, ""), "update_none")
    @Test fun aboutPermissionMenuOpensSeparatePageAndReturnsToSamePosition() {
        val monitor = instrumentation.addMonitor(PermissionChecksActivity::class.java.name, null, false)
        var checks: PermissionChecksActivity? = null
        try {
            tab("nav_settings")
            compose.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("permission_checks_menu"))
            compose.onNodeWithTag("permission_checks_menu").performClick()
            checks = monitor.waitForActivityWithTimeout(5000) as? PermissionChecksActivity
            assertNotNull(checks)
            compose.onNodeWithTag("permissions_back").performClick()
            compose.onNodeWithTag("permission_checks_menu").assertIsDisplayed()
            tab("nav_settings").let { compose.onNodeWithContentDescription(s("nav_settings")).assertIsSelected() }
        } finally { instrumentation.removeMonitor(monitor); instrumentation.runOnMainSync { checks?.finish() } }
    }
}
