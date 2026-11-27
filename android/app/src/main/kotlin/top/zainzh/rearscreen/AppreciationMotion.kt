package top.zainzh.rearscreen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal class AppreciationMotion(
    initial: AppreciationMethod,
    private val scope: CoroutineScope,
    private val onMethodChanged: (AppreciationMethod) -> Unit,
) {
    private enum class Phase { Scan, Opening, Gallery, Moving }
    private var phase by mutableStateOf(Phase.Scan)
    private var dragPosition by mutableFloatStateOf(Float.NaN)
    private var dragDistance = 0f
    private var job: Job? = null
    private val scene = Animatable(Offset(initial.ordinal.toFloat(), 1f), Offset.VectorConverter)
    var method by mutableStateOf(initial)
        private set

    val scanReady: Boolean get() = phase == Phase.Scan
    val canDrag: Boolean get() = phase == Phase.Gallery
    val galleryOpen: Boolean get() = phase == Phase.Opening || phase == Phase.Gallery
    val position: Float get() = if (dragPosition.isNaN()) scene.value.x else dragPosition
    val zoom: Float get() = scene.value.y

    fun open() {
        if (!scanReady) return
        phase = Phase.Opening
        request {
            animate(galleryCenter(), PREVIEW_ZOOM, SHRINK)
            phase = Phase.Gallery
        }
    }

    fun choose(target: AppreciationMethod) {
        if (scanReady && target == method) return
        phase = Phase.Moving
        request {
            animate(scene.value.x, PREVIEW_ZOOM, SHRINK)
            animate(target.ordinal.toFloat(), PREVIEW_ZOOM, SLIDE)
            enlarge(target)
        }
    }

    fun closeGallery() {
        if (!galleryOpen) return
        phase = Phase.Moving
        request { enlarge(method) }
    }

    fun startDrag() {
        job?.cancel()
        dragPosition = scene.value.x
        dragDistance = 0f
    }

    /** All drag coordinates are relative to one card pitch, increasing to the right in the list. */
    fun drag(delta: Float) {
        if (dragPosition.isNaN()) return
        dragDistance += delta
        val current = dragPosition
        val outside = (current <= 0f && delta < 0f) || (current >= 1f && delta > 0f)
        dragPosition = current + delta * if (outside) .22f else 1f
    }

    fun stopDrag(velocity: Float) {
        if (dragPosition.isNaN()) return
        val speed = velocity.coerceIn(-7f, 7f)
        if (abs(dragDistance) < .20f && abs(speed) < 1.3f) {
            request { animate(galleryCenter(), PREVIEW_ZOOM, SHRINK) }
            return
        }
        val target = if (position + speed * .10f >= .5f) AppreciationMethod.WeChat else AppreciationMethod.Alipay
        request {
            scene.animateTo(Offset(target.ordinal.toFloat(), PREVIEW_ZOOM),
                spring(dampingRatio = .88f, stiffness = 520f, visibilityThreshold = Offset(.015f, .01f)),
                initialVelocity = Offset(speed, 0f))
            phase = Phase.Moving
            enlarge(target)
        }
    }

    private fun request(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            val pendingDrag = dragPosition
            if (!pendingDrag.isNaN()) {
                scene.snapTo(Offset(pendingDrag, PREVIEW_ZOOM))
                dragPosition = Float.NaN
            }
            block()
        }
    }

    private fun galleryCenter() = if (method == AppreciationMethod.Alipay) .30f else .70f

    private suspend fun enlarge(target: AppreciationMethod) {
        method = target
        onMethodChanged(target)
        animate(target.ordinal.toFloat(), 1f, EXPAND)
        phase = Phase.Scan
    }

    private suspend fun animate(index: Float, scale: Float, duration: Int) {
        val target = Offset(index, scale)
        if (scene.value != target) scene.animateTo(target, tween(duration, easing = easeOut))
    }

    companion object {
        const val PREVIEW_ZOOM = .62f
        const val PITCH_FRACTION = .68f
        private const val SHRINK = 135
        private const val SLIDE = 145
        private const val EXPAND = 130
        private val easeOut = CubicBezierEasing(.23f, 1f, .32f, 1f)
    }
}
