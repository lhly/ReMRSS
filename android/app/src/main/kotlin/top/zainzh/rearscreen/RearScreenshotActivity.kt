package top.zainzh.rearscreen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Standalone screenshot settings entry; Debug can provide a fixture shell model. */
open class RearScreenshotActivity : ComponentActivity() {
    protected open fun templateDevice(): String = android.os.Build.DEVICE
    private lateinit var page: RearScreenshotPage

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = RearScreenshotPage(this, state, ::templateDevice)
        miuixContent { AppPageWindow { page.Content(::finish) } }
    }

    override fun onSaveInstanceState(out: Bundle) {
        page.save(out)
        super.onSaveInstanceState(out)
    }

    override fun onDestroy() { page.close(); super.onDestroy() }
}

/** Settings and preview share the same template parser and compositor as real exports. */
internal class RearScreenshotPage(
    private val host: ComponentActivity,
    saved: Bundle?,
    private val templateDevice: () -> String = { android.os.Build.DEVICE },
) {
    private fun getString(id: Int) = host.getString(id)
    private fun getString(id: Int, vararg args: Any) = host.getString(id, *args)
    private fun supported() = RearShellRepository.resourceId(templateDevice(), "BK") != 0L
    private fun savedOptions() = RearScreenshotPreferences.readForDevice(host, templateDevice())
    private val worker = Executors.newSingleThreadExecutor()
    private var revision by mutableIntStateOf(0)
    private data class PreviewFrame(val bitmap: Bitmap, val color: String, val style: String)
    private var preview by mutableStateOf<PreviewFrame?>(null)
    private var loading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var previewTask: Future<*>? = null
    private var shellGuide by mutableStateOf(false)
    private var request = 0
    private val list = saved.listState("rear_screenshot_list")
    private var closed = false


    @Composable fun Content(back: () -> Unit, active: Boolean = true) {
        if (active) LaunchedEffect(Unit) {
            revision++
            if (savedOptions().shell && supported()) loadPreview()
        }
        val options = remember(revision) { savedOptions() }
        AppPageContent(getString(R.string.rear_screenshot_title), back, "screenshot_back", scrollState = list) { pageModifier, headerInset ->
            LazyColumn(state = list, modifier = pageModifier.testTag("screenshot_scroll"),
                contentPadding = PaddingValues(20.dp, headerInset + 8.dp, 20.dp, 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("switch") {
                    AppCard {
                        AppToggle(getString(R.string.rear_screenshot_shell),
                            getString(if (supported()) R.string.rear_screenshot_shell_help else R.string.rear_screenshot_unsupported),
                            options.shell, enabled = active && supported(), onChange = {
                                setShell(it)
                            })
                    }
                }
                if (options.shell && supported()) {
                    item("preview") { PreviewEditor(options, active) }
                }
                item("output") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppSection(getString(R.string.rear_screenshot_output))
                        AppCard {
                            if (options.shell && supported()) {
                                AppToggle(getString(R.string.rear_screenshot_keep_original), null,
                                    options.keepOriginal, enabled = active, onChange = {
                                        RearScreenshotPreferences.preferences(host).edit()
                                            .putBoolean("keep_original", it).apply()
                                        revision++
                                    })
                                AppDivider()
                            }
                            if (!options.shell && options.keepOriginal && supported()) {
                                SettingRecoveryLine(SettingRecovery(getString(R.string.setting_screenshot_original_paused),
                                    getString(R.string.rear_screenshot_shell), Runnable { shellGuide = true }),
                                    Modifier.padding(horizontal = 18.dp, vertical = 4.dp), interactive = active)
                                AppDivider()
                            }
                            AppRow(getString(R.string.rear_screenshot_save_location), RearScreenshotPipeline.SAVE_LOCATION,
                                Modifier.testTag("screenshot_output_location"))
                        }
                    }
                }
            }
        }
        SettingGuideSheet(active && shellGuide, getString(R.string.rear_screenshot_keep_original),
            getString(R.string.setting_screenshot_original_paused), onDismiss = { shellGuide = false }) {
            SettingGuideToggle(getString(R.string.rear_screenshot_shell), options.shell, enabled = supported()) { enabled ->
                setShell(enabled)
                shellGuide = false
            }
        }
    }

    private fun setShell(enabled: Boolean) {
        RearScreenshotPreferences.preferences(host).edit().putBoolean("shell", enabled).apply()
        revision++
        if (enabled) loadPreview() else stopPreview()
    }

    @Composable
    private fun PreviewEditor(options: RearScreenshotPreferences.Options, active: Boolean) {
        AppCard {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(getString(R.string.rear_screenshot_preview), fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, color = AppPalette.text(), modifier = Modifier.semantics { heading() })
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    if (maxWidth >= 510.dp) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Column(Modifier.weight(1f)) { PreviewFrameContent(options, active, 176.dp) }
                            Column(Modifier.weight(1f)) { PreviewChoices(options, active) }
                        }
                    } else {
                        Column {
                            PreviewFrameContent(options, active)
                            PreviewChoices(options, active)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PreviewFrameContent(options: RearScreenshotPreferences.Options, active: Boolean, height: Dp = 214.dp) {
        val frame = preview
        val stale = frame != null && (frame.color != options.color || frame.style != options.style)
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            if (frame != null) {
                Image(remember(frame) { frame.bitmap.asImageBitmap() }, getString(R.string.rear_screenshot_preview_description,
                    colorLabel(frame.color), styleLabel(frame.style)), Modifier.fillMaxSize().testTag("screenshot_preview"))
            } else if (failed) {
                PreviewFailure(active)
            } else if (loading) {
                Column(Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(getString(R.string.rear_screenshot_preparing), color = AppPalette.text(), fontSize = 14.sp)
                    Text(getString(R.string.rear_screenshot_download_help), color = AppPalette.secondary(), fontSize = 13.sp)
                }
            }
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
        if (stale) {
            Text(getString(R.string.rear_screenshot_previous_preview), Modifier.padding(top = 6.dp)
                .testTag("screenshot_previous_preview").semantics { liveRegion = LiveRegionMode.Polite },
                color = AppPalette.secondary(), fontSize = 13.sp)
        }
        if (failed && frame != null) PreviewFailure(active)
    }

    @Composable
    private fun PreviewFailure(active: Boolean) {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(getString(R.string.rear_screenshot_preview_failed), Modifier.testTag("screenshot_preview_error")
                .semantics { liveRegion = LiveRegionMode.Polite }, color = AppPalette.secondary(), fontSize = 13.sp)
            TextButton(getString(R.string.rear_screenshot_retry), ::loadPreview,
                Modifier.testTag("screenshot_preview_retry"), minHeight = 48.dp, enabled = active)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun PreviewChoices(options: RearScreenshotPreferences.Options, active: Boolean) {
        FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(getString(R.string.rear_screenshot_style), fontSize = 14.sp, color = AppPalette.text())
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(AppPalette.background()).selectableGroup().testTag("screenshot_style")) {
                listOf("full", "half").forEach { style ->
                    val selected = options.style == style
                    Box(Modifier.padding(2.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (selected) AppPalette.accent().copy(alpha = .10f) else Color.Transparent)
                        .selectable(selected, enabled = active, role = Role.RadioButton) {
                            if (!selected) selectPreviewOption("style", style)
                        }.testTag("screenshot_style_$style").padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center) {
                        Text(styleLabel(style), fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) AppPalette.accent() else AppPalette.text())
                    }
                }
            }
        }
        AppDivider()
        FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(end = 4.dp).testTag("screenshot_color")) {
                Text(getString(R.string.rear_screenshot_color), fontSize = 14.sp, color = AppPalette.text())
                Text(colorLabel(options.color), color = AppPalette.secondary(), fontSize = 12.sp)
            }
            FlowRow(Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                RearShellCatalog.colors(templateDevice()).forEach { color ->
                    val selected = options.color == color
                    val label = colorLabel(color)
                    Box(Modifier.size(48.dp).clip(CircleShape)
                        .selectable(selected, enabled = active, role = Role.RadioButton) {
                            if (!selected) selectPreviewOption("color", color)
                        }.testTag("screenshot_color_$color").semantics { contentDescription = label },
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(33.dp).border(2.dp, if (selected) AppPalette.accent() else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(23.dp).background(shellSwatch(color), CircleShape)
                                .border(1.dp, AppPalette.secondary().copy(alpha = .26f), CircleShape))
                        }
                    }
                }
            }
        }
    }

    // These tones represent the device finishes, not a second UI theme.
    private fun shellSwatch(color: String): Color = Color(when (color) {
        "WH" -> 0xFFF5F4F6; "PU" -> 0xFFB9AAD2; "LG" -> 0xFFB4D3B8
        "PK" -> 0xFFE7B8C7; "DB" -> 0xFF455877; "RD" -> 0xFFAE3743
        "CY" -> 0xFFC8646F; else -> 0xFF28292D
    })

    private fun selectPreviewOption(key: String, value: String) {
        RearScreenshotPreferences.preferences(host).edit().putString(key, value).apply()
        revision++
        loadPreview()
    }

    private fun styleLabel(style: String) = getString(if (style == "half") R.string.rear_screenshot_half else R.string.rear_screenshot_full)
    private fun colorLabel(color: String) = getString(when (color) {
        "WH" -> R.string.rear_screenshot_white; "PU" -> R.string.rear_screenshot_purple
        "LG" -> R.string.rear_screenshot_green; "PK" -> R.string.rear_screenshot_pink
        "DB" -> R.string.rear_screenshot_deep_blue; "RD" -> R.string.rear_screenshot_red
        "CY" -> R.string.rear_screenshot_transparent_red; else -> R.string.rear_screenshot_black
    })
    private fun loadPreview() {
        val token = ++request
        val options = savedOptions()
        previewTask?.cancel(false)
        val current = preview
        if (current?.color == options.color && current.style == options.style) {
            loading = false
            failed = false
            return
        }
        loading = true
        failed = false
        previewTask = worker.submit {
            val result = runCatching {
                RearShellRepository.loadForDevice(host.applicationContext, templateDevice(), options.style, options.color).use { asset ->
                    val g = asset.geometry
                    val sample = Bitmap.createBitmap(g.width.toInt(), g.height.toInt(), Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(sample)
                        canvas.drawColor(android.graphics.Color.rgb(36, 107, 223))
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE; textSize = 68f; textAlign = Paint.Align.CENTER
                        }
                        // Label the unobscured side of the physical rear display.
                        canvas.drawText(getString(R.string.app_name), sample.width * .65f, sample.height * .55f, paint)
                        val composed = RearScreenshotPipeline.compose(sample, 0, asset)
                        try { Bitmap.createScaledBitmap(composed, (600f * composed.width / composed.height).toInt(), 600, true) }
                        finally { composed.recycle() }
                    } finally { sample.recycle() }
                }
            }
            result.exceptionOrNull()?.let { android.util.Log.w("RearScreenshot", "Frame preview unavailable", it) }
            host.runOnUiThread {
                if (!closed && !host.isDestroyed && !host.isFinishing && token == request) {
                    result.getOrNull()?.let { preview = PreviewFrame(it, options.color, options.style) }
                    failed = result.isFailure; loading = false
                } else result.getOrNull()?.recycle()
            }
        }
    }

    private fun stopPreview() {
        request++
        previewTask?.cancel(false)
        preview = null
        loading = false
        failed = false
    }

    fun save(out: Bundle) = out.saveList("rear_screenshot_list", list)

    fun close() {
        closed = true
        request++
        worker.shutdownNow()
    }
}
