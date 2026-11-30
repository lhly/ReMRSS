package top.zainzh.rearscreen

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.util.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal data class RouteRowOrigin(
    val itemId: String, val bounds: Rect?, val title: String, val titleBounds: Rect?,
    val titleMaxLines: Int = Int.MAX_VALUE,
    val enableSwitch: RouteRowSwitch? = null,
)

/** One interruptible push/pop presentation, shared by settings windows and hosted routes. */
internal class AppRouteMotion(
    private val activity: Context,
    initialRoute: Int,
    private val rowOriginOf: (NavigationRoutePair) -> RouteRowOrigin? = { null },
    private val parentOf: (Int) -> Int? = { NavigationMotion.parentRoute(it) },
) {
    var transitionPair by mutableStateOf<NavigationRoutePair?>(null)
        private set
    var rowOrigin by mutableStateOf<RouteRowOrigin?>(null)
        private set
    private var backPreviewProgress by mutableStateOf<Float?>(null)
    private var progressOverride by mutableFloatStateOf(Float.NaN)
    private var lastDisplayedProgress by mutableFloatStateOf(if (parentOf(initialRoute) != null) 1f else 0f)
    private val displayedMotion = MotionVelocityTracker()
    private var motionDurationScale by mutableFloatStateOf(readMotionDurationScale())
    private var animationGeneration by mutableIntStateOf(0)
    private var animationRequest by mutableStateOf<MotionAnimationRequest?>(null)
    private val backMotion = NavigationMotion()

    val durationScale get() = motionDurationScale

    fun parentRoute(route: Int): Int? = parentOf(route)
    private val animationPreferences = animationPrefs(activity)
    private data class MotionAnimationRequest(
        val generation: Int,
        val start: Float,
        val target: Float,
        val timing: AppTransitionTiming,
        val initialVelocity: Float,
        val stiffness: Float?,
        val immediate: Boolean,
    )

    private fun readMotionDurationScale(): Float =
        Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

    private fun requestMotion(
        start: Float,
        target: Float,
        velocity: Float = 0f,
        springSettle: Boolean = false,
        cancelled: Boolean = false,
        immediate: Boolean = motionDurationScale == 0f,
    ) {
        val clampedStart = NavigationMotion.clampProgress(start)
        val clampedTarget = NavigationMotion.clampProgress(target)
        progressOverride = clampedStart
        val speed = readAnimationSpeed(animationPreferences)
        val kind = if (transitionPair?.isModDetailFromList() == true) AppTransitionKind.SOURCE_ROW else AppTransitionKind.PAGE
        val stiffness = if (!springSettle) null else if (cancelled) maxOf(720f, speed.settleStiffness) else speed.settleStiffness
        animationRequest = MotionAnimationRequest(++animationGeneration, clampedStart, clampedTarget,
            speed.transitionTiming(kind), velocity, stiffness, immediate)
    }
    @Composable fun Progress(route: Int, onPopSettled: () -> Unit = {}): State<Float> {
        val settledCallback by rememberUpdatedState(onPopSettled)
        val motionProgress = remember { Animatable(lastDisplayedProgress) }
        val routeMotionProgress = remember(motionProgress) {
            derivedStateOf { backPreviewProgress ?: progressOverride.takeIf { it.isFinite() } ?: motionProgress.value }
        }
        LaunchedEffect(motionProgress) {
            snapshotFlow { motionProgress.value }.collect {
                lastDisplayedProgress = it
                displayedMotion.sample(it, android.os.SystemClock.uptimeMillis())
            }
        }
        LaunchedEffect(animationRequest?.generation) {
            val request = animationRequest ?: return@LaunchedEffect
            motionProgress.snapTo(request.start)
            lastDisplayedProgress = request.start
            progressOverride = Float.NaN
            if (request.immediate || motionDurationScale == 0f) {
                motionProgress.snapTo(request.target)
            } else withSystemMotionScale {
                val stiffness = request.stiffness
                if (stiffness != null) {
                    motionProgress.animateTo(request.target,
                        spring(dampingRatio = 1f, stiffness = stiffness),
                        initialVelocity = request.initialVelocity)
                } else {
                    motionProgress.animateTo(request.target, request.timing.spec(entering = request.target == 1f))
                }
            }
            if (animationRequest?.generation == request.generation) {
                lastDisplayedProgress = request.target
                progressOverride = Float.NaN
                transitionPair = null
                rowOrigin = null
                if (request.target == 0f) settledCallback()
                animationRequest = null
            }
        }
        LaunchedEffect(motionDurationScale) {
            if (motionDurationScale != 0f) return@LaunchedEffect
            if (backMotion.isPreviewing) {
                backMotion.cancelBackPreview()
                backPreviewProgress = null
            }
            val pair = transitionPair ?: return@LaunchedEffect
            val target = if (route == pair.childRoute) 1f else 0f
            requestMotion(lastDisplayedProgress, target, immediate = true)
        }
        DisposableEffect(activity) {
            val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
            val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { motionDurationScale = readMotionDurationScale() }
                override fun onChange(selfChange: Boolean, changed: android.net.Uri?) { motionDurationScale = readMotionDurationScale() }
            }
            activity.contentResolver.registerContentObserver(uri, false, observer)
            onDispose { activity.contentResolver.unregisterContentObserver(observer) }
        }
        return routeMotionProgress
    }

    fun showPage(previous: Int, target: Int) {
        val commit = if (backMotion.isPreviewing && parentOf(previous) == target)
            backMotion.commitBackPreview() else null
        if (backMotion.isPreviewing && commit == null) {
            backMotion.cancelBackPreview()
            backPreviewProgress = null
        }
        val pair = transitionPair?.takeIf { (target == it.parentRoute && previous == it.childRoute) ||
                (target == it.childRoute && previous == it.parentRoute) }
            ?: NavigationMotion.pairBetween(previous, target, parentOf)
        val opening = pair?.childRoute == target
        val nextOrigin = if (opening && pair != null) rowOriginOf(pair) else null
        val samePair = pair != null && pair == transitionPair
        val differentRow = samePair && opening && nextOrigin?.itemId != rowOrigin?.itemId
        val continuingTransition = samePair && !differentRow && animationRequest != null
        val previewProgress = backPreviewProgress
        val start = when {
            differentRow -> 0f
            previewProgress != null -> previewProgress
            samePair -> lastDisplayedProgress
            previous == pair?.childRoute -> 1f
            else -> 0f
        }
        backPreviewProgress = null
        if (!samePair || differentRow) rowOrigin = if (opening) nextOrigin else pair?.let(rowOriginOf)
        if (pair != null) {
            transitionPair = pair
            val targetProgress = if (target == pair.childRoute) 1f else 0f
            requestMotion(start, targetProgress,
                velocity = commit?.velocity ?: if (continuingTransition) displayedMotion.velocity else 0f,
                springSettle = commit != null || continuingTransition)
        } else {
            transitionPair = null
            progressOverride = Float.NaN
            animationRequest = null
        }
    }
    fun startBackPreview(page: Int, target: Int, initialProgress: Float) {
        val pair = transitionPair?.takeIf { it.parentRoute == target && it.childRoute == page }
            ?: NavigationMotion.pairBetween(page, target, parentOf)
            ?: return
        val origin = if (pair == transitionPair) lastDisplayedProgress else if (page == pair.childRoute) 1f else 0f
        if (pair != transitionPair) rowOrigin = rowOriginOf(pair)
        transitionPair = pair
        animationRequest = null
        progressOverride = Float.NaN
        val start = backMotion.beginBackPreview(origin)
        backPreviewProgress = start
        lastDisplayedProgress = start
        if (motionDurationScale != 0f && initialProgress > 0f) updateBackPreview(initialProgress, 0L)
    }
    fun updateBackPreview(progress: Float, frameTimeMillis: Long) {
        if (motionDurationScale == 0f) return
        backMotion.updateBackProgress(progress, frameTimeMillis)?.let {
            backPreviewProgress = it
            lastDisplayedProgress = it
        }
    }
    fun cancelBackPreview(page: Int) {
        val settle = backMotion.cancelBackPreview() ?: return
        backPreviewProgress = null
        val endpoint = transitionPair?.let { if (page == it.childRoute) 1f else 0f } ?: settle.progress
        requestMotion(lastDisplayedProgress, endpoint, settle.velocity, springSettle = true, cancelled = true)
    }
}

internal fun Modifier.retreatingRoute(readProgress: () -> Float, direction: Float): Modifier = graphicsLayer {
    val progress = readProgress()
    val retreat = .018f * progress
    scaleX = 1f - retreat
    scaleY = 1f - retreat
    translationX = -size.width * .012f * progress * direction
    alpha = 1f - .07f * progress
}

internal fun Modifier.enteringRoute(readProgress: () -> Float, direction: Float): Modifier = graphicsLayer {
    translationX = size.width * (1f - readProgress()) * direction
}

internal fun rowRevealBounds(source: Rect, viewport: Rect, progress: Float): Rect = Rect(
    lerp(source.left, viewport.left, progress), lerp(source.top, viewport.top, progress),
    lerp(source.right, viewport.right, progress), lerp(source.bottom, viewport.bottom, progress),
)

private class RouteRowOutline(private val source: Rect, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val viewport = Rect(Offset.Zero, size)
        val visibleSource = source.intersect(viewport)
        if (visibleSource.isEmpty) return Outline.Rectangle(viewport)
        val corner = CornerRadius(with(density) { 16.dp.toPx() } * (1f - progress))
        return Outline.Rounded(RoundRect(rowRevealBounds(visibleSource, viewport, progress), corner))
    }
}

/** Reveal the surface without remeasuring or stretching the detail content. */
@Composable
internal fun Modifier.revealingRouteFromRow(progress: Float, rowInWindow: Rect?): Modifier {
    val background = AppPalette.background()
    val startSurface = AppPalette.navigationSurface()
    var paneInWindow by remember { mutableStateOf(Offset.Zero) }
    val p = NavigationMotion.clampProgress(progress)
    val contentStart = .18f
    val source = rowInWindow?.translate(-paneInWindow)
    val outline = remember(source, p) { source?.let { RouteRowOutline(it, p) } }
    return onGloballyPositioned { paneInWindow = it.positionInWindow() }
        .graphicsLayer {
            // A real layer outline also leaves the revealed parent area available for touches.
            if (outline != null && p < 1f) {
                shape = outline
                clip = true
            }
        }
        .drawWithContent {
            if (p > 0f) {
                if (outline != null && p < 1f) {
                    val surface = lerp(startSurface, background, (p * 1.5f).coerceAtMost(1f))
                    // The moving title replaces the original row text, rather than duplicating it.
                    drawRect(surface)
                }
                drawContent()
            }
        }
        .graphicsLayer {
            if (p < 1f) alpha = if (source == null) p else ((p - contentStart) / .54f).coerceIn(0f, 1f)
        }
}

internal fun inactiveRouteModifier(inactive: Boolean): Modifier = if (!inactive) Modifier else Modifier
        .focusProperties { canFocus = false }
        .semantics { hideFromAccessibility() }
        .pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false).consume()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }


/** A standalone workflow has the same pinned panes and motion, without a Tab rail. */
@Composable
internal fun AppStandaloneRoutes(
    root: Int,
    route: Int,
    motion: AppRouteMotion,
    onPopSettled: () -> Unit = {},
    content: @Composable (route: Int, active: Boolean) -> Unit,
) {
    AppPageWindow {
        val progress = motion.Progress(route, onPopSettled)
        val pair = motion.transitionPair
        val child = pair?.childRoute ?: route.takeIf { it != root }
        val position = remember(pair, progress) { { if (pair == null) 1f else NavigationMotion.clampProgress(progress.value) } }
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        Box(Modifier.fillMaxSize().clipToBounds()) {
            val parent = pair?.parentRoute ?: (child?.let(motion::parentRoute) ?: root)
            val rowReveal = child != null && NavigationRoutePair(parent, child).isModDetailFromList()
            val parentMotion = when {
                child == null -> Modifier
                rowReveal -> Modifier.testTag("navigation_motion_parent")
                else -> Modifier.retreatingRoute(position, direction).testTag("navigation_motion_parent")
            }
            ModRowSwitchSource(if (rowReveal) motion.rowOrigin else null, position) {
                AppRoutePane(route == parent, parentMotion) { content(parent, route == parent) }
            }
            if (child != null) {
                val pane: @Composable (Modifier) -> Unit = { childMotion ->
                    AppRoutePane(route == child, childMotion.testTag("navigation_motion_child")) {
                        content(child, route == child)
                    }
                }
                if (rowReveal) ModRowPresentation(position(), motion.rowOrigin, pane)
                else pane(Modifier.enteringRoute(position, direction))
            }
        }
    }
}

@Composable
internal fun AppRoutePane(
    active: Boolean,
    motion: Modifier,
    contentInsets: PaddingValues = PaddingValues(0.dp),
    content: @Composable () -> Unit,
) {
    // The moving page is opaque to its edge, including the safe-area band.
    // Only its contents are inset, so the rail cannot peek under the page.
    Box(Modifier.fillMaxSize().then(motion).background(AppPalette.background())
        .then(inactiveRouteModifier(!active)), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.padding(contentInsets).widthIn(max = 680.dp).fillMaxSize()
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {})) {
            content()
        }
    }
}
