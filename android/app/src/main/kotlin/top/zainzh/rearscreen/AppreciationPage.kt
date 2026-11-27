package top.zainzh.rearscreen

import android.graphics.Bitmap
import android.util.Log
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import kotlin.math.abs

private sealed interface AppreciationShell {
    data object Loading : AppreciationShell
    data object Unavailable : AppreciationShell
    data class Ready(val bitmap: Bitmap) : AppreciationShell
}

@Composable
internal fun AppreciationPage(state: LazyListState, activity: MainActivity, active: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var selectedMethod by rememberSaveable { mutableStateOf(AppreciationMethod.Alipay) }
    val motion = remember(scope) { AppreciationMotion(selectedMethod, scope) { selectedMethod = it } }
    var loadAttempt by remember { mutableIntStateOf(0) }
    val shell by produceState<AppreciationShell>(AppreciationShell.Loading, context, loadAttempt) {
        value = AppreciationShell.Loading
        value = try {
            AppreciationShell.Ready(runInterruptible(Dispatchers.IO) { AppreciationArtwork.load(context) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("Appreciation", "Official shell unavailable", error)
            AppreciationShell.Unavailable
        }
    }
    var saving by remember { mutableStateOf(false) }
    var saveNotice by remember { mutableIntStateOf(0) }
    val frame = (shell as? AppreciationShell.Ready)?.bitmap
    fun save() {
        if (saving || !motion.scanReady) return
        val method = motion.method
        saving = true
        saveNotice = 0
        fun report(message: Int) {
            // On the no-frame path keep Retry available after saving the bare QR.
            if (frame == null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            else saveNotice = message
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { AppreciationArtwork.save(context, method, frame) }
                if (motion.scanReady && motion.method == method) report(R.string.appreciation_saved)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("Appreciation", "Could not save appreciation image", error)
                report(R.string.appreciation_save_failed)
            } finally {
                saving = false
            }
        }
    }

    val closeGallery = remember(motion) {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = motion.closeGallery()
        }
    }
    DisposableEffect(activity, closeGallery) {
        activity.onBackPressedDispatcher.addCallback(activity, closeGallery)
        onDispose { closeGallery.remove() }
    }
    SideEffect { closeGallery.isEnabled = active && motion.galleryOpen }
    val back = { if (motion.galleryOpen) motion.closeGallery() else onBack() }
    AppPageContent(stringResource(R.string.appreciation_title), back, "appreciation_back", scrollState = state) { modifier, _ ->
        BoxWithConstraints(modifier) {
            val wide = maxWidth >= 600.dp
            val topPadding = if (wide) 12.dp else 24.dp
            val bottomPadding = 24.dp
            val stageHeight = (maxHeight - topPadding - bottomPadding).coerceAtLeast(0.dp)
            val compact = stageHeight < 640.dp
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("appreciation_list"),
                state = state,
                contentPadding = PaddingValues(20.dp, topPadding, 20.dp, bottomPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item("appreciation-stage") {
                    val stage = Modifier.heightIn(min = stageHeight)
                    val controls: @Composable () -> Unit = {
                        AppreciationControls(motion, shell, saving, saveNotice, onRetry = {
                            saveNotice = 0
                            loadAttempt++
                        }, onSave = ::save, onChoose = {
                            saveNotice = 0
                            motion.choose(it)
                        })
                    }
                    if (wide) {
                        Row(stage.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                                AppreciationIntro(centered = false, compact = true)
                                controls()
                            }
                            AppreciationDisplay(motion, frame, Modifier.weight(1f))
                        }
                    } else {
                        val sectionGap = if (compact) 16.dp else 24.dp
                        Column(stage.widthIn(max = 376.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.SpaceBetween) {
                            AppreciationIntro(centered = true, compact = compact,
                                modifier = Modifier.padding(bottom = sectionGap))
                            AppreciationDisplay(motion, frame)
                            Column(Modifier.padding(top = sectionGap)) { controls() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppreciationIntro(centered: Boolean, compact: Boolean, modifier: Modifier = Modifier) {
    val alignment = if (centered) TextAlign.Center else TextAlign.Start
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.appreciation_gratitude),
            modifier = Modifier.fillMaxWidth().semantics { heading() },
            fontSize = if (compact) 28.sp else 32.sp,
            fontWeight = FontWeight.Bold,
            color = AppPalette.text(),
            textAlign = alignment,
        )
        Text(
            text = stringResource(R.string.appreciation_thanks),
            modifier = Modifier.fillMaxWidth(),
            fontSize = 16.sp,
            color = AppPalette.secondary(),
            textAlign = alignment,
        )
    }
}

@Composable
private fun AppreciationControls(
    motion: AppreciationMotion,
    shell: AppreciationShell,
    saving: Boolean,
    notice: Int,
    onRetry: () -> Unit,
    onSave: () -> Unit,
    onChoose: (AppreciationMethod) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppCard {
            Row(
                Modifier.fillMaxWidth().padding(4.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (method in AppreciationMethod.entries) {
                    val isSelected = method == motion.method
                    TextButton(
                        text = stringResource(method.nameRes),
                        onClick = { onChoose(method) },
                        modifier = Modifier.weight(1f).testTag("appreciation_method_${method.name.lowercase()}")
                            .semantics { selected = isSelected },
                        minHeight = 52.dp,
                        cornerRadius = 22.dp,
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.textButtonColors().copy(
                            color = if (isSelected) Color(method.accent) else Color.Transparent,
                            textColor = if (isSelected) Color.White else AppPalette.text(),
                        ),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val hint = when {
                saving -> R.string.appreciation_saving
                motion.galleryOpen -> R.string.appreciation_swipe_hint
                notice != 0 -> notice
                shell is AppreciationShell.Loading -> R.string.appreciation_shell_loading
                shell is AppreciationShell.Unavailable -> R.string.appreciation_shell_unavailable
                else -> R.string.appreciation_open_hint
            }
            if (hint == R.string.appreciation_shell_unavailable) {
                TextButton(stringResource(hint), onRetry, Modifier.weight(1f).testTag("appreciation_retry_shell"),
                    minHeight = 48.dp, minWidth = 0.dp, insideMargin = PaddingValues(horizontal = 4.dp),
                    colors = ButtonDefaults.textButtonColors().copy(color = Color.Transparent))
            } else {
                Text(stringResource(hint), fontSize = 13.sp, color = AppPalette.secondary(),
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            }
            Button(
                onClick = onSave, enabled = motion.scanReady && !saving,
                modifier = Modifier.testTag("appreciation_save"),
                minHeight = 48.dp, minWidth = 0.dp, cornerRadius = 14.dp,
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors().copy(color = Color.Transparent, disabledColor = Color.Transparent),
            ) {
                val tint = if (motion.scanReady && !saving) AppPalette.text() else AppPalette.secondary().copy(alpha = .55f)
                Icon(painterResource(R.drawable.ic_appreciation_download), null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (shell is AppreciationShell.Ready) R.string.appreciation_save_image
                    else R.string.appreciation_save_code), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = tint)
            }
        }
    }
}

@Composable
private fun AppreciationDisplay(motion: AppreciationMotion, frame: Bitmap?, modifier: Modifier = Modifier) {
    val hasShell = frame != null
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(AppreciationArtwork.WIDTH.toFloat() / AppreciationArtwork.HEIGHT)
        .testTag("appreciation_device")) {
        val width = maxWidth
        val height = maxHeight
        val units = width / AppreciationArtwork.WIDTH
        val pane = AppreciationArtwork.pane
        val imageSpace = if (hasShell) {
            Modifier.absoluteOffset(units * pane.left, units * pane.top)
                .size(units * pane.width(), units * pane.height())
        } else {
            Modifier.align(Alignment.Center).size(width * .87f, height * .66f)
                .background(AppPalette.navigationSurface(), RoundedCornerShape(26.dp))
        }
        if (frame != null) {
            val glassPaint = remember(motion.method) { AppreciationArtwork.glassPaint(motion.method) }
            Canvas(Modifier.matchParentSize()) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.save()
                    native.scale(size.width / AppreciationArtwork.WIDTH, size.height / AppreciationArtwork.HEIGHT)
                    AppreciationArtwork.drawGlass(native, glassPaint)
                    native.restore()
                }
            }
        }
        val qrEdge = if (hasShell) units * pane.width() * AppreciationArtwork.QR_FRACTION
            else minOf(width * .65f, height * .60f)
        val pitchPixels = with(LocalDensity.current) { (qrEdge * AppreciationMotion.PITCH_FRACTION).toPx() }.coerceAtLeast(1f)
        val drag = rememberDraggableState { delta -> motion.drag(-delta / pitchPixels) }
        Box(
            imageSpace.clip(RoundedCornerShape(12.dp)).testTag("appreciation_wallpapers")
                .draggable(drag, Orientation.Horizontal, enabled = motion.canDrag,
                    onDragStarted = { motion.startDrag() }, onDragStopped = { velocity -> motion.stopDrag(-velocity / pitchPixels) })
                .then(if (motion.scanReady) Modifier.clickable(role = Role.Button,
                    onClickLabel = stringResource(R.string.appreciation_open_hint), onClick = motion::open)
                else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            for (method in AppreciationMethod.entries) {
                val current = method == motion.method
                if (current || !motion.scanReady) {
                    val label = stringResource(method.nameRes)
                    Box(
                        Modifier.size(qrEdge)
                            .graphicsLayer {
                                val displacement = method.ordinal - motion.position
                                val gallery = ((1f - motion.zoom) / (1f - AppreciationMotion.PREVIEW_ZOOM)).coerceIn(0f, 1f)
                                val scale = motion.zoom - gallery * abs(displacement).coerceAtMost(1f) * .035f
                                translationX = displacement * pitchPixels
                                scaleX = scale
                                scaleY = scale
                                alpha = if (current) 1f else (gallery * 1.65f).coerceAtMost(1f)
                            }
                            .clip(RoundedCornerShape(percent = 7))
                            .then(if (motion.canDrag) Modifier.testTag("appreciation_candidate_${method.name.lowercase()}")
                                .clickable(role = Role.Button, onClick = { motion.choose(method) })
                            else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (current) {
                            val bitmap = ImageBitmap.imageResource(method.code)
                            Image(BitmapPainter(bitmap, filterQuality = FilterQuality.None),
                                contentDescription = stringResource(R.string.appreciation_qr_label, label),
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        } else {
                            Column(Modifier.fillMaxSize()
                                .background(Brush.linearGradient(listOf(Color(method.glow), Color(method.accent), Color(method.edge)))),
                                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(34.dp).background(Color.White.copy(alpha = .16f), RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Text(label.take(1), fontSize = 19.sp, color = Color.White,
                                        modifier = Modifier.clearAndSetSemantics {})
                                }
                                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                                    textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        frame?.let {
            val bitmap = remember(it) { it.asImageBitmap() }
            Image(bitmap, null, Modifier.matchParentSize().testTag("appreciation_official_frame"),
                contentScale = ContentScale.FillBounds)
        }
    }
}
