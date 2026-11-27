package top.zainzh.rearscreen

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween

internal enum class AppTransitionKind { PAGE, SOURCE_ROW, MAIN_TAB }

internal data class AppTransitionTiming(val enterMillis: Int, val exitMillis: Int, val easing: Easing) {
    fun spec(entering: Boolean) = tween<Float>(if (entering) enterMillis else exitMillis, easing = easing)
}

private val pageBalanced = AppTransitionTiming(260, 220, CubicBezierEasing(.23f, 1f, .32f, 1f))
private val pageElegant = AppTransitionTiming(296, 238, CubicBezierEasing(.27f, .58f, .36f, 1f))
private val pageFast = AppTransitionTiming(144, 116, CubicBezierEasing(.22f, .95f, .31f, 1f))
private val rowBalanced = AppTransitionTiming(260, 220, CubicBezierEasing(.40f, .32f, .26f, 1f))
private val rowElegant = AppTransitionTiming(296, 238, CubicBezierEasing(.34f, .29f, .36f, 1f))
private val rowFast = AppTransitionTiming(164, 132, CubicBezierEasing(.26f, .52f, .32f, 1f))
private val tabBalanced = AppTransitionTiming(250, 250, CubicBezierEasing(.77f, 0f, .175f, 1f))
private val tabElegant = AppTransitionTiming(285, 285, CubicBezierEasing(.25f, .25f, .55f, 1f))

internal fun AppAnimationSpeed.transitionTiming(kind: AppTransitionKind) = when (kind) {
    AppTransitionKind.PAGE -> when (this) {
        AppAnimationSpeed.ELEGANT -> pageElegant
        AppAnimationSpeed.BALANCED -> pageBalanced
        AppAnimationSpeed.FAST -> pageFast
    }
    AppTransitionKind.SOURCE_ROW -> when (this) {
        AppAnimationSpeed.ELEGANT -> rowElegant
        AppAnimationSpeed.BALANCED -> rowBalanced
        AppAnimationSpeed.FAST -> rowFast
    }
    AppTransitionKind.MAIN_TAB -> when (this) {
        AppAnimationSpeed.ELEGANT -> tabElegant
        AppAnimationSpeed.BALANCED -> tabBalanced
        AppAnimationSpeed.FAST -> pageFast
    }
}
