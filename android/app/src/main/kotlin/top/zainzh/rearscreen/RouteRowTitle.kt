package top.zainzh.rearscreen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.ceil
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val RowTitleProgressKey = SemanticsPropertyKey<Float>("RowTitleProgress")

internal fun LayoutCoordinates.titleBoundsInWindow(): Rect =
    Rect(positionInWindow(), Size(size.width.toFloat(), size.height.toFloat()))

internal data class RouteRowSwitch(val bounds: Rect, val checked: Boolean, val enabled: Boolean)

private class RouteRowTarget {
    var bounds by mutableStateOf<Rect?>(null)
    var maxLines by mutableStateOf(Int.MAX_VALUE)
    var switchBounds by mutableStateOf<Rect?>(null)
}
private data class RouteRowHandoff(
    val target: RouteRowTarget,
    val titleInFlight: Boolean,
    val switchInFlight: Boolean,
)
private val LocalRouteRowHandoff = compositionLocalOf<RouteRowHandoff?> { null }
private val LocalMovingModSwitch = compositionLocalOf<String?> { null }

private fun RouteRowOrigin?.movingSwitchAt(progress: Float) =
    if (this?.bounds != null && progress > 0f && progress < 1f) enableSwitch else null

@Composable
internal fun ModRowSwitchSource(origin: RouteRowOrigin?, progress: () -> Float, content: @Composable () -> Unit) {
    val movingId by remember(origin, progress) {
        derivedStateOf { origin?.itemId?.takeIf { origin.movingSwitchAt(progress()) != null } }
    }
    CompositionLocalProvider(LocalMovingModSwitch provides movingId, content = content)
}

@Composable
internal fun isMovingListModSwitch(id: String): Boolean = LocalMovingModSwitch.current == id

@Composable
internal fun isMovingDetailModSwitch(): Boolean = LocalRouteRowHandoff.current?.switchInFlight == true

@Composable
internal fun Modifier.relocatingDetailModSwitch(): Modifier {
    val handoff = LocalRouteRowHandoff.current ?: return this
    return onGloballyPositioned { handoff.target.switchBounds = it.titleBoundsInWindow() }
        .drawWithContent { if (!handoff.switchInFlight) drawContent() }
}

@Composable
internal fun Modifier.relocatingDetailTitle(maxLines: Int = Int.MAX_VALUE): Modifier {
    val handoff = LocalRouteRowHandoff.current ?: return this
    return onGloballyPositioned {
        handoff.target.maxLines = maxLines
        handoff.target.bounds = it.titleBoundsInWindow()
    }
        .drawWithContent { if (!handoff.titleInFlight) drawContent() }
}

/** Draw the moving row elements over both routes; the real controls own their normal semantics. */
@Composable
internal fun ModRowPresentation(
    progress: Float,
    origin: RouteRowOrigin?,
    content: @Composable (Modifier) -> Unit,
) {
    val p = NavigationMotion.clampProgress(progress)
    val target = remember { RouteRowTarget() }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    val sourceTitle = origin?.titleBounds
    val titleInFlight = origin?.bounds != null && sourceTitle != null && p > 0f && p < 1f
    val movingSwitch = origin.movingSwitchAt(p)
    Box(Modifier.fillMaxSize().onGloballyPositioned { overlayOrigin = it.positionInWindow() },
        contentAlignment = AbsoluteAlignment.TopLeft) {
        CompositionLocalProvider(LocalRouteRowHandoff provides RouteRowHandoff(target, titleInFlight, movingSwitch != null)) {
            content(Modifier.revealingRouteFromRow(p, origin?.bounds))
        }
        if (titleInFlight && origin != null && sourceTitle != null)
            MovingRowTitle(origin.title, sourceTitle, origin.titleMaxLines, target, p)
        if (movingSwitch != null) {
            Switch(
                checked = movingSwitch.checked,
                onCheckedChange = null,
                enabled = movingSwitch.enabled,
                modifier = Modifier.absoluteOffset {
                    val start = movingSwitch.bounds.topLeft
                    val end = target.switchBounds?.topLeft ?: start
                    val position = lerp(start, end, p) - overlayOrigin
                    IntOffset(position.x.roundToInt(), position.y.roundToInt())
                }.testTag("mod_row_switch_transition").clearAndSetSemantics { hideFromAccessibility() },
            )
        }
    }
}

@Composable
private fun MovingRowTitle(title: String, source: Rect, sourceMaxLines: Int, target: RouteRowTarget, progress: Float) {
    val measurer = rememberTextMeasurer()
    val textStyle = MiuixTheme.textStyles.main
    val textColor = AppPalette.text()
    var canvasInWindow by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().testTag("mod_row_title_transition")
        .semantics { this[RowTitleProgressKey] = progress }
        .onGloballyPositioned { canvasInWindow = it.positionInWindow() }
        .drawWithCache {
            val end = target.bounds
            val sourceText = measurer.measure(title, style = textStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                maxLines = sourceMaxLines, overflow = if (sourceMaxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = ceil(source.width).toInt().coerceAtLeast(1)))
            val targetText = end?.let {
                measurer.measure(title, style = textStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    maxLines = target.maxLines, overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = ceil(it.width).toInt().coerceAtLeast(1)))
            }
            val position = lerp(source.topLeft, end?.topLeft ?: source.topLeft, progress) - canvasInWindow
            val grow = if (end == null) 1f else lerp(1f, 1.5f, progress)
            val handoff = if (targetText == null) 0f else ((progress - .7f) / .25f).coerceIn(0f, 1f)
            onDrawBehind {
                if (handoff < 1f) scale(grow, grow, pivot = position) {
                    drawText(sourceText, color = textColor, topLeft = position, alpha = 1f - handoff)
                }
                if (targetText != null && handoff > 0f) scale(grow / 1.5f, grow / 1.5f, pivot = position) {
                    drawText(targetText, color = textColor, topLeft = position, alpha = handoff)
                }
            }
        })
}
