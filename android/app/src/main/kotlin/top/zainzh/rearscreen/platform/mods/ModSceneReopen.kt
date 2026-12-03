package top.zainzh.rearscreen.platform.mods

import android.content.ComponentName
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import top.zainzh.rearscreen.platform.CapabilityRequirement
import top.zainzh.rearscreen.platform.SceneRequest
import top.zainzh.rearscreen.platform.RearRegion
import top.zainzh.rearscreen.platform.SceneError
import top.zainzh.rearscreen.platform.SessionOwner

/** The host's “show on rear” button selects SAFE, not a content rotation. */
internal fun initialModSceneRequest(component: ComponentName, grants: Set<String>): SceneRequest {
    val keepVisible = "rear.scene.keep_visible" in grants
    return SceneRequest(
        component = component,
        region = RearRegion.CAMERA_SAFE,
        keepVisible = keepVisible,
        hasExplicitContentRotation = false,
        requiredCapabilities = buildSet {
            add(CapabilityRequirement("rear.scene", 1))
            if (keepVisible) add(CapabilityRequirement("rear.scene.keep_visible", 1))
        },
    )
}

/** Host-only route for reopening the exact live lease owned by an installed Mod. */
internal interface ModSceneReopenCoordinator {
    suspend fun reopenOwnedModScene(
        owner: SessionOwner,
        component: ComponentName,
        grantedCapabilities: Set<String>,
        isInstalledOwnerCurrent: () -> Boolean,
    ): ModSceneReopenResult
}

internal enum class ModSceneReopenPendingReason {
    TASK_VISIBILITY_AMBIGUOUS,
    SCENE_WINDOW_NOT_VISIBLE,
    PRESENTATION_UNVERIFIED,
}

/** A new Activity-window edge may trigger one exact-task confirmation; it is not proof of presentation. */
internal suspend fun awaitPendingModSceneWindowEdge(
    pending: ModSceneReopenResult.Pending,
    baselineActivityVisibilitySequence: Long,
    isCurrent: () -> Boolean,
    currentActivityVisibilitySequence: () -> Long?,
    timeoutMillis: Long = 5_000L,
    pollIntervalMillis: Long = 250L,
): Boolean {
    if (pending.reason != ModSceneReopenPendingReason.SCENE_WINDOW_NOT_VISIBLE) return false
    return withTimeoutOrNull(timeoutMillis) {
        while (true) {
            if (!runCatching(isCurrent).getOrDefault(false)) return@withTimeoutOrNull false

            val visibilitySequence = runCatching(currentActivityVisibilitySequence).getOrNull()
            if (visibilitySequence != null && visibilitySequence > baselineActivityVisibilitySequence) {
                if (!runCatching(isCurrent).getOrDefault(false)) return@withTimeoutOrNull false
                return@withTimeoutOrNull true
            }
            delay(pollIntervalMillis)
        }
        @Suppress("UNREACHABLE_CODE")
        false
    } ?: false
}

internal sealed interface ModSceneReopenResult {
    data object NoExistingSession : ModSceneReopenResult
    data object Busy : ModSceneReopenResult
    data class Pending(
        val sessionId: String,
        val generation: Long,
        val reason: ModSceneReopenPendingReason,
    ) : ModSceneReopenResult
    data class Resumed(
        val sessionId: String,
        val generation: Long,
        val region: RearRegion,
    ) : ModSceneReopenResult
    data class Rejected(val error: SceneError) : ModSceneReopenResult
}
