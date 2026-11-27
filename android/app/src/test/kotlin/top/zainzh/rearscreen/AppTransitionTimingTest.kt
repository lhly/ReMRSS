package top.zainzh.rearscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTransitionTimingTest {
    @Test fun fastAndElegantDifferWhileTheSurfaceIsStillVisiblyMoving() {
        for (kind in listOf(AppTransitionKind.PAGE, AppTransitionKind.SOURCE_ROW)) {
            val elegant = AppAnimationSpeed.ELEGANT.transitionTiming(kind)
            val balanced = AppAnimationSpeed.BALANCED.transitionTiming(kind)
            val fast = AppAnimationSpeed.FAST.transitionTiming(kind)
            assertEquals(260, balanced.enterMillis)
            assertEquals(220, balanced.exitMillis)
            assertTrue("$kind must begin moving promptly in every preset",
                listOf(elegant, balanced, fast).all { millisecondsTo(it, .10f) <= 32 })
            assertTrue("$kind must put a perceptible difference in the main travel",
                millisecondsTo(elegant, .90f) - millisecondsTo(fast, .90f) >= 80)
            if (kind == AppTransitionKind.PAGE) {
                assertTrue("Fast must arrive visibly earlier, not just settle sooner", millisecondsTo(fast, .90f) <= 60)
            }
            assertTrue("$kind balanced sits between the two visible arrival times",
                millisecondsTo(fast, .90f) < millisecondsTo(balanced, .90f) &&
                    millisecondsTo(balanced, .90f) < millisecondsTo(elegant, .90f))
            assertTrue("$kind button back should be quicker than entry",
                listOf(elegant, balanced, fast).all { it.exitMillis < it.enterMillis })
        }
    }

    private fun millisecondsTo(timing: AppTransitionTiming, progress: Float): Int =
        (0..timing.enterMillis).first { timing.easing.transform(it.toFloat() / timing.enterMillis) >= progress }
}
