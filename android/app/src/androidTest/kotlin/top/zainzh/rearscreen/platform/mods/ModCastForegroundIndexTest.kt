package top.zainzh.rearscreen.platform.mods

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import top.zainzh.rearscreen.AppPageWindow
import top.zainzh.rearscreen.AppTheme
import top.zainzh.rearscreen.ComposeTestHostActivity
import top.zainzh.rearscreen.platform.HostCastForegroundChoice

class ModCastForegroundIndexTest {
    @get:Rule val compose = createAndroidComposeRule<ComposeTestHostActivity>()

    @Test fun indexOnlyScrollsAndSelectingAResultUsesTheExactTaskToken() {
        val choices = listOf("Alpha", "Chrome", "Firefox", "微信", "支付宝", "123").flatMapIndexed { index, label ->
            List(6) { item -> HostCastForegroundChoice(
                "token-$index-$item", "$label $item", "fixture.app.p$index",
            ) }
        }
        var selectedToken: String? = null
        compose.setContent {
            AppTheme {
                AppPageWindow {
                    ForegroundCastTargetScreen(choices, "", false,
                        choose = { selectedToken = it.opaqueToken }, cancel = {})
                }
            }
        }

        compose.onNodeWithText("微信 0").assertDoesNotExist()
        compose.onNodeWithTag("app_alphabet_rail").assertIsDisplayed().performTouchInput {
            // W is the fourth of six populated groups.
            click(Offset(center.x, height * 3.5f / 6f))
        }
        compose.onNodeWithText("微信 0").assertIsDisplayed()
        compose.onNodeWithText("fixture.app.p3").assertDoesNotExist()
        compose.runOnIdle { assertNull(selectedToken) }
        compose.onNodeWithText("微信 0").performClick()
        compose.runOnIdle { assertEquals("token-3-0", selectedToken) }
    }
}
