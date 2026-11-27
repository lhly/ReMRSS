package top.zainzh.rearscreen

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationStructureTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun s(key: String) = NativeStrings.get(compose.activity, key)

    @Test fun fourFixedTabsNavigateToTheirOwnContentAndRestore() {
        val tabs = listOf("screen_title", "notifications_title", "nav_modules", "nav_settings")
        tabs.forEach { compose.onNodeWithContentDescription(s(it)).assertExists() }
        compose.onNodeWithContentDescription(s("nav_modules")).performClick()
        compose.onNodeWithTag("modules_tab").assertExists()
        compose.onNodeWithContentDescription(s("nav_settings")).performClick()
        compose.onNodeWithTag("settings_list").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithContentDescription(s("nav_settings")).assertIsSelected()
        compose.onNodeWithTag("settings_list").assertExists()
    }

    @Test fun backscreenAndNotificationEntriesOpenIndependentSecondaryPages() {
        compose.onNodeWithTag("wake_settings_entry").performClick()
        compose.onNodeWithTag("wake_settings_back").assertExists().performClick()
        compose.onNodeWithContentDescription(s("notifications_title")).performClick()
        compose.onNodeWithText(s("privacy_section")).performClick()
        compose.onNodeWithTag("notification_privacy_back").assertExists().performClick()
        compose.onNodeWithText(s("notification_rules")).performClick()
        compose.onNodeWithTag("notification_rules_back").assertExists()
    }

    @Test fun appreciationSwitchesOnePaymentCodeAndRestoresSelection() {
        fun qr(method: Int) = compose.onNodeWithContentDescription(
            compose.activity.getString(R.string.appreciation_qr_label, compose.activity.getString(method)),
            useUnmergedTree = true,
        )
        fun assertSquareCode(code: SemanticsNodeInteraction) {
            val size = code.assertIsDisplayed().fetchSemanticsNode().size
            assertEquals("QR image must fill its square scan window", size.width, size.height)
        }
        val more = compose.onNodeWithContentDescription(s("nav_settings"))
        val entry = compose.onNodeWithTag("appreciation_entry")
        more.performClick()
        entry.assertContentDescriptionEquals(compose.activity.getString(R.string.appreciation_title))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performTouchInput { click() }
        compose.onNodeWithText(compose.activity.getString(R.string.appreciation_thanks)).assertIsDisplayed()
        val alipay = compose.onNodeWithTag("appreciation_method_alipay")
        val wechat = compose.onNodeWithTag("appreciation_method_wechat")
        val wallpapers = compose.onNodeWithTag("appreciation_wallpapers")
        val save = compose.onNodeWithTag("appreciation_save")
        val alipayQr = qr(R.string.appreciation_alipay)
        val wechatQr = qr(R.string.appreciation_wechat)
        alipay.assertIsSelected()
        assertSquareCode(alipayQr.performScrollTo())
        wechatQr.assertDoesNotExist()

        compose.mainClock.autoAdvance = false
        try {
            wechat.performClick()
            compose.mainClock.advanceTimeBy(80)
            alipay.assertIsSelected()
            alipayQr.assertExists()
            wechatQr.assertDoesNotExist()
            alipay.performClick()
            compose.mainClock.advanceTimeBy(460)
            alipayQr.assertIsDisplayed()
            wechatQr.assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }

        wallpapers.performScrollTo().performClick()
        compose.onNodeWithTag("appreciation_candidate_wechat").assertExists()
        save.assertIsNotEnabled()
        wallpapers.performTouchInput {
            swipe(Offset(width * .8f, height / 2f), Offset(width * .18f, height / 2f), durationMillis = 180)
        }
        wechat.assertIsSelected()
        assertSquareCode(wechatQr.performScrollTo())
        alipayQr.assertDoesNotExist()
        save.assertIsEnabled()

        wallpapers.performClick()
        compose.onNodeWithTag("appreciation_candidate_alipay").assertExists()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("appreciation_candidate_alipay").assertDoesNotExist()
        wechat.assertIsSelected()

        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("appreciation_back").assertIsDisplayed()
        wechat.assertIsSelected()
        wechatQr.assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        more.assertIsSelected()
        entry.performClick()
        compose.onNodeWithTag("appreciation_back").performClick()
        more.assertIsSelected()
    }

    @Test fun legacySavedRoutesMigrateWithoutConfusingNewTabs() {
        val field = MainActivity::class.java.getDeclaredField("nativeUi").apply { isAccessible = true }
        val initial = field.get(compose.activity) as SettingsController
        compose.runOnIdle { initial.destroy() }
        val oldSettings = android.os.Bundle().apply { putInt("native_page", 2) }
        val settings = SettingsController(compose.activity, oldSettings, ReleaseUpdateChecker {
            ReleaseUpdateChecker.Response(404, "")
        })
        compose.runOnIdle {
            field.set(compose.activity, settings)
            compose.activity.setContentView(settings.getView())
        }
        compose.onNodeWithContentDescription(s("nav_settings")).assertIsSelected()
        val newState = android.os.Bundle().apply { putInt("native_route_version", 2); putInt("native_page", 2) }
        compose.runOnIdle { settings.destroy() }
        val modules = SettingsController(compose.activity, newState, ReleaseUpdateChecker {
            ReleaseUpdateChecker.Response(404, "")
        })
        compose.runOnIdle {
            field.set(compose.activity, modules)
            compose.activity.setContentView(modules.getView())
        }
        compose.onNodeWithContentDescription(s("nav_modules")).assertIsSelected()
    }

}
