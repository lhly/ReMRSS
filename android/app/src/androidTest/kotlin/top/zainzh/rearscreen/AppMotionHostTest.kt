package top.zainzh.rearscreen

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.window.WindowDialog

/** Exercises the real window factory (without a Compose test rule's replacement clock). */
class AppMotionHostTest {
    @Test fun animationSpeedIsSharedByPageAndMiuixWindow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = animationPrefs(context)
        val oldSpeed = prefs.getString(ANIMATION_SPEED_KEY, null)
        val systemScale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val samples = LinkedBlockingQueue<Sample>()
        val ordered = listOf(AppAnimationSpeed.BALANCED, AppAnimationSpeed.ELEGANT, AppAnimationSpeed.FAST)
        prefs.edit().putString(ANIMATION_SPEED_KEY, ordered.first().name).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContentView(ComposeView(activity).apply {
                        setContent {
                            AppTheme {
                                val speed = observeAppAnimationSpeed()
                                Box {
                                    MotionProbe("page", speed, samples)
                                    MotionProbe("explicit", speed, samples)
                                    WindowDialog(show = true, title = "Motion timing", onDismissRequest = {}) {
                                        Text("Window")
                                        MotionProbe("dialog", speed, samples)
                                    }
                                }
                            }
                        }
                    })
                }
                val times = mutableMapOf<AppAnimationSpeed, Long>()
                ordered.forEach { speed ->
                    if (speed != ordered.first()) scenario.onActivity {
                        prefs.edit().putString(ANIMATION_SPEED_KEY, speed.name).apply()
                    }
                    val pair = List(3) { checkNotNull(samples.poll(8, TimeUnit.SECONDS)) { "No sample for ${speed.name}" } }
                    assertEquals(setOf("page", "dialog", "explicit"), pair.map { it.surface }.toSet())
                    pair.forEach { sample ->
                        assertEquals(speed, sample.speed)
                        val expected = if (sample.surface == "explicit") systemScale else systemScale * speed.durationFactor
                        assertEquals(expected, sample.scale, .001f)
                    }
                    times[speed] = pair.single { it.surface == "page" }.duration
                }
                if (systemScale >= 1f) {
                    assertTrue("Real page animation must be faster in Fast than in Elegant: $times",
                        times.getValue(AppAnimationSpeed.FAST) + 30 < times.getValue(AppAnimationSpeed.ELEGANT))
                }
            }
        } finally {
            prefs.edit().putString(ANIMATION_SPEED_KEY, oldSpeed).commit()
        }
    }

    private data class Sample(val surface: String, val speed: AppAnimationSpeed, val scale: Float, val duration: Long)

    @Composable private fun MotionProbe(surface: String, speed: AppAnimationSpeed, samples: LinkedBlockingQueue<Sample>) {
        LaunchedEffect(speed) {
            if (surface == "explicit") {
                withSystemMotionScale { collectSample(surface, speed, samples) }
            } else collectSample(surface, speed, samples)
        }
    }

    private suspend fun collectSample(surface: String, speed: AppAnimationSpeed, samples: LinkedBlockingQueue<Sample>) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val start = SystemClock.uptimeMillis()
        Animatable(0f).animateTo(1f, tween(420))
        samples.add(Sample(surface, speed, scale, SystemClock.uptimeMillis() - start))
    }
}
