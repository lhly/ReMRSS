package top.zainzh.rearscreen.platform.actions

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import top.zainzh.rearscreen.AppPageWindow
import top.zainzh.rearscreen.AppTheme
import top.zainzh.rearscreen.ComposeTestHostActivity
import java.io.ByteArrayOutputStream

class ShortcutProviderCatalogTest {
    @get:Rule val compose = createAndroidComposeRule<ComposeTestHostActivity>()

    @Test fun indexKeepsProvidersDistinctAndDoesNotSelectUntilRowClick() {
        val groupNames = listOf("Alpha", "Chrome", "Firefox", "微信", "支付宝", "123")
        val providers = groupNames.flatMapIndexed { group, name ->
            List(6) { index ->
                val packageName = "fixture.apps.group$group"
                val label = if (group == 3 && index < 2) name else "$name $index"
                ShortcutProviderChoice(ComponentName(packageName, "$packageName.Provider$index"), label, packageName)
            }
        }
        val target = providers[19]
        val targetTag = "registered_provider_${target.component.flattenToString()}"
        var selected: ShortcutProviderChoice? = null

        compose.setContent {
            AppTheme {
                AppPageWindow {
                    ShortcutProviderCatalog(providers, rememberLazyListState(), true, 0.dp, onSelect = { selected = it })
                }
            }
        }

        compose.onNodeWithTag(targetTag).assertDoesNotExist()
        compose.onNodeWithTag("app_alphabet_rail").assertIsDisplayed().performTouchInput {
            click(Offset(center.x, height * 3.5f / groupNames.size))
        }
        compose.onNodeWithTag(targetTag).assertIsDisplayed().assertTextContains(
            "${target.packageName} · .Provider1",
        )
        compose.onNodeWithText(target.packageName).assertDoesNotExist()
        compose.runOnIdle { assertNull(selected) }
        captureCatalog()
        compose.onNodeWithTag(targetTag).performClick()
        compose.runOnIdle { assertEquals(target, selected) }
    }

    private fun captureCatalog() {
        val image = compose.onNodeWithTag("registered_actions_provider_list").captureToImage().asAndroidBitmap()
        val scaled = Bitmap.createScaledBitmap(image, 420, image.height * 420 / image.width, true)
        try {
            val bytes = ByteArrayOutputStream().use {
                check(scaled.compress(Bitmap.CompressFormat.JPEG, 83, it))
                it.toByteArray()
            }
            InstrumentationRegistry.getInstrumentation().addResults(Bundle().apply {
                putString("shortcut-provider-letter", Base64.encodeToString(bytes, Base64.NO_WRAP))
            })
        } finally {
            if (scaled !== image) scaled.recycle()
            image.recycle()
        }
    }
}
