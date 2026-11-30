package top.zainzh.rearscreen.platform.mods

import android.icu.text.BreakIterator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.zainzh.rearscreen.AppPalette
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.platform.SessionOwner
import kotlin.coroutines.coroutineContext

internal const val LIVE_TEXT_EDITOR = "settings.liveText"
internal const val LIVE_TEXT_DISPLAY = "ui.liveText"
internal const val LIVE_TEXT_LIMIT = 240

internal fun liveTextRoot(scene: org.json.JSONObject?): String? = scene?.optJSONObject("root")?.optString("type")

/** Only committed IME text reaches the second display. Offsets are UTF-16 like Compose. */
internal data class ModLiveTextFrame(val text: String = "", val caret: Int = 0) {
    fun afterEdit(value: TextFieldValue): ModLiveTextFrame =
        if (value.composition != null || value.text.length > LIVE_TEXT_LIMIT) this
        else ModLiveTextFrame(value.text, value.selection.end)
}

internal class ModLiveTextStream {
    var frame by mutableStateOf(ModLiveTextFrame())
        private set
    fun update(value: TextFieldValue) { frame = frame.afterEdit(value) }
}

internal data class ModLiveTextRoute(val owner: SessionOwner, val sessionId: String)

/** Main-thread, process-local handoff. Never part of package config, reducer input, or saved state. */
internal class ModLiveTextSessions {
    private data class Entry(val stream: ModLiveTextStream, val onClosed: () -> Unit)
    private val streams = mutableStateMapOf<ModLiveTextRoute, Entry>()

    fun attach(route: ModLiveTextRoute, stream: ModLiveTextStream, onClosed: () -> Unit = {}) {
        streams[route] = Entry(stream, onClosed)
    }

    fun stream(route: ModLiveTextRoute): ModLiveTextStream? = streams[route]?.stream

    fun detach(route: ModLiveTextRoute, stream: ModLiveTextStream) {
        if (streams[route]?.stream === stream) streams.remove(route)
    }

    fun close(route: ModLiveTextRoute) {
        streams.remove(route)?.onClosed?.invoke()
    }
}

internal val modLiveTextSessions = ModLiveTextSessions()

@Composable
internal fun ModLiveTextEditor(
    active: Boolean,
    opening: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onEdit: (TextFieldValue) -> Unit,
) {
    // A new broadcast is always blank. IME preedit state and private text never enter a Bundle.
    var value by remember(active) { mutableStateOf(TextFieldValue()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (active) R.string.mod_live_text_editing_hint else R.string.mod_live_text_idle_hint),
            color = AppPalette.secondary(), fontSize = 14.sp)
        TextButton(
            text = stringResource(when {
                opening -> R.string.mod_live_text_opening
                active -> R.string.mod_live_text_stop
                else -> R.string.mod_live_text_start
            }),
            onClick = { if (active) onStop() else onStart() },
            modifier = Modifier.fillMaxWidth(),
            enabled = !opening,
            minHeight = 48.dp,
            colors = if (active) ButtonDefaults.textButtonColors() else ButtonDefaults.textButtonColorsPrimary(),
        )
        if (active) {
            TextField(
                value = value,
                onValueChange = { next ->
                    if (next.text.length <= LIVE_TEXT_LIMIT) {
                        value = next
                        onEdit(next)
                    }
                },
                label = stringResource(R.string.mod_live_text_input),
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
            )
            Text(stringResource(R.string.mod_live_text_limit, value.text.length, LIVE_TEXT_LIMIT),
                color = AppPalette.secondary(), fontSize = 13.sp)
        }
    }
}

private val liveTextInk = Color(0xFFEAF1F6)
private val liveTextCursor = Color(0xFF87D9FA)

@Composable
internal fun ModLiveTextDisplay(frame: ModLiveTextFrame?, blink: Boolean = true) {
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var cursorVisible by remember { mutableStateOf(true) }
    var shown by remember { mutableStateOf(frame?.text.orEmpty()) }
    var target by remember { mutableStateOf(frame?.text.orEmpty()) }
    var previousGlyphs by remember { mutableStateOf(shown) }
    var newGlyphStart by remember { mutableStateOf<Int?>(null) }
    val ink = remember { Animatable(1f) }

    LaunchedEffect(frame?.text, blink) {
        val next = frame?.text.orEmpty()
        val previousTarget = target
        target = next
        val motion = blink && (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f
        val ends = if (motion) modLiveTextRevealEnds(shown, previousTarget, next) else emptyList()
        if (ends.isEmpty()) {
            shown = next
        } else {
            for ((index, end) in ends.withIndex()) {
                if (index > 0) delay(65)
                shown = next.substring(0, end)
            }
        }
    }

    LaunchedEffect(shown, blink) {
        val old = previousGlyphs
        previousGlyphs = shown
        val motion = blink && (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f
        newGlyphStart = if (motion && modLiveTextRevealEnds(old, old, shown).size == 1) old.length else null
        if (newGlyphStart != null) {
            ink.snapTo(0.62f)
            ink.animateTo(1f, tween(80))
            newGlyphStart = null
        }
    }

    LaunchedEffect(frame, shown, blink) {
        cursorVisible = true
        val motion = blink && (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f
        if (!motion || frame == null) return@LaunchedEffect
        while (true) {
            delay(520)
            cursorVisible = !cursorVisible
        }
    }

    LaunchedEffect(frame, shown, layout) {
        val caret = frame?.let { layout?.takeIf { result -> result.layoutInput.text.text == shown }
            ?.getCursorRect(minOf(it.caret, shown.length)) } ?: return@LaunchedEffect
        val current = scroll.value
        val viewport = scroll.viewportSize
        if (viewport <= 0) return@LaunchedEffect
        val top = caret.top.toInt()
        val bottom = caret.bottom.toInt()
        when {
            top < current -> scroll.scrollTo(top)
            bottom > current + viewport -> scroll.scrollTo(bottom - viewport)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF101013)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        if (frame == null) {
            Text(stringResource(R.string.mod_live_text_rear_idle), color = liveTextInk.copy(alpha = 0.65f),
                fontSize = 16.sp)
        } else {
            val displayText = buildAnnotatedString {
                append(shown)
                val start = newGlyphStart
                if (start != null && start < length) addStyle(SpanStyle(color = liveTextInk.copy(alpha = ink.value)), start, length)
            }
            androidx.compose.foundation.text.BasicText(
                text = displayText,
                style = androidx.compose.ui.text.TextStyle(
                    color = liveTextInk, fontSize = 24.sp, lineHeight = 30.sp, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium, textDirection = TextDirection.Content,
                ),
                onTextLayout = { layout = it },
                modifier = Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 3.dp)
                    .drawWithContent {
                        drawContent()
                        if (cursorVisible) {
                            val current = layout?.takeIf { it.layoutInput.text.text == shown }
                            val caret = current?.getCursorRect(minOf(frame.caret, shown.length))
                            if (caret != null) {
                                drawLine(liveTextCursor, Offset(caret.left + 1.dp.toPx(), caret.top + 3.dp.toPx()),
                                    Offset(caret.left + 1.dp.toPx(), caret.bottom - 3.dp.toPx()), 2.dp.toPx())
                            }
                        }
                    },
            )
        }
    }
}

/** Empty means render the latest value now, rather than keep a backlog or replay an edit. */
internal fun modLiveTextRevealEnds(shown: String, previousTarget: String, next: String): List<Int> {
    if (next.length <= previousTarget.length || !next.startsWith(previousTarget) ||
        !next.startsWith(shown) || next.length - shown.length > 64) return emptyList()

    val characters = BreakIterator.getCharacterInstance()
    characters.setText(next)
    if (!characters.isBoundary(shown.length)) return emptyList()

    val ends = mutableListOf<Int>()
    var end = characters.following(shown.length)
    while (end != BreakIterator.DONE) {
        if (ends.size == 8) return emptyList()
        ends += end
        end = characters.next()
    }
    return ends
}
