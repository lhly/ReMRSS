package top.zainzh.rearscreen

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNoteMarkdownTest {
    @Test fun plainTextAndVersionStyleStrongTextKeepTheirReadableContentAndExactStyleRange() {
        val parsed = parseReleaseNoteMarkdown("**v4.0.0 背屏系统键盘**：支持系统输入法", strongColor = Color(0xFF246BDF))

        assertEquals("v4.0.0 背屏系统键盘：支持系统输入法", parsed.text)
        assertEquals(1, parsed.spanStyles.size)
        val strong = parsed.spanStyles.single()
        assertEquals(0, strong.start)
        assertEquals("v4.0.0 背屏系统键盘".length, strong.end)
        assertEquals(FontWeight.SemiBold, strong.item.fontWeight)
        assertEquals(Color(0xFF246BDF), strong.item.color)
        assertEquals("plain update note", parseReleaseNoteMarkdown("plain update note").text)
        assertTrue(parseReleaseNoteMarkdown("plain update note").spanStyles.isEmpty())
    }

    @Test fun italicAndInlineCodeUseTheirOwnStylesAndCodeIsNotParsedAgain() {
        val parsed = parseReleaseNoteMarkdown("*斜体* 与 `**字面** [文本]`。")

        assertEquals("斜体 与 **字面** [文本]。", parsed.text)
        assertEquals(2, parsed.spanStyles.size)
        val italic = parsed.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
        assertEquals(0, italic.start)
        assertEquals(2, italic.end)
        val code = parsed.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }
        assertEquals(5, code.start)
        assertEquals("斜体 与 ".length + "**字面** [文本]".length, code.end)
    }

    @Test fun strongTextCanContainInlineCodeAndKeepsNestedStyleRanges() {
        val parsed = parseReleaseNoteMarkdown("**新增**：支持 `mrss://` 协议")

        assertEquals("新增：支持 mrss:// 协议", parsed.text)
        val strong = parsed.spanStyles.single { it.item.fontWeight == FontWeight.SemiBold }
        val code = parsed.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }
        assertEquals(0, strong.start)
        assertEquals("新增".length, strong.end)
        assertEquals("新增：支持 ".length, code.start)
        assertEquals("新增：支持 mrss://".length, code.end)

        val nested = parseReleaseNoteMarkdown("**支持 `mrss://` 协议**")
        assertEquals("支持 mrss:// 协议", nested.text)
        assertEquals(0, nested.spanStyles.single { it.item.fontWeight == FontWeight.SemiBold }.start)
        assertEquals(nested.text.length, nested.spanStyles.single { it.item.fontWeight == FontWeight.SemiBold }.end)
        assertTrue(nested.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test fun linksRenderOnlyTheirLabelIncludingForDisplayRewrittenAndSpacedUrls() {
        val raw = ReleaseNotes.parseOptional(
            JSONObject().put("releaseNotes", JSONObject()
                .put("added", JSONArray().put("参见 [发布页](https://github.com/lhly/ReMRSS/releases)"))
                .put("improved", JSONArray()).put("fixed", JSONArray()))
        )
        val displayed = raw.forDisplay("映桥", "查看发布页").getAdded().single()
        val parsed = parseReleaseNoteMarkdown(displayed)
        assertEquals("参见 发布页", parsed.text)
        assertFalse(parsed.text.contains('[') || parsed.text.contains(']') || parsed.text.contains('(') || parsed.text.contains(')'))
        assertEquals("文档", parseReleaseNoteMarkdown("[文档](查看发布页（需登录）)").text)
        assertEquals("文档", parseReleaseNoteMarkdown("[文档](https://example.test/path (移动端))").text)
    }

    @Test fun commonBackslashEscapesBecomeLiteralCharacters() {
        val parsed = parseReleaseNoteMarkdown("\\*星号\\* \\`代码\\` \\[标签\\] \\\\x")

        assertEquals("*星号* `代码` [标签] \\x", parsed.text)
        assertTrue(parsed.spanStyles.isEmpty())
    }

    @Test fun ordinaryStarsRemainLiteralWhenTheyAreNotPairedMarkers() {
        listOf("2 * 3", "2 * 3 * 4", "10*20", "10*20*30", "a * b", "a * b * c").forEach { source ->
            val parsed = parseReleaseNoteMarkdown(source)
            assertEquals(source, parsed.text)
            assertTrue("unexpected span for $source", parsed.spanStyles.isEmpty())
        }
        val mixed = parseReleaseNoteMarkdown("2 * 3 + *斜体*")
        assertEquals("2 * 3 + 斜体", mixed.text)
        val italic = mixed.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
        assertEquals("2 * 3 + ".length, italic.start)
        assertEquals(mixed.text.length, italic.end)
    }

    @Test fun unmatchedAndEmptyMarkersArePreservedWithoutEmptySpans() {
        listOf("**未闭合", "**未闭合*", "*未闭合", "`未闭合", "[文本](未闭合", "****", "**", "``", "[]()").forEach { source ->
            val parsed = parseReleaseNoteMarkdown(source)
            assertEquals(source, parsed.text)
            assertTrue("unexpected span for $source", parsed.spanStyles.isEmpty())
        }
        val unclosedStrongBeforeItalic = parseReleaseNoteMarkdown("**未闭合 *斜体*")
        assertEquals("**未闭合 斜体", unclosedStrongBeforeItalic.text)
        val italic = unclosedStrongBeforeItalic.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
        assertEquals("**未闭合 ".length, italic.start)
        assertEquals(unclosedStrongBeforeItalic.text.length, italic.end)
    }

    @Test fun emptyCodeRunDoesNotMisPairLaterCodeAndBackslashInCodeIsLiteral() {
        val afterEmptyCode = parseReleaseNoteMarkdown("`` `code`")
        assertEquals("`` code", afterEmptyCode.text)
        val codeSpan = afterEmptyCode.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }
        assertEquals("`` ".length, codeSpan.start)
        assertEquals(afterEmptyCode.text.length, codeSpan.end)

        val trailingBackslash = parseReleaseNoteMarkdown("路径 `C:\\path\\` 可用")
        assertEquals("路径 C:\\path\\ 可用", trailingBackslash.text)
        val pathSpan = trailingBackslash.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }
        assertEquals("路径 ".length, pathSpan.start)
        assertEquals("路径 C:\\path\\".length, pathSpan.end)

        val nestedBackslash = parseReleaseNoteMarkdown("**路径 `C:\\path\\`**")
        assertEquals("路径 C:\\path\\", nestedBackslash.text)
        assertEquals(1, nestedBackslash.spanStyles.count { it.item.fontWeight == FontWeight.SemiBold })
        assertEquals(1, nestedBackslash.spanStyles.count { it.item.fontFamily == FontFamily.Monospace })
    }
}
