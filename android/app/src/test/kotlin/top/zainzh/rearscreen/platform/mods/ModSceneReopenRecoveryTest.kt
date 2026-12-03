package top.zainzh.rearscreen.platform.mods

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModSceneReopenRecoveryTest {
    private val pendingWindow = ModSceneReopenResult.Pending(
        sessionId = "session-a",
        generation = 7L,
        reason = ModSceneReopenPendingReason.SCENE_WINDOW_NOT_VISIBLE,
    )

    @Test fun aNewActivityVisibilityEdgeAllowsOneExactTaskRecheck() = runBlocking {
        var activityVisibilitySequence = 12L
        launch {
            delay(10L)
            activityVisibilitySequence++
        }

        val sawWindowEdge = awaitPendingModSceneWindowEdge(
            pending = pendingWindow,
            baselineActivityVisibilitySequence = 12L,
            isCurrent = { true },
            currentActivityVisibilitySequence = { activityVisibilitySequence },
            timeoutMillis = 200L,
            pollIntervalMillis = 1L,
        )

        assertTrue(sawWindowEdge)
    }

    @Test fun visibleStateOrPowerRevisionWithoutANewActivityEdgeDoesNotConfirm() = runBlocking {
        val activityVisibilitySequence = 12L

        val sawWindowEdge = awaitPendingModSceneWindowEdge(
            pending = pendingWindow,
            baselineActivityVisibilitySequence = 12L,
            isCurrent = { true },
            currentActivityVisibilitySequence = { activityVisibilitySequence },
            timeoutMillis = 20L,
            pollIntervalMillis = 2L,
        )

        assertFalse(sawWindowEdge)
    }

    @Test fun taskAmbiguityCannotBeUpgradedByANewActivityVisibilityEdge() = runBlocking {
        val ambiguous = pendingWindow.copy(reason = ModSceneReopenPendingReason.TASK_VISIBILITY_AMBIGUOUS)

        val sawWindowEdge = awaitPendingModSceneWindowEdge(
            pending = ambiguous,
            baselineActivityVisibilitySequence = 12L,
            isCurrent = { true },
            currentActivityVisibilitySequence = { 13L },
            timeoutMillis = 100L,
            pollIntervalMillis = 1L,
        )

        assertFalse(sawWindowEdge)
    }

    @Test fun ownerExpiryWhileReadingVisibilityEdgeRejectsThatEdge() = runBlocking {
        var currentChecks = 0

        val sawWindowEdge = awaitPendingModSceneWindowEdge(
            pending = pendingWindow,
            baselineActivityVisibilitySequence = 12L,
            isCurrent = { ++currentChecks == 1 },
            currentActivityVisibilitySequence = { 13L },
            timeoutMillis = 100L,
            pollIntervalMillis = 1L,
        )

        assertFalse(sawWindowEdge)
        assertTrue("the exact owner is rechecked after reading its new window edge", currentChecks >= 2)
    }
}
