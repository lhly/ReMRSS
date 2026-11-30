package top.zainzh.rearscreen.platform.mods

import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.platform.RearCapabilityCore
import top.zainzh.rearscreen.platform.SessionOwner
import top.zainzh.rearscreen.platform.SceneOpenResult
import java.util.concurrent.atomic.AtomicBoolean

internal data class ModSceneOpenFeedback(
    val message: String, val failed: Boolean = false, val retry: Boolean = false, val brief: Boolean = false,
)

/** Called only from host UI after a real user click. Reuses an existing verified lease when possible. */
internal fun Context.openInstalledModRear(
    id: String,
    scope: CoroutineScope,
    sourceCurrent: () -> Boolean = { true },
    closeStaleNewScene: Boolean = false,
    onOpened: (SessionOwner, String) -> Unit = { _, _ -> },
    onClosed: (String) -> Unit = {},
    onFeedback: (ModSceneOpenFeedback) -> Unit,
) {
    fun showFeedback(message: String, failed: Boolean = false, retry: Boolean = false, brief: Boolean = false) =
        onFeedback(ModSceneOpenFeedback(message, failed, retry, brief))
    val mod = ModPackageStore.installed(this, id) ?: run {
        showFeedback(getString(R.string.mod_scene_package_unverified), failed = true)
        return
    }
    if (!mod.enabled || "rear.scene" !in mod.grantedCapabilities) {
        showFeedback(getString(R.string.mod_scene_permission_missing), failed = true)
        return
    }
    val core = RearCapabilityCore.get(this)
    val verified = runCatching { ModPackageStore.find(this, id) }.getOrNull()
    if (verified == null || verified.authorFingerprint != mod.authorFingerprint ||
        verified.versionCode != mod.versionCode) {
        showFeedback(getString(R.string.mod_scene_package_unverified), failed = true)
        return
    }
    val request = initialModSceneRequest(ComponentName(this, ModRearSceneActivity::class.java), mod.grantedCapabilities)
    val owner = core.modDataOwner(id) ?: run {
        showFeedback(getString(R.string.mod_scene_owner_changed), failed = true)
        return
    }
    val installedOwnerIsCurrent = {
        val current = ModPackageStore.installed(this, id)
        sourceCurrent() && current != null && current.enabled && current.id == mod.id &&
            current.version == mod.version && current.versionCode == mod.versionCode &&
            current.authorFingerprint == mod.authorFingerprint &&
            current.logicalSessionId == mod.logicalSessionId &&
            current.grantedCapabilities == mod.grantedCapabilities &&
            ModPackageStore.find(this, id)?.let { it.authorFingerprint == mod.authorFingerprint &&
                it.version == mod.version && it.versionCode == mod.versionCode } == true
    }
    showFeedback(getString(R.string.mod_scene_connecting))
    scope.launch(Dispatchers.IO) {
        val reopenCoordinator = core.displaySessions as? ModSceneReopenCoordinator
        if (reopenCoordinator == null) {
            android.util.Log.w("ModSceneOpen", "stage=reopen_route_unavailable")
            withContext(Dispatchers.Main) {
                showFeedback(getString(R.string.mod_scene_backend_unavailable), failed = true)
            }
            return@launch
        }
        val reopen = reopenCoordinator.reopenOwnedModScene(
            owner = owner,
            component = request.component,
            grantedCapabilities = mod.grantedCapabilities,
            isInstalledOwnerCurrent = installedOwnerIsCurrent,
        )
        when (reopen) {
            is ModSceneReopenResult.Resumed -> {
                android.util.Log.i("ModSceneOpen", "stage=existing_session_resumed session=${reopen.sessionId} generation=${reopen.generation} region=${reopen.region.name}")
                withContext(Dispatchers.Main) {
                    if (sourceCurrent()) onOpened(owner, reopen.sessionId)
                    showFeedback(getString(R.string.mod_scene_resumed), brief = true)
                }
                return@launch
            }
            ModSceneReopenResult.Busy -> {
                android.util.Log.i("ModSceneOpen", "stage=reopen_busy region=${request.region.name} keepVisible=${request.keepVisible}")
                withContext(Dispatchers.Main) { showFeedback(getString(R.string.mod_scene_busy), failed = true, retry = true) }
                return@launch
            }
            is ModSceneReopenResult.Rejected -> {
                android.util.Log.i("ModSceneOpen", "stage=reopen_rejected error=${reopen.error.name}")
                withContext(Dispatchers.Main) {
                    showFeedback(sceneErrorMessage(reopen.error), failed = true, retry = reopen.error == top.zainzh.rearscreen.platform.SceneError.DISPLAY_BUSY)
                }
                return@launch
            }
            is ModSceneReopenResult.Pending -> {
                android.util.Log.i("ModSceneOpen", "stage=reopen_pending session=${reopen.sessionId} generation=${reopen.generation} reason=${reopen.reason.name}")
                val confirmed = withTimeoutOrNull(5_000L) {
                    while (true) {
                        val snapshot = runCatching {
                            core.displaySessions.queryScenePresentation(owner, reopen.sessionId, reopen.generation)
                        }.getOrNull()
                        if (snapshot?.sessionId == reopen.sessionId && snapshot.generation == reopen.generation && snapshot.visible) {
                            return@withTimeoutOrNull true
                        }
                        delay(250L)
                    }
                    false
                } ?: false
                withContext(Dispatchers.Main) {
                    if (confirmed) {
                        if (sourceCurrent()) onOpened(owner, reopen.sessionId)
                        showFeedback(getString(R.string.mod_scene_resumed), brief = true)
                    }
                    else showFeedback(getString(R.string.mod_scene_resume_unconfirmed), failed = true, retry = true)
                }
                return@launch
            }
            ModSceneReopenResult.NoExistingSession -> {
                android.util.Log.i("ModSceneOpen", "stage=no_owned_session region=${request.region.name} keepVisible=${request.keepVisible}")
            }
        }

        if (!installedOwnerIsCurrent()) {
            withContext(Dispatchers.Main) {
                showFeedback(getString(R.string.mod_scene_owner_changed), failed = true)
            }
            return@launch
        }
        val token = runCatching {
            core.issueSceneActivationAfterUserConfirmation(owner, request)
        }.getOrElse { exception ->
            withContext(Dispatchers.Main) {
                showFeedback(getString(R.string.mod_scene_open_failed, exception.message ?: getString(R.string.mod_scene_authorization_unavailable)),
                    failed = true)
            }
            return@launch
        }
        if (!installedOwnerIsCurrent()) {
            withContext(Dispatchers.Main) {
                showFeedback(getString(R.string.mod_scene_owner_changed), failed = true)
            }
            return@launch
        }
        val closedDuringOpen = AtomicBoolean()
        val result = runCatching {
            core.displaySessions.openScene(owner, request, token, object : top.zainzh.rearscreen.platform.SceneObserver {
                override fun onSceneEvent(sessionId: String, generation: Long, event: top.zainzh.rearscreen.platform.SceneEvent) {
                    when (event) {
                        top.zainzh.rearscreen.platform.SceneEvent.BackendLost -> scope.launch(Dispatchers.Main) {
                            showFeedback(getString(R.string.mod_scene_backend_lost), failed = true)
                        }
                        is top.zainzh.rearscreen.platform.SceneEvent.Closed -> {
                            closedDuringOpen.set(true)
                            scope.launch(Dispatchers.Main) { onClosed(sessionId) }
                            if (event.reason == top.zainzh.rearscreen.platform.SceneCloseReason.LAUNCH_EXPIRED) {
                                scope.launch(Dispatchers.Main) {
                                    showFeedback(sceneErrorMessage(top.zainzh.rearscreen.platform.SceneError.STALE_SESSION),
                                        failed = true, retry = true)
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            })
        }
        val newSession = (result.getOrNull() as? SceneOpenResult.Accepted)?.handle?.sessionId
        var delivered = false
        try {
            withContext(Dispatchers.Main) {
                result.onSuccess { opened ->
                    when (opened) {
                        is SceneOpenResult.Rejected -> {
                            android.util.Log.i("ModSceneOpen", "stage=busy_or_rejected error=${opened.code.name} retryable=${opened.retryable} region=${request.region.name} keepVisible=${request.keepVisible}")
                            showFeedback(sceneErrorMessage(opened.code), failed = true, retry = opened.retryable)
                        }
                        is SceneOpenResult.Accepted -> {
                            if (closeStaleNewScene && closedDuringOpen.get()) {
                                showFeedback(getString(R.string.mod_scene_request_expired), failed = true, retry = true)
                                return@onSuccess
                            }
                            if (sourceCurrent()) {
                                onOpened(owner, opened.handle.sessionId)
                                delivered = true
                            }
                            android.util.Log.i("ModSceneOpen", "stage=new_session_accepted session=${opened.handle.sessionId} generation=${opened.handle.generation} region=${request.region.name} rotation=${request.contentRotation} keepVisible=${request.keepVisible}")
                            showFeedback(getString(R.string.mod_scene_request_sent), brief = true)
                        }
                    }
                }.onFailure { exception ->
                    android.util.Log.i("ModSceneOpen", "stage=open_failed type=${exception.javaClass.simpleName}")
                    showFeedback(getString(R.string.mod_scene_open_failed, exception.message ?: getString(R.string.mod_scene_service_unavailable)),
                        failed = true)
                }
            }
        } finally {
            if (closeStaleNewScene && !delivered && newSession != null && !closedDuringOpen.get()) {
                core.displaySessions.closeScene(owner, newSession)
            }
        }
    }
}

private fun Context.sceneErrorMessage(code: top.zainzh.rearscreen.platform.SceneError): String = when (code) {
    top.zainzh.rearscreen.platform.SceneError.BACKEND_UNAVAILABLE -> getString(R.string.mod_scene_backend_unavailable)
    top.zainzh.rearscreen.platform.SceneError.UNSUPPORTED -> getString(R.string.mod_scene_unsupported)
    top.zainzh.rearscreen.platform.SceneError.DISPLAY_UNAVAILABLE -> getString(R.string.mod_scene_display_unavailable)
    top.zainzh.rearscreen.platform.SceneError.DISPLAY_BUSY -> getString(R.string.mod_scene_display_busy)
    top.zainzh.rearscreen.platform.SceneError.CAPABILITY_DENIED -> getString(R.string.mod_scene_capability_denied)
    top.zainzh.rearscreen.platform.SceneError.STALE_SESSION -> getString(R.string.mod_scene_request_expired)
    top.zainzh.rearscreen.platform.SceneError.INVALID_COMPONENT,
    top.zainzh.rearscreen.platform.SceneError.INVALID_STATE,
    top.zainzh.rearscreen.platform.SceneError.LIMIT_EXCEEDED,
    top.zainzh.rearscreen.platform.SceneError.STORAGE_FAILED -> getString(R.string.mod_scene_request_failed, code.name)
}
