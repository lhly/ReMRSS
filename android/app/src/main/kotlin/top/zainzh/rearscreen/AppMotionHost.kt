package top.zainzh.rearscreen

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.View
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.WindowRecomposerFactory
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Main-display Compose windows share one timing rule, including Miuix controls and popups.
 * The back-screen renderer and input-driven progress keep their own clocks.
 */
// Keep the version-sensitive Compose window hook in this one adapter.
@OptIn(InternalComposeUiApi::class)
internal fun installAppMotionFactory() {
    val standard = WindowRecomposerFactory.LifecycleAware
    WindowRecomposerPolicy.setFactory(WindowRecomposerFactory { view ->
        if (view.display?.displayId == Display.DEFAULT_DISPLAY) {
            view.createAppMotionRecomposer()
        } else {
            standard.createRecomposer(view)
        }
    })
}

@OptIn(ExperimentalComposeUiApi::class)
private fun View.createAppMotionRecomposer(): androidx.compose.runtime.Recomposer {
    val owner = checkNotNull(findViewTreeLifecycleOwner())
    val resolver = context.contentResolver
    val durationScaleUri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
    fun systemScale() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val preferences = animationPrefs(context)
    val scale = AppWindowMotionScale(systemScale(), readAnimationSpeed(preferences))
    val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { scale.system = systemScale() }
    }
    val speedObserver = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ANIMATION_SPEED_KEY) scale.speed = readAnimationSpeed(preferences)
    }
    val observer = object : DefaultLifecycleObserver, View.OnAttachStateChangeListener {
        private var observing = false

        override fun onStart(owner: LifecycleOwner) {
            scale.speed = readAnimationSpeed(preferences)
            scale.system = systemScale()
            resolver.registerContentObserver(durationScaleUri, false, settingsObserver)
            preferences.registerOnSharedPreferenceChangeListener(speedObserver)
            observing = true
        }

        override fun onStop(owner: LifecycleOwner) { stopObserving() }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            stopObserving()
            owner.lifecycle.removeObserver(this)
            view.removeOnAttachStateChangeListener(this)
        }

        private fun stopObserving() {
            if (!observing) return
            observing = false
            resolver.unregisterContentObserver(settingsObserver)
            preferences.unregisterOnSharedPreferenceChangeListener(speedObserver)
        }
    }
    owner.lifecycle.addObserver(observer)
    addOnAttachStateChangeListener(observer)
    return createLifecycleAwareWindowRecomposer(scale, owner.lifecycle)
}


private class AppWindowMotionScale(var system: Float, var speed: AppAnimationSpeed) : MotionDurationScale {
    override val scaleFactor: Float get() = system * speed.durationFactor
    val systemOnly = object : MotionDurationScale {
        override val scaleFactor: Float get() = system
    }
}

/** Explicit transition timings already include the app preset. Inherit only Android's scale. */
internal suspend fun <T> withSystemMotionScale(block: suspend CoroutineScope.() -> T): T {
    val windowScale = coroutineContext[MotionDurationScale] as? AppWindowMotionScale
    return if (windowScale == null) coroutineScope(block) else withContext(windowScale.systemOnly, block)
}
