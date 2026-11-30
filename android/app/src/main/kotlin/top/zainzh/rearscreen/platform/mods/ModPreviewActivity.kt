package top.zainzh.rearscreen.platform.mods

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import top.zainzh.rearscreen.platform.RearCapabilityCore
import top.yukonga.miuix.kmp.basic.Text
import top.zainzh.rearscreen.AppCard
import top.zainzh.rearscreen.AppSettingsReveal
import top.zainzh.rearscreen.AppNavigationChevron
import top.zainzh.rearscreen.AppPalette
import top.zainzh.rearscreen.AppRow
import top.zainzh.rearscreen.AppSection
import top.zainzh.rearscreen.AppToggle
import top.zainzh.rearscreen.AppPageContent
import top.zainzh.rearscreen.AppPageWindow
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.miuixContent

/** Same Compose/Miuix node renderer as the live Mod scene, without a display lease or reducer. */
class ModPreviewActivity : ComponentActivity() {
    private lateinit var page: ModPreviewPage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = ModPreviewPage(this, intent.getStringExtra("mod_id").orEmpty(), savedInstanceState, ::finish)
        page.setRouteActive(true)
        miuixContent { AppPageWindow { page.Content() } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        page.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        page.close()
        super.onDestroy()
    }
}

internal class ModPreviewPage(
    private val activity: ComponentActivity,
    val modId: String,
    state: Bundle?,
    private val back: () -> Unit,
) {
    private val scroll = ScrollState(state?.getInt("preview_scroll") ?: 0)
    private var routeActive = false
    private var closed = false
    private val visibility = object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) = updateSubscription()
        override fun onPause(owner: LifecycleOwner) = stopHostData()
    }
    private var pkg by mutableStateOf<VerifiedModPackage?>(null)
    private var initialModel by mutableStateOf<ModPersistedModel?>(null)
    private var failure by mutableStateOf("")
    private var hostData by mutableStateOf(JSONObject())
    private var dataSubscription: Closeable? = null
    private val hostDataEpoch = ModDataSubscriptionEpoch()
    private val core by lazy { RearCapabilityCore.get(activity) }

    init {
        activity.lifecycle.addObserver(visibility)
        activity.lifecycleScope.launch {
            val loaded = runCatching {
                withContext(Dispatchers.IO) {
                    val verified = ModPackageStore.find(activity, modId) ?: error("找不到已导入的 Mod")
                    val stored = ModPackageStore.model(activity, modId)
                    verified to stored?.copy(
                        state = stored.state?.let { JSONObject(it.toString()) },
                        config = JSONObject(stored.config.toString())
                    )
                }
            }
            if (closed) return@launch
            loaded.onSuccess { (verified, model) ->
                pkg = verified
                initialModel = model ?: ModPersistedModel(null, defaultConfig(verified.configSchema), 0, verified.dataVersion)
                updateSubscription()
            }.onFailure { failure = it.message ?: "无法载入预览" }
        }
    }

    @Composable
    fun Content() {
        val active = pkg
        val saved = initialModel
        AppPageContent(stringResource(R.string.mod_preview_title), back, "mod_preview_back", bodyScrollState = scroll) { body, header ->
            Column(body.padding(horizontal = 20.dp).verticalScroll(scroll)
                .padding(top = header + 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (failure.isNotEmpty()) AppCard { Text(failure, Modifier.padding(18.dp), color = AppPalette.destructive()) }
                if (active != null && saved != null) PreviewBody(active, saved, hostData)
            }
        }
    }

    fun save(state: Bundle) {
        state.putInt("preview_scroll", scroll.value)
    }

    fun setRouteActive(active: Boolean) {
        if (routeActive == active || closed) return
        routeActive = active
        updateSubscription()
    }

    fun close() {
        closed = true
        activity.lifecycle.removeObserver(visibility)
        stopHostData()
    }

    private fun updateSubscription() {
        if (routeActive && !closed && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startHostData()
        else stopHostData()
    }

    private fun startHostData() {
        dataSubscription?.close()
        dataSubscription = null
        val generation = hostDataEpoch.start()
        hostData = JSONObject()
        val active = pkg ?: return
        val fields = ModHostDataSnapshot.fieldsFor(active)
        if (fields.isEmpty()) return
        val owner = core.modDataOwner(active.id) ?: return
        dataSubscription = ModHostDataSnapshot.observe(core, owner, fields) { snapshot ->
            activity.runOnUiThread { if (hostDataEpoch.isCurrent(generation) && !closed && !activity.isFinishing && !activity.isDestroyed) hostData = snapshot }
        }
    }

    private fun stopHostData() {
        hostDataEpoch.stop()
        dataSubscription?.close()
        dataSubscription = null
        hostData = JSONObject()
    }
}

@androidx.compose.runtime.Composable
private fun PreviewBody(pkg: VerifiedModPackage, initial: ModPersistedModel, hostData: JSONObject) {
    var rear by rememberSaveable(pkg.id) { mutableStateOf(pkg.rearScene!=null) }
    var preset by rememberSaveable(pkg.id) { mutableStateOf(0) }
    var dark by rememberSaveable(pkg.id) { mutableStateOf(0) }
    var scale by rememberSaveable(pkg.id) { mutableStateOf(0) }
    var rotation by rememberSaveable(pkg.id) { mutableStateOf(0) }
    var safeArea by rememberSaveable(pkg.id) { mutableStateOf(true) }
    var blackCover by rememberSaveable(pkg.id) { mutableStateOf(false) }
    var temporaryCover by rememberSaveable(pkg.id) { mutableStateOf(0) }
    var optionsExpanded by rememberSaveable(pkg.id) { mutableStateOf(false) }
    var fitActualSize by rememberSaveable(pkg.id) { mutableStateOf(true) }
    val overlays = listOf("无", "通知示例", "充电示例")
    var config by remember(pkg.id) { mutableStateOf(JSONObject(initial.config.toString())) }
    var previewMessage by rememberSaveable(pkg.id) { mutableStateOf("") }
    val previewState = rememberSaveableStateHolder()
    val presets = listOf(PreviewSize(400, 400), PreviewSize(360, 640), PreviewSize(640, 360), PreviewSize(347, 212, dp = true))
    val scales = listOf(1f, 1.3f, 1.6f, 2f)
    val rotations = listOf(0, 90, 180, 270)
    val themeNames = listOf("跟随系统", "浅色", "深色")

    val chosen = presets[preset]
    AppSection("${pkg.name} · ${if (rear) "背屏场景" else "设置场景"}")
    BoxWithConstraints(Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) {
        val quarterTurn = rotations[rotation] % 180 != 0
        val contentWidth = if (quarterTurn) chosen.height else chosen.width
        val contentHeight = if (quarterTurn) chosen.width else chosen.height
        val factor = minOf(maxWidth.value / contentWidth, 360f / contentHeight, 1f)
        val layoutFactor = if (chosen.dp) 1f else factor
        val previewScale = if (chosen.dp && fitActualSize) factor else 1f
        Box(Modifier.width((contentWidth * layoutFactor * previewScale).dp)
            .height((contentHeight * layoutFactor * previewScale).dp), contentAlignment = Alignment.Center) {
          Box(Modifier.requiredSize((chosen.width * layoutFactor).dp, (chosen.height * layoutFactor).dp)
            .graphicsLayer(rotationZ = rotations[rotation].toFloat(), scaleX = previewScale, scaleY = previewScale)
            .clip(RoundedCornerShape(22.dp)).background(if (dark == 2) Color(0xFF101013) else if (dark == 1) Color(0xFFF3F3F5) else AppPalette.background())
            .border(1.dp, AppPalette.secondary().copy(alpha = .38f), RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
            val baseConfiguration = LocalConfiguration.current
            val simulatedConfiguration = remember(dark, scale, baseConfiguration) {
                Configuration(baseConfiguration).apply {
                    if (dark != 0) {
                        val mode = if (dark == 2) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                    }
                    fontScale = scales[scale]
                }
            }
            val context = LocalContext.current
            val simulatedContext = remember(simulatedConfiguration, context) { context.createConfigurationContext(simulatedConfiguration) }
            val baseDensity = LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                LocalConfiguration provides simulatedConfiguration,
                LocalContext provides simulatedContext,
                LocalDensity provides Density(baseDensity.density, scales[scale]),
            ) {
                top.zainzh.rearscreen.AppTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val cover = if (rear) temporaryCover else 0
                        if (blackCover) {
                            Box(Modifier.fillMaxSize().background(Color.Black))
                        } else if (cover != 0) {
                            PreviewTemporaryCover(charging = cover == 2, useSafeArea = safeArea)
                        } else {
                            previewState.SaveableStateProvider(if (rear) "rear" else "settings") {
                                val surface = if (safeArea) Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 20.dp)
                                    .border(1.dp, AppPalette.accent().copy(alpha = .7f), RoundedCornerShape(10.dp))
                                else Modifier.fillMaxSize()
                                Box(surface, contentAlignment = Alignment.Center) {
                                    renderPreview(pkg, initial, rear, config, hostData,
                                        onMessage = { previewMessage = it }, onConfig = { config = it })
                                }
                            }
                        }
                        if (!blackCover && rotation != 0) Text("${rotations[rotation]}°", Modifier.align(Alignment.TopEnd).padding(8.dp), color = AppPalette.secondary())
          }
                    }
                }
            }
        }
    }
    AppCard {
        AppRow(stringResource(R.string.mod_panel_preview_options), "${if (rear) "背屏" else "设置"} · ${themeNames[dark]} · ${(scales[scale] * 100).toInt()}%",
            action = { optionsExpanded = !optionsExpanded },
            trailing = { AppNavigationChevron(Modifier.rotate(if (optionsExpanded) -90f else 90f)) })
        AppSettingsReveal(optionsExpanded) {
            Column {
                if (pkg.panel == null) {
                    AppRow("场景", if (rear) "背屏" else "设置", enabled = pkg.rearScene != null, action = { rear = !rear })
                }
                AppRow("屏幕尺寸", "${chosen.width} × ${chosen.height} ${if (chosen.dp) "dp" else "px"}",
                    action = { preset = (preset + 1) % presets.size })
                if (chosen.dp) AppToggle("适合窗口", "缩放画面，但保持布局按真实尺寸计算", fitActualSize) { fitActualSize = it }
                AppToggle("显示安全区", "以边框标出内容边界", safeArea) { safeArea = it }
                AppRow("主题", themeNames[dark], action = { dark = (dark + 1) % themeNames.size })
                AppRow("字号", "${(scales[scale] * 100).toInt()}%", action = { scale = (scale + 1) % scales.size })
                AppRow("旋转", "${rotations[rotation]}°", action = { rotation = (rotation + 1) % rotations.size })
                if (rear) AppRow("模拟临时覆盖", overlays[temporaryCover], action = { temporaryCover = (temporaryCover + 1) % overlays.size })
                AppToggle("模拟纯黑遮挡", "检查黑态下内容是否被完全覆盖", blackCover) { blackCover = it }
            }
        }
    }
    if (previewMessage.isNotEmpty()) Text(previewMessage, color = AppPalette.secondary())
    Text(stringResource(R.string.mod_preview_notice), color = AppPalette.secondary())
}

@androidx.compose.runtime.Composable
private fun renderPreview(
    pkg: VerifiedModPackage,
    initial: ModPersistedModel,
    rear: Boolean,
    config: JSONObject,
    data: JSONObject,
    onMessage: (String) -> Unit,
    onConfig: (JSONObject) -> Unit,
) {
    val previewOnly = stringResource(R.string.mod_preview_action_unavailable)
    ModNativeScene(pkg, if (rear) requireNotNull(pkg.rearScene) else pkg.settingsScene, initial.state, config, ModRearInfoBindings.withPreviewData(pkg, data), rear,
        onEvent = { onMessage(previewOnly) },
        onSaveConfig = { next, done -> onConfig(JSONObject(next.toString())); done(true, null); onMessage("已更新本次预览配置") })
}

/** Fixed preview samples: no system notification access, power observation or overlay lease. */
@androidx.compose.runtime.Composable
private fun PreviewTemporaryCover(charging: Boolean, useSafeArea: Boolean) {
    Box(Modifier.fillMaxSize().background(AppPalette.background())) {
        if (charging) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.72f)
                .background(colorResource(top.zainzh.rearscreen.R.color.remrss_charging_liquid)))
        }
        Column(Modifier.fillMaxSize().padding(if (useSafeArea) 20.dp else 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (charging) {
                Text("72%", color = Color.Black)
                Text("正在充电 · 示例", color = Color.Black)
            } else {
                Text("通知示例", color = AppPalette.text())
                Text("关闭覆盖后返回 Mod", color = AppPalette.secondary())
            }
        }
    }
}

private data class PreviewSize(val width: Int, val height: Int, val dp: Boolean = false)

private fun defaultConfig(schema: JSONObject): JSONObject {
    val output = JSONObject()
    val properties = schema.optJSONObject("properties") ?: return output
    val keys = properties.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val field = properties.getJSONObject(key)
        if (field.has("default")) output.put(key, field.get("default"))
        else if (field.optString("type") == "object") output.put(key, defaultConfig(field))
    }
    return output
}
