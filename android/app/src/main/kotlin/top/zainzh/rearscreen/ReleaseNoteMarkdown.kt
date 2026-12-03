package top.zainzh.rearscreen

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/** Parses the deliberately small inline Markdown subset used by release notes. */
internal fun parseReleaseNoteMarkdown(
    source: String,
    strongColor: Color? = null,
): AnnotatedString = buildAnnotatedString {
    appendReleaseNoteMarkdown(source, 0, source.length, strongColor)
}

private fun AnnotatedString.Builder.appendReleaseNoteMarkdown(
    source: String,
    start: Int,
    end: Int,
    strongColor: Color?,
) {
    var index = start
    while (index < end) {
        if (source[index] == '\\' && index + 1 < end && source[index + 1] in "*`[]\\") {
            append(source[index + 1])
            index += 2
            continue
        }

        if (source[index] == '`') {
            val runEnd = countRunEnd(source, index, end, '`')
            if (runEnd - index > 1) {
                append(source, index, runEnd)
                index = runEnd
                continue
            }
            val close = findClosingCode(source, runEnd, end)
            if (close > runEnd) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                    append(source, runEnd, close)
                }
                index = close + 1
                continue
            }
        }

        if (source[index] == '*') {
            val runEnd = countRunEnd(source, index, end, '*')
            val runLength = runEnd - index
            if (runLength <= 2 && canOpenEmphasis(source, index, runLength, start, end)) {
                val strong = runLength == 2
                val close = findClosingEmphasis(source, runEnd, end, strong)
                if (close > runEnd) {
                    val style = if (strong) {
                        SpanStyle(fontWeight = FontWeight.SemiBold, color = strongColor ?: Color.Unspecified)
                    } else {
                        SpanStyle(fontStyle = FontStyle.Italic)
                    }
                    withStyle(style) {
                        appendReleaseNoteMarkdown(source, runEnd, close, strongColor)
                    }
                    index = close + runLength
                    continue
                }
            }
            append(source, index, runEnd)
            index = runEnd
            continue
        }

        if (source[index] == '[') {
            val link = findLink(source, index, end)
            if (link != null && link.labelEnd > index + 1) {
                appendReleaseNoteMarkdown(source, index + 1, link.labelEnd, strongColor)
                index = link.endExclusive
                continue
            }
        }

        append(source[index])
        index++
    }
}

private data class LinkMatch(val labelEnd: Int, val endExclusive: Int)

private fun findLink(source: String, start: Int, end: Int): LinkMatch? {
    val labelEnd = findUnescaped(source, start + 1, end, ']')
    if (labelEnd <= start + 1 || labelEnd + 1 >= end || source[labelEnd + 1] != '(') return null
    val urlEnd = findLinkUrlEnd(source, labelEnd + 2, end)
    if (urlEnd <= labelEnd + 2) return null
    return LinkMatch(labelEnd, urlEnd + 1)
}

private fun findLinkUrlEnd(source: String, start: Int, end: Int): Int {
    var depth = 1
    var index = start
    while (index < end) {
        if (source[index] == '\\' && index + 1 < end) {
            index += 2
            continue
        }
        when (source[index]) {
            '(' -> depth++
            ')' -> {
                depth--
                if (depth == 0) return index
            }
        }
        index++
    }
    return -1
}

private fun findUnescaped(source: String, start: Int, end: Int, target: Char): Int {
    var index = start
    while (index < end) {
        if (source[index] == '\\' && index + 1 < end) {
            index += 2
        } else {
            if (source[index] == target) return index
            index++
        }
    }
    return -1
}

private fun countRunEnd(source: String, start: Int, end: Int, target: Char): Int {
    var index = start
    while (index < end && source[index] == target) index++
    return index
}

private fun canOpenEmphasis(source: String, index: Int, markerLength: Int, start: Int, end: Int): Boolean {
    val after = index + markerLength
    if (after >= end || source[after].isWhitespace()) return false
    return !(markerLength == 1 && index > start && source[index - 1].isDigit() && source[after].isDigit())
}

private fun canCloseEmphasis(source: String, index: Int, markerLength: Int, start: Int, end: Int): Boolean {
    if (index <= start || source[index - 1].isWhitespace()) return false
    val after = index + markerLength
    return !(markerLength == 1 && after < end && source[index - 1].isDigit() && source[after].isDigit())
}

private fun findClosingCode(source: String, start: Int, end: Int): Int {
    val close = source.indexOf('`', start)
    return if (close in start until end) close else -1
}

private fun findClosingEmphasis(source: String, start: Int, end: Int, strong: Boolean): Int {
    val markerLength = if (strong) 2 else 1
    var index = start
    while (index < end) {
        if (source[index] == '\\' && index + 1 < end) {
            index += 2
        } else if (source[index] == '`') {
            val runEnd = countRunEnd(source, index, end, '`')
            if (runEnd - index == 1) {
                val codeEnd = findClosingCode(source, runEnd, end)
                index = if (codeEnd > runEnd) codeEnd + 1 else runEnd
            } else {
                index = runEnd
            }
        } else if (source[index] == '*') {
            val runEnd = countRunEnd(source, index, end, '*')
            if (runEnd - index == markerLength && canCloseEmphasis(source, index, markerLength, start, end)) {
                return index
            }
            index = runEnd
        } else {
            index++
        }
    }
    return -1
}
