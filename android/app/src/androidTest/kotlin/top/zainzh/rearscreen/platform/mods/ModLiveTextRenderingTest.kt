package top.zainzh.rearscreen.platform.mods

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import top.zainzh.rearscreen.AppTheme
import top.zainzh.rearscreen.ComposeTestHostActivity
import top.zainzh.rearscreen.R

@RunWith(AndroidJUnit4::class)
class ModLiveTextRenderingTest {
    @get:Rule val compose = createAndroidComposeRule<ComposeTestHostActivity>()

    @Test fun editorDrivesRearGlyphsAndCaretInTheCompactViewport() {
        val stream = ModLiveTextStream()
        val rearTag = "live_text_rear_viewport"
        val start = compose.activity.getString(R.string.mod_live_text_start)
        val stop = compose.activity.getString(R.string.mod_live_text_stop)
        val idle = compose.activity.getString(R.string.mod_live_text_rear_idle)
        compose.setContent {
            AppTheme {
                var active by remember { mutableStateOf(false) }
                Column {
                    ModLiveTextEditor(active, opening = false, onStart = { active = true },
                        onStop = { active = false }, onEdit = stream::update)
                    Box(Modifier.width(220.dp).height(132.dp).testTag(rearTag)) {
                        ModLiveTextDisplay(stream.frame.takeIf { active }, blink = false)
                    }
                }
            }
        }
        fun rearText(text: String) = compose.onNode(
            hasText(text) and hasAnyAncestor(hasTestTag(rearTag)), useUnmergedTree = true)

        rearText(idle).assertIsDisplayed()
        compose.onNodeWithText(start).performClick()
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextInput("你好，映桥。")
        rearText("你好，映桥。").assertIsDisplayed()
        compose.runOnIdle {
            stream.update(TextFieldValue("你好，映桥。shijie", TextRange(12), TextRange(6, 12)))
            assertEquals("你好，映桥。", stream.frame.text)
        }
        editor.performTextReplacement("你好，映桥")
        rearText("你好，映桥").assertIsDisplayed()

        val bitmap = compose.onNodeWithTag(rearTag).captureToImage().asAndroidBitmap()
        val cursorPixels = (0 until bitmap.height).sumOf { y ->
            (0 until bitmap.width).count { x -> bitmap.getPixel(x, y) == 0xFF87D9FA.toInt() }
        }
        assertTrue("The rear capture should contain a drawn caret, not a placeholder glyph.", cursorPixels >= 8)
        ByteArrayOutputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            InstrumentationRegistry.getInstrumentation().addResults(Bundle().apply {
                putString("rearTypewriterFramePng", Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP))
            })
        }
        compose.onNodeWithText(stop).performClick()
        rearText(idle).assertIsDisplayed()
        rearText("你好，映桥").assertDoesNotExist()
    }

    @Test fun rearCursorBlinksAndNewTextAppearsWithoutWaiting() {
        val tag = "animated_typewriter"
        var frame by mutableStateOf(ModLiveTextFrame("A", 1))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AppTheme {
                Box(Modifier.width(220.dp).height(132.dp).testTag(tag)) {
                    ModLiveTextDisplay(frame)
                }
            }
        }
        val screen = compose.onNodeWithTag(tag)
        fun cursorPixels(): Int {
            val bitmap = screen.captureToImage().asAndroidBitmap()
            return (0 until bitmap.height).sumOf { y ->
                (0 until bitmap.width).count { x -> bitmap.getPixel(x, y) == 0xFF87D9FA.toInt() }
            }
        }
        compose.mainClock.advanceTimeBy(80)
        assertTrue(cursorPixels() >= 8)
        compose.mainClock.advanceTimeBy(560)
        assertEquals(0, cursorPixels())

        compose.runOnIdle { frame = ModLiveTextFrame("AB", 2) }
        compose.mainClock.advanceTimeBy(40)
        compose.onNodeWithText("AB").assertIsDisplayed()
        assertTrue("Typing should immediately restore the caret.", cursorPixels() >= 8)

        compose.runOnIdle { frame = ModLiveTextFrame("AB你好映桥", 6) }
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithText("AB你").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("AB你好").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(240)
        compose.onNodeWithText("AB你好映桥").assertIsDisplayed()

        compose.runOnIdle { frame = ModLiveTextFrame("AB你好映", 5) }
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithText("AB你好映").assertIsDisplayed()
    }

    @Test fun shortCommitsRevealByGraphemeWithABoundedBacklog() {
        assertEquals(listOf(2, 3, 4, 5), modLiveTextRevealEnds("A", "A", "A你好映桥"))
        val emoji = "👩‍💻"
        assertEquals(listOf(emoji.length, emoji.length + 1), modLiveTextRevealEnds("", "", emoji + "好"))
        assertEquals(listOf(2, 3, 4), modLiveTextRevealEnds("你", "你好", "你好映桥"))
        assertTrue(modLiveTextRevealEnds("", "", "一二三四五六七八九").isEmpty())
        assertTrue(modLiveTextRevealEnds("ab", "ab", "a").isEmpty())
        assertTrue(modLiveTextRevealEnds("ab", "ab", "xb").isEmpty())
    }
}
