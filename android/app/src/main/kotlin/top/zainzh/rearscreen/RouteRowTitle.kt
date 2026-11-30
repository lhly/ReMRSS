package top.zainzh.rearscreen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.ceil
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val RowTitleProgressKey = SemanticsPropertyKey<Float>("RowTitleProgress")

internal fun LayoutCoordinates.titleBoundsInWindow(): Rect =
    Rect(positionInWindow(), Size(size.width.toFloat(), size.height.toFloat()))

private class RouteTitleTarget {
    var bounds by mutableStateOf<Rect?>(null)
    var maxLines by mutableStateOf(Int.MAX_VALUE)
}
private data class RouteTitleHandoff(val target: RouteTitleTarget, val titleInFlight: Boolean)
private val LocalRouteTitleHandoff = compositionLocalOf<RouteTitleHandoff?> { null }

@Composable
internal fun Modifier.relocatingDetailTitle(maxLines: Int = Int.MAX_VALUE): Modifier {
    val handoff = LocalRouteTitleHandoff.current ?: return this
    return onGloballyPositioned {
        handoff.target.maxLines = maxLines
        handoff.target.bounds = it.titleBoundsInWindow()
    }
        .drawWithContent { if (!handoff.titleInFlight) drawContent() }
}

/** One paint-only title connects the two layouts; native semantics stay on the actual title. */
@Composable
internal fun ModRowPresentation(
    progress: Float,
    origin: RouteRowOrigin?,
    content: @Composable (Modifier) -> Unit,
) {
    val p = NavigationMotion.clampProgress(progress)
    val target = remember(origin?.itemId) { RouteTitleTarget() }
    val sourceTitle = origin?.titleBounds
    val titleInFlight = origin?.bounds != null && sourceTitle != null && p > 0f && p < 1f
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalRouteTitleHandoff provides RouteTitleHandoff(target, titleInFlight)) {
            content(Modifier.revealingRouteFromRow(p, origin?.bounds))
        }
        if (titleInFlight && origin != null && sourceTitle != null)
            MovingRowTitle(origin.title, sourceTitle, origin.titleMaxLines, target, p)
    }
}

@Composable
private fun MovingRowTitle(title: String, source: Rect, sourceMaxLines: Int, target: RouteTitleTarget, progress: Float) {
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
