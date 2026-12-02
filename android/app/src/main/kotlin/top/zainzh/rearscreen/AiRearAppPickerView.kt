package top.zainzh.rearscreen

import android.animation.ValueAnimator
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Predicate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Rear-only UI in the prepared task. The shelf owns no virtual display or input reader. */
internal object AiRearAppPickerView {
    private data class Content(val area: RearCastViewport, val apps: List<AiRearApp>)

    @JvmStatic
    fun create(host: ComponentActivity, remote: ITaskService, showApps: Boolean, launchFailed: Boolean,
        dismiss: Runnable, select: Predicate<ComponentName>): ComposeView = host.miuixComposeView {
        var content by remember { mutableStateOf<Content?>(null) }
        var loadFailed by remember { mutableStateOf(false) }
        var selectionFailed by remember { mutableStateOf(launchFailed) }
        LaunchedEffect(Unit) {
            if (!showApps) {
                // A launch failure needs a working back action even if the service is unavailable.
                content = withContext(Dispatchers.IO) {
                    runCatching { Content(RearCastGeometry.decode(remote.rearCastViewport), emptyList()) }.getOrNull()
                }
            } else {
                val result = withContext(Dispatchers.IO) {
                    runCatching { Content(RearCastGeometry.decode(remote.rearCastViewport), AiRearAppCatalog.forRearShelf(host)) }
                }
                content = result.getOrNull()
                loadFailed = result.isFailure
            }
        }
        if (showApps) {
            AiRearAppShelf(content?.area, content?.apps, loadFailed, selectionFailed,
                dismiss::run, backDispatcher = host.onBackPressedDispatcher) {
                val component = ComponentName.unflattenFromString(it.component)
                if (component == null || !select.test(component)) selectionFailed = true
            }
        } else {
            AiRearLaunchFeedback(content?.area, R.string.ai_rear_app_open_error,
                R.string.ai_rear_back_to_wallpaper, dismiss::run)
        }
    }

    @JvmStatic
    fun opening(host: ComponentActivity, area: RearCastViewport, cancel: Runnable): ComposeView =
        host.miuixComposeView { AiRearLaunchFeedback(area, R.string.ai_rear_cast_opening, android.R.string.cancel, cancel::run, false) }
}

private fun RearCastViewport?.safeInsets(): WindowInsets? = this?.let {
    WindowInsets(left, top, physicalWidth - right, physicalHeight - bottom)
}

@Composable internal fun AiRearAppShelf(
    area: RearCastViewport?, apps: List<AiRearApp>?, loadFailed: Boolean, selectionFailed: Boolean,
    dismiss: () -> Unit, backDispatcher: OnBackPressedDispatcher? = null, select: (AiRearApp) -> Unit,
) {
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    var expanded by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) { expanded = true }
    val reveal = animateFloatAsState(if (expanded) 1f else 0f,
        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "rear_app_shelf")
    val groups = remember(apps) { appLetterGroups(apps.orEmpty(), { it.label }, { it.component }) }
    val catalog = remember(groups) { groups.flatMap { it.apps } }
    val anchors = remember(groups) {
        var index = 0
        groups.associate { group ->
            val anchor = index
            index += group.apps.size
            group.letter to anchor
        }
    }
    val letters = remember(anchors) { anchors.keys.toList() }
    val gridState = rememberLazyGridState()
    var choosingLetter by rememberSaveable { mutableStateOf(false) }
    val dragPreview = remember { mutableStateOf<RearAlphabetPreview?>(null) }
    if (choosingLetter && backDispatcher != null) DisposableEffect(backDispatcher) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { choosingLetter = false }
        }
        backDispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
    fun jump(letter: String) {
        val index = anchors[letter] ?: return
        choosingLetter = false
        gridState.requestScrollToItem(index)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(AppPalette.background())
        .windowInsetsPadding(area.safeInsets() ?: WindowInsets.displayCutout).padding(horizontal = 10.dp)) {
        val shelfHeight = constraints.maxHeight
        val cellWidth = 68.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        val indexAvailable = letters.size > 1 && !loadFailed
        Box(Modifier.fillMaxSize().testTag("ai_rear_shelf").graphicsLayer {
            transformOrigin = TransformOrigin(1f, 1f) // The bottom-right tile opens this surface.
            alpha = .82f + .18f * reveal.value
            scaleX = .96f + .04f * reveal.value
            scaleY = scaleX
        }) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppBackButton({ if (choosingLetter) choosingLetter = false else dismiss() },
                        Modifier.testTag("ai_rear_shelf_back"))
                    Text(stringResource(if (choosingLetter) R.string.app_alphabet_index else R.string.ai_rear_all_apps),
                        Modifier.weight(1f).semantics { heading() },
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppPalette.text())
                    if (indexAvailable && !choosingLetter) RearAlphabetHandle(
                        letters, shelfHeight, ::jump, { dragPreview.value = it }, { choosingLetter = true },
                    )
                }
                if (choosingLetter && indexAvailable) {
                    AppAlphabetChoices(letters, ::jump, Modifier.weight(1f))
                } else {
                    if (selectionFailed) ShelfStatus(R.string.ai_rear_app_open_error)
                    when {
                        loadFailed -> if (!selectionFailed) ShelfStatus(R.string.ai_rear_app_open_error)
                        apps == null -> ShelfStatus(R.string.ai_rear_list_loading)
                        catalog.isEmpty() -> ShelfStatus(R.string.ai_rear_list_empty)
                        else -> LazyVerticalGrid(GridCells.Adaptive(cellWidth), Modifier.fillMaxWidth().weight(1f)
                            .testTag("ai_rear_shelf_grid"), state = gridState,
                            contentPadding = PaddingValues(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(catalog, key = { it.component }) { app -> AiRearAppTile(app) { select(app) } }
                        }
                    }
                }
            }
            RearAlphabetBubble(dragPreview, shelfHeight, Modifier.align(Alignment.TopEnd))
        }
    }
}

private data class RearAlphabetPreview(val letter: String, val fingerY: Float)

@Composable private fun RearAlphabetHandle(
    letters: List<String>,
    shelfHeight: Int,
    onJump: (String) -> Unit,
    onPreview: (RearAlphabetPreview?) -> Unit,
    onOpen: () -> Unit,
) {
    var handleTop by remember { mutableStateOf(0f) }
    val jump by rememberUpdatedState(onJump)
    val preview by rememberUpdatedState(onPreview)
    val label = stringResource(R.string.app_alphabet_index)
    Button(onOpen, Modifier.testTag("app_alphabet_open")
        .semantics { contentDescription = label }
        .onPlaced { handleTop = it.positionInParent().y }
        .pointerInput(letters, shelfHeight) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // A tap remains an ordinary button click. Only a vertical drag takes over.
                val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
                val top = handleTop
                val startY = top + down.position.y
                val travel = (shelfHeight - startY).coerceAtLeast(1f)
                var last: String? = null
                fun track(localY: Float) {
                    val y = top + localY
                    val index = ((y - startY) / travel * letters.size).toInt().coerceIn(letters.indices)
                    val letter = letters[index]
                    preview(RearAlphabetPreview(letter, y))
                    if (letter != last) {
                        last = letter
                        jump(letter)
                    }
                }
                try {
                    track(start.position.y)
                    verticalDrag(start.id) { change ->
                        track(change.position.y)
                        change.consume()
                    }
                } finally {
                    preview(null)
                }
            }
        }, minWidth = AppAlphabetTouchWidth, minHeight = 48.dp,
        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 3.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("A–Z", fontSize = 14.sp)
            Icon(painterResource(R.drawable.ic_ai_rear_reorder), null,
                Modifier.size(12.dp), AppPalette.secondary())
        }
    }
}

@Composable private fun RearAlphabetBubble(preview: State<RearAlphabetPreview?>, shelfHeight: Int, modifier: Modifier) {
    val letter = remember(preview) { derivedStateOf { preview.value?.letter } }.value ?: return
    val diameter = 44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(modifier.offset {
        val size = diameter.roundToPx()
        val fingerY = preview.value?.fingerY ?: 0f
        IntOffset(-56.dp.roundToPx(), (fingerY - size / 2f).roundToInt()
            .coerceIn(0, (shelfHeight - size).coerceAtLeast(0)))
    }.size(diameter).background(MiuixTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
        Text(letter, Modifier.testTag("ai_rear_alphabet_preview").semantics { hideFromAccessibility() },
            fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onPrimary)
    }
}

@Composable private fun AiRearAppTile(app: AiRearApp, select: () -> Unit) {
    val tile = RoundedCornerShape(16.dp)
    Column(Modifier.heightIn(min = 72.dp)
        .testTag("ai_rear_shelf_${app.component}")
        .aiRearPressable(app.canCast, onClick = select)
        .clip(tile).background(AppPalette.text().copy(alpha = if (app.canCast) .055f else .025f))
        .padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AiRearArtworkIcon(app.component, Modifier.size(32.dp).alpha(if (app.canCast) 1f else .48f))
        Text(app.label, color = if (app.canCast) AppPalette.text() else AppPalette.secondary(),
            fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center)
        if (!app.canCast) Text(stringResource(R.string.ai_rear_app_unavailable_short),
            fontSize = 11.sp, color = AppPalette.secondary(), textAlign = TextAlign.Center)
    }
}

@Composable internal fun AiRearLaunchFeedback(
    area: RearCastViewport?, message: Int, actionLabel: Int, action: () -> Unit, failure: Boolean = true,
) {
    Box(Modifier.fillMaxSize().then(if (failure) Modifier.background(AppPalette.background()) else Modifier)
        .windowInsetsPadding(area.safeInsets() ?: WindowInsets.displayCutout).padding(10.dp),
        contentAlignment = if (failure) Alignment.Center else Alignment.BottomCenter) {
        AppCard(Modifier.widthIn(max = 270.dp).testTag("ai_rear_launch_feedback")) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(message), fontSize = 16.sp, color = AppPalette.text(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center)
                TextButton(stringResource(actionLabel), action, Modifier.testTag("ai_rear_feedback_action"), minHeight = 48.dp)
            }
        }
    }
}

@Composable private fun ShelfStatus(id: Int) {
    Text(stringResource(id), Modifier.padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        fontSize = 14.sp, color = AppPalette.secondary())
}
