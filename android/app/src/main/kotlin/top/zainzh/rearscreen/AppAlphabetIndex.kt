package top.zainzh.rearscreen

import android.icu.text.AlphabeticIndex
import android.icu.util.ULocale
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowDialog

internal data class AppLetterGroup<T>(val letter: String, val apps: List<T>)

/** The same collation decides both membership and order, including Chinese pinyin. */
internal fun <T> appLetterGroups(
    apps: List<T>,
    name: (T) -> String,
    identity: (T) -> String,
): List<AppLetterGroup<T>> {
    if (apps.isEmpty()) return emptyList()
    val alphabet = AlphabeticIndex<T>(ULocale("zh@collation=pinyin"))
    val buckets = alphabet.buildImmutableIndex()
    val collator = alphabet.collator
    return apps.sortedWith(compareBy(collator, name).thenBy(identity)).groupBy { app ->
        val label = name(app).trimStart()
        val first = label.codePointAtOrNull()
        val bucket = if (first != null && Character.isLetter(first)) {
            buckets.getBucket(buckets.getBucketIndex(label)).label
        } else ""
        bucket.takeIf { it.length == 1 && it[0] in 'A'..'Z' } ?: "#"
    }.entries.sortedBy { if (it.key == "#") "[" else it.key }
        .map { AppLetterGroup(it.key, it.value) }
}

private fun String.codePointAtOrNull(): Int? = if (isEmpty()) null else codePointAt(0)

internal val AppAlphabetTouchWidth = 48.dp

@Composable internal fun appAlphabetLetterHeight(): Dp =
    (20 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp

/** One continuous gesture target, plus a large-target picker for assistive navigation. */
@Composable internal fun AppAlphabetRail(
    letters: List<String>,
    current: String?,
    onJump: (String) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.app_alphabet_index)
    val letterHeight = appAlphabetLetterHeight()
    val jump by rememberUpdatedState(onJump)
    var scrubbing by remember { mutableStateOf<String?>(null) }
    Box(modifier.widthIn(min = AppAlphabetTouchWidth).testTag("app_alphabet_rail")
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = label
            onClick { onOpen(); true }
        }
        .pointerInput(letters) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var lastLetter: String? = null
                fun moveTo(y: Float) {
                    val index = (y * letters.size / size.height).toInt().coerceIn(letters.indices)
                    val letter = letters[index]
                    if (letter != lastLetter) {
                        lastLetter = letter
                        scrubbing = letter
                        jump(letter)
                    }
                }
                try {
                    down.consume()
                    moveTo(down.position.y)
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) moveTo(change.position.y)
                        change.consume()
                    } while (change.pressed)
                } finally {
                    scrubbing = null
                }
            }
        }, contentAlignment = Alignment.Center) {
        Column {
            letters.forEach { letter ->
                val active = letter == (scrubbing ?: current)
                Box(Modifier.height(letterHeight).widthIn(min = 28.dp)
                    .background(if (active) AppPalette.accent().copy(alpha = .14f) else AppPalette.background(), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(letter, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AppPalette.accent() else AppPalette.secondary())
                }
            }
        }
    }
}

@Composable internal fun AppAlphabetButton(onClick: () -> Unit) {
    val label = stringResource(R.string.app_alphabet_index)
    TextButton("A–Z", onClick, Modifier.testTag("app_alphabet_open").semantics { contentDescription = label },
        minWidth = AppAlphabetTouchWidth, minHeight = 48.dp, insideMargin = PaddingValues(horizontal = 6.dp))
}

@Composable internal fun AppAlphabetChoices(letters: List<String>, onJump: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyVerticalGrid(GridCells.Adaptive(52.dp), modifier.fillMaxSize().testTag("app_alphabet_choices"),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(vertical = 4.dp)) {
        items(letters, key = { it }) { letter ->
            val label = stringResource(R.string.app_alphabet_jump, letter)
            TextButton(letter, { onJump(letter) }, Modifier.fillMaxWidth().testTag("app_alphabet_jump_$letter")
                .semantics { contentDescription = label }, minWidth = 48.dp, minHeight = 48.dp,
                insideMargin = PaddingValues(0.dp))
        }
    }
}


internal fun List<AppLetterGroup<*>>.appLetterAnchors(
    firstRow: Int = 0, includeHeaders: Boolean = true,
): Map<String, Int> {
    var index = firstRow
    return associate { (letter, apps) ->
        val start = index
        index += apps.size + if (includeHeaders) 1 else 0
        letter to start
    }
}

// Keep quick jumps for long directories; short result lists can be scanned without a letter lane.
internal fun List<AppLetterGroup<*>>.needsAppCatalogIndex(): Boolean =
    size > 1 && sumOf { it.apps.size } > 10

internal fun <T> LazyListScope.appCatalogSections(
    groups: List<AppLetterGroup<T>>,
    key: (T) -> String,
    showLetters: Boolean = true,
    inCard: Boolean = false,
    row: @Composable (T) -> Unit,
) {
    groups.forEachIndexed { groupIndex, group ->
        val firstGroup = groupIndex == 0
        val lastGroup = groupIndex == groups.lastIndex
        if (showLetters) item(key = "letter:${group.letter}", contentType = "letter") {
            val surface = if (inCard) Modifier.catalogCardPart(firstGroup, false).padding(horizontal = 14.dp)
                else Modifier.fillMaxWidth()
            Text(group.letter, surface.padding(top = 10.dp, bottom = 3.dp)
                .testTag("app_catalog_letter_${group.letter}").semantics { heading() },
                fontSize = if (inCard) 13.sp else 17.sp,
                fontWeight = FontWeight.SemiBold, color = AppPalette.secondary())
        }
        itemsIndexed(group.apps, key = { _, app -> key(app) }, contentType = { _, _ -> "app" }) { index, app ->
            val lastInGroup = index == group.apps.lastIndex
            if (inCard) {
                val first = firstGroup && index == 0 && !showLetters
                val last = lastGroup && lastInGroup
                CatalogCardRow(first, last) { row(app) }
            } else {
                row(app)
                if (!lastInGroup) AppDivider()
            }
        }
    }
}

internal fun <T> LazyListScope.appCatalogCard(
    apps: List<T>, key: (T) -> String, row: @Composable (T) -> Unit,
) {
    itemsIndexed(apps, key = { _, app -> key(app) }, contentType = { _, _ -> "app" }) { index, app ->
        CatalogCardRow(index == 0, index == apps.lastIndex) { row(app) }
    }
}

@Composable private fun CatalogCardRow(first: Boolean, last: Boolean, row: @Composable () -> Unit) {
    Column(Modifier.catalogCardPart(first, last).padding(horizontal = 14.dp)) {
        row()
        if (!last) AppDivider()
    }
}

@Composable private fun Modifier.catalogCardPart(first: Boolean, last: Boolean): Modifier {
    val top = if (first) 26.dp else 0.dp
    val bottom = if (last) 26.dp else 0.dp
    return fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(CardDefaults.defaultColors().color)
}


/** A fixed, separate entry for pages whose rows already have a trailing control. */
@Composable internal fun AppAlphabetMenu(
    state: LazyListState, anchors: Map<String, Int>, interactive: Boolean = true,
) {
    if (anchors.size < 2 || !interactive) return
    var choosing by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val letters = remember(anchors) { anchors.keys.toList() }
    val availableHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    AppAlphabetButton { keyboard?.hide(); choosing = true }
    WindowDialog(show = choosing, title = stringResource(R.string.app_alphabet_index),
        onDismissRequest = { choosing = false }) {
        AppAlphabetChoices(letters, { letter ->
            choosing = false
            anchors[letter]?.let { state.requestScrollToItem(it) }
        }, Modifier.heightIn(max = minOf(availableHeight * .55f, 296.dp)))
    }
}

/** Adds a separate touch lane. The caller keeps ownership of scrolling, rows and selection. */
@Composable internal fun AppCatalogIndexLayout(
    modifier: Modifier, state: LazyListState, anchors: Map<String, Int>, interactive: Boolean = true,
    content: @Composable (endPadding: Dp) -> Unit,
) {
    val letters = remember(anchors) { anchors.keys.toList() }
    val showIndex = letters.size > 1
    val current by remember(anchors, state) {
        derivedStateOf { anchors.entries.lastOrNull { it.value <= state.firstVisibleItemIndex }?.key }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    fun jump(letter: String) {
        val row = anchors[letter] ?: return
        choosing = false
        keyboard?.hide()
        state.requestScrollToItem(row)
    }
    fun open() {
        keyboard?.hide()
        choosing = true
    }
    BoxWithConstraints(modifier) {
        val railFits = appAlphabetLetterHeight() * letters.size <= maxHeight - 24.dp
        val compactFits = maxHeight >= 48.dp
        val pickerHeight = minOf(maxHeight * .68f, 296.dp)
        val hasLane = showIndex && compactFits
        content(if (hasLane) AppAlphabetTouchWidth + 8.dp else 20.dp)
        if (hasLane && interactive) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                if (railFits) AppAlphabetRail(letters, current, ::jump, ::open)
                else AppAlphabetButton(::open)
            }
            WindowDialog(show = choosing, title = stringResource(R.string.app_alphabet_index),
                onDismissRequest = { choosing = false }) {
                AppAlphabetChoices(letters, ::jump, Modifier.heightIn(max = pickerHeight))
            }
        }
    }
}
