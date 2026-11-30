package top.zainzh.rearscreen.platform.mods

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.zainzh.rearscreen.AppCard
import top.zainzh.rearscreen.AppActionPair
import top.zainzh.rearscreen.AppDialogDecisionContent
import top.zainzh.rearscreen.AppDivider
import top.zainzh.rearscreen.AppNavigationChevron
import top.zainzh.rearscreen.AiRearModWallpaperRecovery
import top.zainzh.rearscreen.AiRearWallpaperBinding
import top.zainzh.rearscreen.AiRearWallpaperEditorActivity
import top.zainzh.rearscreen.AiRearWallpaperInstallations
import top.zainzh.rearscreen.AppRow
import top.zainzh.rearscreen.AppSettingsReveal
import top.zainzh.rearscreen.AppToggle
import top.zainzh.rearscreen.AppPalette
import top.zainzh.rearscreen.ModWallpaperThemeKind
import top.zainzh.rearscreen.AppPageContent
import top.zainzh.rearscreen.AppPageHeader
import top.zainzh.rearscreen.AppRouteMotion
import top.zainzh.rearscreen.AppSection
import top.zainzh.rearscreen.AppStandaloneRoutes
import top.zainzh.rearscreen.MOD_DETAIL_ROUTE
import top.zainzh.rearscreen.MOD_MANAGEMENT_ROUTE
import top.zainzh.rearscreen.NavigationRoutePair
import top.zainzh.rearscreen.RouteRowOrigin
import top.zainzh.rearscreen.RouteRowSwitch
import top.zainzh.rearscreen.isMovingDetailModSwitch
import top.zainzh.rearscreen.isMovingListModSwitch
import top.zainzh.rearscreen.relocatingDetailModSwitch
import top.zainzh.rearscreen.relocatingDetailTitle
import top.zainzh.rearscreen.titleBoundsInWindow
import top.zainzh.rearscreen.isModDetailFromList
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.SettingGuideDecision
import top.zainzh.rearscreen.SettingGuideSheet
import top.zainzh.rearscreen.SettingGuideToggle
import top.zainzh.rearscreen.SettingRecovery
import top.zainzh.rearscreen.SettingRecoveryLine
import top.zainzh.rearscreen.listState
import top.zainzh.rearscreen.miuixContent
import top.zainzh.rearscreen.saveList
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** Retain only explicitly granted optional capabilities with an unchanged declaration. */
internal fun retainedOptionalGrants(old: InstalledMod?, candidate: VerifiedModPackage): Set<String> {
    if (old == null || old.authorFingerprint != candidate.authorFingerprint) return emptySet()
    return candidate.optionalCapabilities
        .filter { it in old.optionalCapabilities && it.name in old.grantedCapabilities }
        .mapTo(mutableSetOf()) { it.name }
}

/** Retained for callers that need a standalone Mod management window. */
class ModSettingsActivity : ComponentActivity() {
    private lateinit var page: ModSettingsPage
    private lateinit var motion: AppRouteMotion
    private var route by mutableIntStateOf(MOD_MANAGEMENT_ROUTE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState?.getBoolean("standalone_mod_detail") == true) route = MOD_DETAIL_ROUTE
        page = ModSettingsPage(this, savedInstanceState, intent.getStringExtra(EXTRA_FOCUS_MOD),
            navigateBack = ::finish, openDetail = { navigate(MOD_DETAIL_ROUTE) })
        motion = AppRouteMotion(this, route, page::detailRowOrigin) { if (it == MOD_DETAIL_ROUTE) MOD_MANAGEMENT_ROUTE else null }
        page.setInventoryVisible(true)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                if (route == MOD_DETAIL_ROUTE && page.canPreviewBack)
                    motion.startBackPreview(route, MOD_MANAGEMENT_ROUTE, backEvent.progress)
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                motion.updateBackPreview(backEvent.progress, android.os.SystemClock.uptimeMillis())
            }

            override fun handleOnBackCancelled() = motion.cancelBackPreview(route)

            override fun handleOnBackPressed() {
                if (page.consumeBack()) motion.cancelBackPreview(route)
                else if (route == MOD_DETAIL_ROUTE) navigate(MOD_MANAGEMENT_ROUTE)
                else finish()
            }
        })
        miuixContent {
            AppStandaloneRoutes(MOD_MANAGEMENT_ROUTE, route, motion) { current, active ->
                if (current == MOD_DETAIL_ROUTE) page.Detail(active) { navigate(MOD_MANAGEMENT_ROUTE) }
                else page.Content(active)
            }
        }
    }

    private fun navigate(target: Int) {
        val previous = route
        if (target == previous) return
        route = target
        motion.showPage(previous, target)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        page.save(outState)
        outState.putBoolean("standalone_mod_detail", route == MOD_DETAIL_ROUTE)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        page.close()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_FOCUS_MOD = "focus_mod"
        internal fun open(context: Context, modId: String? = null) =
            Intent(context, ModSettingsActivity::class.java).putExtra(EXTRA_FOCUS_MOD, modId)
    }
}

/** The list and signed-package flow are the same in either host. */
internal class ModSettingsPage(
    private val activity: ComponentActivity,
    savedState: Bundle?,
    initialFocus: String?,
    private val navigateBack: () -> Unit,
    private val openDetail: () -> Unit,
    private val communityCatalog: ModCommunityCatalog = ModCommunityCatalog(activity),
    private val canConfigureWallpaper: () -> Boolean = { AiRearWallpaperEditorActivity.supportsThemes() },
    private val openConfig: (String, ModConfigTarget) -> Unit = { modId, target ->
        activity.startActivity(Intent(activity, ModConfigActivity::class.java).putExtra("mod_id", modId)
            .putExtra("mod_full_tool", target == ModConfigTarget.TOOL))
    },
    private val openPreview: (String) -> Unit = {
        activity.startActivity(Intent(activity, ModPreviewActivity::class.java).putExtra("mod_id", it))
    },
    private val openWallpaper: (String) -> Unit = {
        activity.startActivity(AiRearWallpaperEditorActivity.open(activity, it))
    },
) : ContextWrapper(activity) {
    private data class RecoveryGuide(
        val title: String, val reason: String, val actionLabel: String, val action: () -> Unit,
        val isSwitch: Boolean = false,
    )

    private var recoveryGuide by mutableStateOf<RecoveryGuide?>(null)
    private var mods by mutableStateOf<List<InstalledMod>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var inventoryRefreshing by mutableStateOf(false)
    private val inventoryMutex = Mutex()
    private var inventoryJob: Job? = null
    private var inventoryGeneration = 0
    private var communityMods by mutableStateOf<List<CommunityMod>?>(null)
    private var communityReload by mutableIntStateOf(0)
    private var communityListError by mutableStateOf(false)
    private var communityDownloadError by mutableStateOf<String?>(null)
    private var communitySelected by mutableStateOf(savedState?.getBoolean("mod_community_selected") == true)
    private var communityDownloading by mutableStateOf<String?>(null)
    private var communityDownload: Job? = null
    private val communityList = savedState.listState("mod_community_list")
    private var pending by mutableStateOf<VerifiedModPackage?>(null)
    private var working by mutableStateOf(false)
    private var installing by mutableStateOf(false)
    private var installError by mutableStateOf("")
    private data class ModFeedback(val modId: String, val message: String, val failed: Boolean = false)
    private data class SceneFeedback(val message: String, val failed: Boolean = false, val retry: Boolean = false, val brief: Boolean = false)
    private var listReadFailed by mutableStateOf(false)
    private var importError by mutableStateOf<String?>(null)
    private var rowFeedback by mutableStateOf<ModFeedback?>(null)
    private var detailFeedback by mutableStateOf<ModFeedback?>(null)
    private var sceneFeedback by mutableStateOf<SceneFeedback?>(null)
    private var visibleDetailId: String? = null
    private var sceneRequest = 0
    private var zipDetailId: String? = savedState?.getString("mod_zip_detail")
    private var reviewFromZip = false
    private var pendingUninstall by mutableStateOf<InstalledMod?>(null)
    private var focusMod by mutableStateOf(savedState?.getString("focus_mod") ?: initialFocus.takeIf { savedState == null })
    private var wallpaperWorks by mutableStateOf(emptyMap<String, List<String>>())
    private var closed = false
    private val list = savedState.listState("mod_list")
    private val detail = savedState.listState("mod_detail")
    private var detailId by mutableStateOf(savedState?.getString("detail_id"))
    private var detailIdentityClipped by mutableStateOf(savedState?.getBoolean("detail_identity_clipped") == true)
    private var detailTitleClipped by mutableStateOf(savedState?.getBoolean("detail_title_clipped") == true)
    private class ModRowLayout {
        var row: LayoutCoordinates? = null
        var title: LayoutCoordinates? = null
        var enableSwitch: LayoutCoordinates? = null
        var summaryClipped = false
        var metadataClipped = false
    }
    private val sourceRows = mutableMapOf<Pair<Int, String>, ModRowLayout>()

    fun detailRowOrigin(pair: NavigationRoutePair): RouteRowOrigin? {
        if (!pair.isModDetailFromList()) return null
        val id = detailId ?: return null
        val mod = mods.firstOrNull { it.id == id } ?: return null
        val layout = sourceRows[pair.parentRoute to id]
        val visibleBounds = layout?.row?.takeIf { it.isAttached }?.boundsInWindow()?.takeUnless { it.isEmpty }
        val titleBounds = layout?.title?.takeIf { it.isAttached }?.titleBoundsInWindow()
            ?.takeIf { !it.isEmpty && visibleBounds?.contains(it.center) == true }
        val switch = layout?.enableSwitch?.takeIf { it.isAttached }?.let { coordinates ->
            val full = coordinates.titleBoundsInWindow()
            val visible = coordinates.boundsInWindow()
            full.takeIf { !it.isEmpty && visible.width >= it.width - .5f && visible.height >= it.height - .5f }
        }?.let { RouteRowSwitch(it, mod.enabled, enabled = !working && !inventoryRefreshing) }
        return RouteRowOrigin(id, visibleBounds, mod.name, titleBounds, titleMaxLines = 2, enableSwitch = switch)
    }

    fun selectDetail(id: String, identityClipped: Boolean? = null) {
        if (identityClipped != null || detailId != id) detailIdentityClipped = identityClipped == true
        if (detailId == id) return
        detailId = id
        detailTitleClipped = false
        detail.requestScrollToItem(0)
    }
    private val scope get() = activity.lifecycleScope
    private val picker = activity.activityResultRegistry.register(
        "mod_management_zip", ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val origin = zipDetailId
        zipDetailId = null
        if (uri != null) inspectArchive(uri, origin)
    }
    private var inventoryVisible = false
    private val visibility = object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) = reload()
    }

    /** Navigation owns visibility for the whole inventory, not for each composable screen. */
    fun setInventoryVisible(visible: Boolean) {
        if (closed || inventoryVisible == visible) return
        inventoryVisible = visible
        if (visible) activity.lifecycle.addObserver(visibility)
        else activity.lifecycle.removeObserver(visibility)
    }

    fun focus(modId: String) {
        focusMod = modId
    }

    fun save(state: Bundle) {
        state.saveList("mod_list", list)
        state.saveList("mod_detail", detail)
        state.saveList("mod_community_list", communityList)
        state.putString("detail_id", detailId)
        state.putBoolean("detail_identity_clipped", detailIdentityClipped)
        state.putBoolean("detail_title_clipped", detailTitleClipped)
        state.putString("focus_mod", focusMod)
        state.putBoolean("mod_community_selected", communitySelected)
        state.putString("mod_zip_detail", zipDetailId)
    }

    fun close() {
        closed = true
        communityDownload?.cancel()
        inventoryJob?.cancel()
        picker.unregister()
        activity.lifecycle.removeObserver(visibility)
    }

    val canPreviewBack get() = !installing && pending == null && pendingUninstall == null && recoveryGuide == null

    fun consumeBack(): Boolean = when {
        installing -> true
        recoveryGuide != null -> { recoveryGuide = null; true }
        pending != null -> { dismissInstall(); true }
        pendingUninstall != null -> { pendingUninstall = null; true }
        else -> false
    }

    fun back() {
        if (!consumeBack()) navigateBack()
    }

    @Composable
    fun Content(active: Boolean) {
        RevealInstalledMod(active, list)
        val title = getString(R.string.mod_management_title)
        AppPageContent(title, ::back, "mod_settings_back", scrollState = list,
            headerContent = { header ->
                Column(header.fillMaxWidth()) {
                    AppPageHeader(title, ::back, "mod_settings_back", action = { ImportAction(active) })
                    ImportError()
                }
            }) { modifier, inset ->
            ModList(modifier, list, PaddingValues(20.dp, inset + 12.dp, 20.dp, 24.dp),
                listTag = "mod_management_scroll")
        }
        Decisions(active)
    }

    @Composable
    fun TabContent(
        modifier: Modifier, state: LazyListState, tailPadding: Dp, active: Boolean, heading: @Composable () -> Unit,
    ) {
        RevealInstalledMod(active && !communitySelected, state)
        Column(modifier) {
            val shortWindow = LocalConfiguration.current.screenHeightDp < 420
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = if (shortWindow) 8.dp else 22.dp, bottom = 6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { heading() }
                    ImportAction(active)
                }
                ModTabs(active)
                ImportError()
            }
            val padding = PaddingValues(20.dp, 4.dp, 20.dp, tailPadding)
            if (communitySelected) CommunityList(Modifier.weight(1f), padding, active)
            else ModList(Modifier.weight(1f), state, padding, listTag = "modules_tab", parentRoute = 2)
        }
        Decisions(active)
    }

    @Composable
    private fun RevealInstalledMod(active: Boolean, state: LazyListState) {
        LaunchedEffect(active, focusMod, loaded, mods) {
            if (!active || !loaded) return@LaunchedEffect
            val id = focusMod ?: return@LaunchedEffect
            val index = mods.indexOfFirst { it.id == id }
            if (index >= 0) state.scrollToItem(index + (if (listReadFailed) 1 else 0))
            focusMod = null
        }
    }

    @Composable
    private fun ModTabs(active: Boolean) {
        val installedLabel = getString(R.string.mod_tab_installed)
        val communityLabel = getString(R.string.mod_tab_community)
        val labels = listOf(installedLabel, communityLabel)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labelStyle = MiuixTheme.textStyles.main.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        val labelWidths = remember(labels, measurer, density, labelStyle) {
            labels.map { label ->
                with(density) { measurer.measure(AnnotatedString(label), style = labelStyle, softWrap = false).size.width.toDp() }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val equal = maxWidth / 2 >= (labelWidths.maxOrNull() ?: 0.dp) + 32.dp
            val horizontalPadding = if (equal) 14.dp else 6.dp
            // Reserve the 2dp selection inset on each side and a small rounding allowance.
            val requiredWidths = labelWidths.map { it + horizontalPadding * 2 + 8.dp }
            val totalWidth = requiredWidths.sumOf { it.value.toDouble() }.toFloat()
            var actualLabelOverflow by remember(labels, maxWidth, density, labelStyle) { mutableStateOf(false) }
            val stack = (!equal && totalWidth > maxWidth.value) || actualLabelOverflow
            val surface = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(AppPalette.secondary().copy(alpha = .10f))
                .selectableGroup().testTag("mod_tabs")
            val tab: @Composable (Int, Modifier) -> Unit = { index, tabModifier ->
                val community = index == 1
                val selected = communitySelected == community
                val weight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                Box(tabModifier.padding(2.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (selected) AppPalette.navigationSurface() else Color.Transparent)
                    .selectable(selected, enabled = active && !working, role = Role.Tab) { communitySelected = community }
                    .testTag(if (community) "mod_community_entry" else "mod_installed_tab")
                    .padding(horizontal = horizontalPadding, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(labels[index], style = labelStyle.copy(fontWeight = weight), fontSize = 14.sp,
                        fontWeight = weight, color = if (selected) AppPalette.accent() else AppPalette.secondary(),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            if (stack) {
                Column(surface) { labels.indices.forEach { tab(it, Modifier.fillMaxWidth()) } }
            } else {
                Row(surface) {
                    labels.indices.forEach { index ->
                        tab(index, Modifier.weight(if (equal) 1f else requiredWidths[index].value / totalWidth))
                    }
                }
            }
        }
    }

    @Composable
    private fun ImportAction(active: Boolean) {
        IconButton(onClick = ::importZip, modifier = Modifier.size(48.dp).testTag("mod_import_zip"),
            enabled = active && canChoosePackage, backgroundColor = Color.Transparent, minWidth = 48.dp, minHeight = 48.dp) {
            Icon(painterResource(R.drawable.ic_mod_import), getString(R.string.mod_import_zip), Modifier.size(24.dp),
                if (canChoosePackage) AppPalette.text() else AppPalette.secondary())
        }
    }

    @Composable
    private fun CommunityList(modifier: Modifier, padding: PaddingValues, active: Boolean) {
        LaunchedEffect(active, communityReload) {
            if (!active) return@LaunchedEffect
            communityListError = false
            communityDownloadError = null
            try {
                communityMods = withContext(Dispatchers.IO) { communityCatalog.list() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                communityListError = true
            }
        }
        DisposableEffect(active) {
            onDispose {
                if (active) {
                    communityDownload?.cancel()
                    communityDownload = null
                    communityDownloading = null
                }
            }
        }
        val entries = communityMods
        val installedById = remember(mods) { mods.associateBy { it.id } }
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val stackStatus = maxWidth - 40.dp < 300.dp * LocalDensity.current.fontScale
            LazyColumn(Modifier.fillMaxSize().testTag("mod_community_list"), state = communityList, contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (communityListError) item("error") {
                    SettingRecoveryLine(SettingRecovery(getString(R.string.community_list_error),
                        getString(R.string.community_retry), Runnable { communityReload++ }), interactive = active)
                } else if (entries == null) item("loading") {
                    Text(getString(R.string.community_loading), color = AppPalette.secondary(),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                } else if (entries.isEmpty()) item("empty") {
                    Text(getString(R.string.community_empty), color = AppPalette.secondary())
                }
                items(if (communityListError) emptyList() else entries.orEmpty(), key = { it.id }) { entry ->
                    val status = entry.availability(installedById[entry.id])
                    val actionable = status == CommunityAvailability.INSTALL || status == CommunityAvailability.UPDATE
                    val label = if (communityDownloading == entry.id) R.string.community_downloading else when (status) {
                        CommunityAvailability.INSTALL -> R.string.community_install
                        CommunityAvailability.UPDATE -> R.string.community_update
                        CommunityAvailability.INSTALLED -> R.string.community_installed
                        CommunityAvailability.INCOMPATIBLE -> R.string.community_incompatible
                        CommunityAvailability.OTHER_AUTHOR -> R.string.community_other_author
                    }
                    val identity = getString(R.string.mod_review_install_identity, entry.author, entry.version)
                    AppCard {
                        AppRow(entry.name, entry.summary, Modifier.testTag("mod_community_${entry.id}"),
                            enabled = !actionable || (active && canChoosePackage),
                            action = if (actionable) ({ downloadCommunityMod(entry) }) else null,
                            metadata = identity, trailingBelow = stackStatus,
                            trailing = {
                                Text(getString(label), Modifier.testTag("mod_community_status_${entry.id}"),
                                    fontSize = 13.sp, color = if (actionable && communityDownloading == null && !working)
                                        AppPalette.accent() else AppPalette.secondary())
                            })
                        if (communityDownloadError == entry.id) {
                            FeedbackLine(getString(R.string.community_download_error),
                                Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
                                    .testTag("mod_community_download_error"), failed = true)
                        }
                    }
                }
                item("submit") {
                    TextButton(getString(R.string.community_submit), ::openCommunitySubmission,
                        Modifier.testTag("mod_community_submit"), enabled = active, minHeight = 48.dp)
                }
            }
        }
    }

    private val canChoosePackage get() = !working && !inventoryRefreshing && pending == null && communityDownloading == null

    private fun openCommunitySubmission() {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ModCommunityCatalog.SUBMIT_URL)))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(activity, getString(R.string.community_no_browser), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadCommunityMod(entry: CommunityMod) {
        if (!canChoosePackage) return
        communityDownloadError = null
        communityDownloading = entry.id
        communityDownload = scope.launch {
            try {
                val (bytes, candidate) = withContext(Dispatchers.IO) { communityCatalog.review(entry) }
                stageReview(bytes, candidate)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                communityDownloadError = entry.id
            } finally {
                if (communityDownload === coroutineContext[Job]) {
                    communityDownload = null
                    communityDownloading = null
                }
            }
        }
    }

    private fun importZip() {
        if (!canChoosePackage) return
        zipDetailId = visibleDetailId
        picker.launch(arrayOf("application/zip", "application/octet-stream"))
    }

    @Composable
    private fun ModList(
        modifier: Modifier, state: LazyListState, padding: PaddingValues, listTag: String,
        parentRoute: Int = MOD_MANAGEMENT_ROUTE,
    ) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val stackSwitch = maxWidth - 40.dp < 300.dp * LocalDensity.current.fontScale
            if (!loaded) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item("inventory_status") {
                        if (listReadFailed) SettingRecoveryLine(SettingRecovery(getString(R.string.mod_list_unavailable),
                            getString(R.string.community_retry), Runnable(::reload)))
                        else Text(getString(R.string.mod_list_loading), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            fontSize = 14.sp, color = AppPalette.secondary())
                    }
                }
                return@BoxWithConstraints
            }
            LazyColumn(Modifier.fillMaxSize().testTag(listTag), state = state, contentPadding = padding) {
                if (listReadFailed) item("list_error") {
                    SettingRecoveryLine(SettingRecovery(getString(R.string.mod_list_unavailable),
                        getString(R.string.community_retry), Runnable(::reload)), Modifier.padding(bottom = 8.dp))
                }
                if (mods.isEmpty()) item("empty") {
                    Text(getString(R.string.mod_list_empty), Modifier.padding(start = 4.dp, top = 12.dp),
                        fontSize = 14.sp, color = AppPalette.secondary())
                }
                items(mods, key = { it.id }) { mod ->
                    val sourceKey = parentRoute to mod.id
                    val layout = remember(sourceKey) { ModRowLayout() }
                    DisposableEffect(layout) {
                        sourceRows[sourceKey] = layout
                        onDispose { sourceRows.remove(sourceKey, layout) }
                    }
                    Column(Modifier.testTag("mod_row_${mod.id}").onGloballyPositioned { layout.row = it }) {
                        val location = Modifier.testTag("mod_enabled_${mod.id}")
                        val titleRow: @Composable (Modifier) -> Unit = { rowModifier ->
                            val combinedIdentity = getString(R.string.mod_review_install_identity, mod.authorName, mod.version)
                            AppRow(mod.name, if (stackSwitch) mod.authorName else combinedIdentity,
                                modifier = rowModifier.testTag("mod_detail_entry_${mod.id}"),
                                titleModifier = Modifier.onGloballyPositioned { layout.title = it },
                                titleMaxLines = 2, summaryMaxLines = if (stackSwitch) 1 else 2,
                                onSummaryTextLayout = { layout.summaryClipped = it.isLineEllipsized(it.lineCount - 1) },
                                metadata = mod.version.takeIf { stackSwitch }, metadataMaxLines = 1,
                                onMetadataTextLayout = { layout.metadataClipped = it.isLineEllipsized(it.lineCount - 1) },
                                action = {
                                    selectDetail(mod.id, layout.summaryClipped || stackSwitch && layout.metadataClipped)
                                    openDetail()
                                })
                        }
                        val switchMoving = isMovingListModSwitch(mod.id)
                        val switch: @Composable (Modifier) -> Unit = { position ->
                            ModEnableSwitch(mod, position,
                                enabled = !working && !inventoryRefreshing,
                                showLabel = stackSwitch, inFlight = switchMoving,
                                switchModifier = Modifier.onGloballyPositioned { layout.enableSwitch = it }
                                    .drawWithContent { if (!switchMoving) drawContent() },
                            ) { changeEnabled(mod, it) }
                        }
                        if (stackSwitch) {
                            titleRow(Modifier.fillMaxWidth())
                            switch(location.align(Alignment.End).padding(end = 4.dp))
                        } else {
                            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                titleRow(Modifier.weight(1f))
                                switch(location)
                            }
                        }
                        InstalledRecovery(mod)
                        rowFeedback?.takeIf { it.modId == mod.id }?.let {
                            FeedbackLine(it.message, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp), it.failed)
                        }
                        if (mod.id != mods.last().id) AppDivider()
                    }
                }
            }
        }
    }

    @Composable
    private fun ModEnableSwitch(mod: InstalledMod, modifier: Modifier, enabled: Boolean,
        showLabel: Boolean = false, inFlight: Boolean = false, switchModifier: Modifier = Modifier,
        onChange: (Boolean) -> Unit) {
        val interactive = enabled && !inFlight
        val description = getString(R.string.mod_list_enable, mod.name)
        Box(modifier.sizeIn(minWidth = 56.dp, minHeight = 48.dp)
            .toggleable(mod.enabled, enabled = interactive, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showLabel) Text(getString(R.string.mod_list_enabled_label),
                    Modifier.drawWithContent { if (!inFlight) drawContent() }.clearAndSetSemantics { },
                    fontSize = 13.sp, color = AppPalette.secondary())
                // The outer toggle blocks input in flight. Keep the hidden native switch from
                // animating toward the disabled palette just before the overlay hands off to it.
                Switch(mod.enabled, onCheckedChange = null, enabled = enabled,
                    modifier = switchModifier.clearAndSetSemantics { })
            }
        }
    }

    @Composable
    private fun InstalledRecovery(mod: InstalledMod) {
        val blocked = enableBlock(mod)
        val sceneGrant = mod.optionalCapabilities.firstOrNull { it.name == "rear.scene" }
        when {
            blocked != null -> ModRecovery(blocked, getString(R.string.setting_mod_import_update)) {
                guideModReview(mod, blocked)
            }
            mod.enabled && sceneGrant != null && sceneGrant.name !in mod.grantedCapabilities ->
                ModRecovery(getString(R.string.mod_list_scene_missing), getString(R.string.mod_list_scene_grant)) {
                    guideSceneGrant(mod, sceneGrant)
                }
        }
    }

    @Composable
    private fun ImportError() {
        importError?.let {
            FeedbackLine(it, Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp), failed = true)
        }
    }

    @Composable
    private fun FeedbackLine(message: String, modifier: Modifier, failed: Boolean = false) {
        Text(message, modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 13.sp,
            color = if (failed) AppPalette.destructive() else AppPalette.secondary())
    }

    @Composable
    fun Detail(active: Boolean, back: () -> Unit) {
        val mod = mods.firstOrNull { it.id == detailId }
        val id = detailId
        val panelResult = if (mod?.hasPanelContract == true) loadPanel(mod) else null
        val panel = panelResult?.getOrNull()
        DisposableEffect(active, id) {
            if (active) visibleDetailId = id
            onDispose {
                if (active && visibleDetailId == id) {
                    visibleDetailId = null
                    detailFeedback = null
                    sceneFeedback = null
                    sceneRequest++
                }
            }
        }
        val sceneNotice = sceneFeedback
        LaunchedEffect(active, sceneNotice) {
            if (active && sceneNotice?.brief == true) {
                delay(3_000)
                sceneFeedback = null
            }
        }
        LaunchedEffect(active, loaded && !listReadFailed, mod, working) {
            if (active && loaded && !listReadFailed && mod == null && !working) back()
        }
        val title = mod?.name ?: getString(R.string.mod_detail_title)
        // Dynamic third-party titles must leave a usable scrolling viewport, even with large system fonts.
        val configuration = LocalConfiguration.current
        val titleMaxLines = if (configuration.screenHeightDp < 420) 1 else 2
        AppPageContent(title, back, "mod_detail_back", scrollState = detail, headerContent = { header ->
            AppPageHeader(title, back, "mod_detail_back", header,
                titleModifier = Modifier.relocatingDetailTitle(titleMaxLines),
                titleMaxLines = titleMaxLines,
                onTitleTextLayout = { if (mod != null) detailTitleClipped = it.hasVisualOverflow },
                action = {
                    if (mod != null) ModEnableSwitch(mod, Modifier.testTag("mod_detail_enabled"),
                        enabled = active && !working && !inventoryRefreshing,
                        inFlight = isMovingDetailModSwitch(),
                        switchModifier = Modifier.relocatingDetailModSwitch(),
                    ) { changeEnabled(mod, it, fromDetail = true) }
                })
        }) { modifier, inset ->
            // Don't let a temporary loading item clamp a restored LazyListState to index zero.
            if (!loaded) {
                LazyColumn(modifier, contentPadding = PaddingValues(20.dp, inset + 12.dp, 20.dp, 24.dp)) {
                    item("inventory_status") {
                        if (listReadFailed) SettingRecoveryLine(SettingRecovery(getString(R.string.mod_list_unavailable),
                            getString(R.string.community_retry), Runnable(::reload)))
                        else Text(getString(R.string.mod_list_loading), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            fontSize = 14.sp, color = AppPalette.secondary())
                    }
                }
                return@AppPageContent
            }
            LazyColumn(modifier.testTag("mod_detail_scroll"), state = detail,
                contentPadding = PaddingValues(20.dp, inset + 12.dp, 20.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mod != null) {
                    if (detailTitleClipped) item("full_name") {
                        Text(mod.name, Modifier.padding(horizontal = 4.dp).testTag("mod_detail_full_name"),
                            fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppPalette.text())
                    }
                    enableBlock(mod)?.let { reason ->
                        item("enable_recovery") {
                            SettingRecoveryLine(SettingRecovery(reason, getString(R.string.setting_mod_import_update), Runnable(::importZip)),
                                Modifier.padding(horizontal = 4.dp), interactive = active && !working && !inventoryRefreshing)
                        }
                    }
                    detailFeedback?.takeIf { active && it.modId == mod.id }?.let { feedback ->
                        item("detail_feedback") {
                            FeedbackLine(feedback.message, Modifier.padding(horizontal = 4.dp), feedback.failed)
                        }
                    }
                    if (panel != null) item("panel_summary") {
                        Text(panel.summary, Modifier.padding(horizontal = 4.dp).testTag("mod_panel_summary"),
                            fontSize = 14.sp, color = AppPalette.secondary())
                    } else if (mod.hasPanelContract) item("panel_status") {
                        if (panelResult?.isFailure == true) {
                            SettingRecoveryLine(SettingRecovery(getString(R.string.mod_scene_package_unverified),
                                getString(R.string.community_retry), Runnable { reloadPanel() }))
                        }
                    }
                    val hasLaunchAction = mod.declaresRearScene() || (mod.wallpaperTheme != null && canConfigureWallpaper())
                    if (hasLaunchAction) item("launch") { ModLaunchActions(mod, active) }
                    if (panel?.useScene != null && mod.enabled) item("panel_use") {
                        StructuredUsePanel(mod, active, highlightFirstAction = !hasLaunchAction)
                    }
                    item("actions") { ModWorkspace(mod, panel, active) }
                    if (!mod.hasPanelContract || mod.requiredCapabilities.isNotEmpty() || mod.optionalCapabilities.isNotEmpty()) {
                        item("capabilities") { ModPermissions(mod, active) }
                    }
                    if (detailIdentityClipped || detailTitleClipped) item("identity") {
                        Text(getString(R.string.mod_review_install_identity, mod.authorName, mod.version),
                            Modifier.padding(horizontal = 4.dp).testTag("mod_detail_identity"),
                            fontSize = 13.sp, color = AppPalette.secondary())
                    }
                    item("uninstall") {
                        val destructive = AppPalette.destructive()
                        TextButton(
                            getString(R.string.mod_detail_uninstall), { pendingUninstall = mod },
                            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("mod_uninstall"),
                            enabled = active && !working,
                            minHeight = 48.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.textButtonColors().copy(
                                color = destructive.copy(alpha = .10f), textColor = destructive,
                            ),
                        )
                    }
                } else if (listReadFailed) item("error") {
                    SettingRecoveryLine(SettingRecovery(getString(R.string.mod_list_unavailable),
                        getString(R.string.community_retry), Runnable(::reload)))
                }
            }
        }
        Decisions(active)
    }

    private var panelReload by mutableIntStateOf(0)

    private fun reloadPanel() { panelReload++ }

    @Composable
    private fun loadPanel(mod: InstalledMod): Result<ModPanelContract>? =
        key(mod.id, mod.archiveName, panelReload) {
            val result by produceState<Result<ModPanelContract>?>(null) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        requireNotNull(ModPackageStore.find(this@ModSettingsPage, mod.id)
                            ?.takeIf { it.authorFingerprint == mod.authorFingerprint && it.versionCode == mod.versionCode }
                            ?.panel)
                    }
                }
            }
            result
        }

    @Composable
    private fun StructuredUsePanel(mod: InstalledMod, active: Boolean, highlightFirstAction: Boolean) {
        // The inline surface and the settings page share the broker, not their lifetimes or drafts.
        val keys = arrayOf(mod.id, mod.archiveName, mod.grantedCapabilities)
        var usePage by remember(*keys) { mutableStateOf<ModConfigPage?>(null) }
        DisposableEffect(*keys) {
            val page = ModConfigPage(activity, mod.id, null, ModConfigTarget.USE) {}
            usePage = page
            onDispose { page.close() }
        }
        val page = usePage
        SideEffect { page?.setRouteActive(active) }
        Column(Modifier.fillMaxWidth().testTag("mod_panel_use")) { page?.Content(highlightFirstAction) }
    }

    private fun InstalledMod.declaresRearScene(): Boolean =
        (requiredCapabilities + optionalCapabilities).any { it.name == "rear.scene" }

    @Composable
    private fun ModLaunchActions(mod: InstalledMod, active: Boolean) {
        val interactive = active && !working && !inventoryRefreshing
        val isTheme = mod.wallpaperTheme != null && canConfigureWallpaper()
        val optionalScene = mod.optionalCapabilities.firstOrNull { it.name == "rear.scene" }
        AppCard {
            if (isTheme) {
                val needsEnable = mod.wallpaperTheme == ModWallpaperThemeKind.DRAWN_CONTROLS && !mod.enabled
                val label = getString(if (needsEnable) R.string.ai_rear_enable_configure_theme else R.string.ai_rear_configure_theme)
                TextButton(label, {
                    if (needsEnable) requireEnabled(mod) { openWallpaper(mod.id) }
                    else openWallpaper(mod.id)
                }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("mod_wallpaper_${mod.id}"),
                    enabled = interactive, minHeight = 48.dp, colors = ButtonDefaults.textButtonColorsPrimary())
                wallpaperWorks[mod.id]?.takeIf { it.isNotEmpty() }?.let { works ->
                    Text(works.joinToString(" · "), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        fontSize = 13.sp, color = AppPalette.secondary())
                }
            }
            if (mod.declaresRearScene()) {
                val sceneAllowed = "rear.scene" in mod.grantedCapabilities
                val ready = sceneAllowed && mod.enabled
                val showRear = { openRear(mod.id) }
                val recover = {
                    when {
                        sceneAllowed -> requireEnabled(mod, showRear)
                        optionalScene != null -> guideSceneGrant(mod, optionalScene)
                        else -> guideModReview(mod, getString(R.string.setting_mod_required_capability))
                    }
                }
                val label = getString(if (!sceneAllowed && optionalScene != null) R.string.mod_panel_grant_rear
                    else R.string.mod_review_rear)
                TextButton(label, recover,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("mod_show_rear_${mod.id}"),
                    enabled = interactive, minHeight = 48.dp,
                    colors = if (!isTheme) ButtonDefaults.textButtonColorsPrimary()
                        else ButtonDefaults.textButtonColors())
                if (!sceneAllowed && optionalScene != null) {
                    val reason = getString(R.string.setting_mod_scene_missing)
                    if (mod.hasPanelContract) Text(reason, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                        color = AppPalette.secondary(), fontSize = 13.sp)
                    else ModRecovery(reason, capabilityLabel("rear.scene")) { guideSceneGrant(mod, optionalScene) }
                }
                sceneFeedback?.takeIf { visibleDetailId == mod.id }?.let { feedback ->
                    Box(Modifier.testTag("mod_scene_feedback")) {
                        if (feedback.retry) ModRecovery(feedback.message, getString(R.string.community_retry), showRear)
                        else FeedbackLine(feedback.message,
                            Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp), feedback.failed)
                    }
                }
                if (ready) Text(getString(R.string.mod_scene_cover_behavior_note),
                    Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
                    color = AppPalette.secondary(), fontSize = 13.sp)
            }
        }
    }

    @Composable
    private fun ModWorkspace(mod: InstalledMod, panel: ModPanelContract?, active: Boolean) {
        val interactive = active && !working && !inventoryRefreshing
        val hasRear = mod.declaresRearScene()
        val legacy = !mod.hasPanelContract
        val showPreview = legacy || hasRear
        val hasPreferences = legacy || panel?.settingsScene != null
        if (!showPreview && !hasPreferences && panel?.tool == null) {
            if (!mod.enabled && panel != null) Text(getString(R.string.mod_panel_enable_hint),
                Modifier.padding(horizontal = 4.dp), fontSize = 13.sp, color = AppPalette.secondary())
            return
        }
        AppCard {
            if (showPreview) AppRow(getString(if (hasRear) R.string.mod_panel_preview_rear else R.string.mod_preview_title),
                null, Modifier.testTag("mod_preview_${mod.id}"), enabled = interactive, action = { openPreview(mod.id) })
            if (hasPreferences) {
                val title = getString(if (legacy) R.string.mod_panel_open_legacy else R.string.mod_detail_settings)
                AppRow(title, null, Modifier.testTag("mod_config_${mod.id}"), enabled = interactive,
                    action = { requireEnabled(mod) { openConfig(mod.id, ModConfigTarget.SETTINGS) } })
            }
            panel?.tool?.let { title ->
                AppRow(title, null, Modifier.testTag("mod_panel_tool_${mod.id}"), enabled = interactive,
                    action = { requireEnabled(mod) { openConfig(mod.id, ModConfigTarget.TOOL) } })
            }
            if (!mod.enabled && enableBlock(mod) == null) {
                // The original legacy recovery path remains available for installed v1 packages.
                if (legacy) ModRecovery(getString(R.string.setting_mod_required), getString(R.string.setting_mod_enable)) {
                    requireEnabled(mod)
                } else Text(getString(R.string.mod_panel_enable_hint),
                    Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                    color = AppPalette.secondary(), fontSize = 13.sp)
            }
        }
    }

    @Composable
    private fun ModRecovery(reason: String, label: String, action: () -> Unit) {
        SettingRecoveryLine(SettingRecovery(reason, label, Runnable(action)),
            Modifier.padding(start = 18.dp, end = 18.dp, bottom = 4.dp), interactive = !working && !inventoryRefreshing)
    }

    @Composable
    private fun ModPermissions(mod: InstalledMod, active: Boolean) {
        var expanded by rememberSaveable(mod.id) { mutableStateOf(false) }
        val state = getString(if (expanded) R.string.mod_panel_expanded else R.string.mod_panel_collapsed)
        AppCard {
            AppRow(getString(R.string.mod_detail_permissions), null,
                Modifier.testTag("mod_permissions_fold").semantics { stateDescription = state },
                enabled = active, action = { expanded = !expanded },
                trailing = { AppNavigationChevron(Modifier.rotate(if (expanded) -90f else 90f)) })
            AppSettingsReveal(expanded) {
                val optionalNames = mod.optionalCapabilities.map { it.name }.toSet()
                val requiredGrants = (mod.grantedCapabilities - optionalNames).sorted()
                    .joinToString(getString(R.string.mod_review_separator)) { capabilityLabel(it) }
                if (mod.optionalCapabilities.isEmpty() || requiredGrants.isNotEmpty()) {
                    Text(getString(R.string.mod_detail_granted, requiredGrants.ifEmpty { getString(R.string.mod_detail_granted_none) }),
                        Modifier.padding(18.dp), fontSize = 13.sp, color = AppPalette.secondary())
                }
                mod.optionalCapabilities.forEach { capability ->
                    AppDivider()
                    val granted = capability.name in mod.grantedCapabilities
                    val title = capabilityLabel(capability.name)
                    val action = getString(if (granted) R.string.mod_panel_revoke else R.string.mod_panel_grant)
                    val description = getString(R.string.mod_panel_permission_action, action, title)
                    AppRow(title, getString(if (granted) R.string.mod_panel_granted else R.string.mod_panel_not_granted),
                        trailing = {
                            TextButton(action, { changeGrant(mod, capability, !granted) },
                                Modifier.sizeIn(minWidth = 64.dp).testTag("mod_permission_${capability.name}")
                                    .semantics { contentDescription = description },
                                enabled = active && expanded && !working && !inventoryRefreshing,
                                minHeight = 48.dp,
                                colors = ButtonDefaults.textButtonColors().copy(
                                    color = AppPalette.accent().copy(alpha = .10f), textColor = AppPalette.accent()))
                        })
                }
            }
        }
    }

    @Composable
    private fun Decisions(active: Boolean) {
        if (!active) return
        val candidate = pending
        val old = candidate?.let { pkg -> mods.firstOrNull { it.id == pkg.id } }
        val title = candidate?.let {
            getString(if (old == null) R.string.mod_review_install_title else R.string.mod_review_update_title, it.name)
        }
        WindowDialog(show = candidate != null, title = title,
            onDismissRequest = { if (!installing) dismissInstall() }) {
            if (candidate != null) InstallReview(candidate, old)
        }
        val guide = recoveryGuide
        val dismissGuide = { recoveryGuide = null }
        SettingGuideSheet(guide != null, guide?.title.orEmpty(), guide?.reason.orEmpty(), dismissGuide) {
            if (guide != null) {
                val apply = {
                    dismissGuide()
                    guide.action()
                }
                if (guide.isSwitch) {
                    SettingGuideToggle(guide.actionLabel, false) { enabled -> if (enabled) apply() }
                } else SettingGuideDecision(guide.actionLabel, apply, dismissGuide)
            }
        }
        val uninstallTarget = pendingUninstall
        val dismissUninstall = { pendingUninstall = null }
        WindowDialog(show = uninstallTarget != null, title = getString(R.string.mod_detail_uninstall_title), onDismissRequest = dismissUninstall) {
            if (uninstallTarget != null) {
                ModDangerActions(getString(R.string.mod_detail_uninstall_confirm), dismissUninstall,
                    { dismissUninstall(); uninstall(uninstallTarget) }, enabled = !working && !inventoryRefreshing) {
                    Text(getString(R.string.mod_detail_uninstall_message, uninstallTarget.name),
                        color = AppPalette.text())
                    wallpaperWorks[uninstallTarget.id]?.takeIf { it.isNotEmpty() }?.let {
                        Text(getString(R.string.ai_rear_uninstall_work_list, it.joinToString("、")), color = AppPalette.secondary())
                    }
                }
            }
        }
    }

    @Composable
    private fun InstallReview(pkg: VerifiedModPackage, old: InstalledMod?) {
        val retained = remember(pkg, old) { retainedOptionalGrants(old, pkg) }
        var selected by remember(pkg, old) { mutableStateOf(retained) }
        var showDetails by remember(pkg) { mutableStateOf(false) }
        val required = pkg.requiredCapabilities.filter {
            old == null || it !in old.requiredCapabilities || it.name !in old.grantedCapabilities
        }
        val optional = pkg.optionalCapabilities.filterNot { it in old?.optionalCapabilities.orEmpty() }
        val willRevoke = old?.grantedCapabilities.orEmpty() - pkg.requiredCapabilities.map { it.name }.toSet() - selected
        val action = when {
            installing -> R.string.mod_review_busy
            old != null -> R.string.mod_review_update
            else -> R.string.mod_review_confirm_install
        }
        fun changeGrant(name: String, enabled: Boolean) {
            selected = if (enabled) selected + name else selected - name
        }

        AppDialogDecisionContent(
            modifier = Modifier.testTag("mod_install_review"),
            footer = {
                AppActionPair(getString(R.string.mod_review_cancel), ::dismissInstall, getString(action),
                    { install(pkg, selected) }, secondaryModifier = Modifier.testTag("mod_review_cancel"),
                    primaryModifier = Modifier.testTag("mod_review_confirm"), secondaryEnabled = !installing, primaryEnabled = !working)
            },
        ) {
            val identity = if (old == null) R.string.mod_review_install_identity else R.string.mod_review_versions
            Text(getString(identity, old?.version ?: pkg.authorName, pkg.version),
                fontSize = 14.sp, color = AppPalette.secondary())
            if (required.isNotEmpty()) {
                val names = required.joinToString(getString(R.string.mod_review_separator)) { reviewCapabilityLabel(it.name) }
                val label = if (old == null) R.string.mod_review_required else R.string.mod_review_required_changes
                Text(getString(label, names), color = AppPalette.text())
            }
            if (optional.isNotEmpty()) {
                Column {
                    Text(getString(if (old == null) R.string.mod_review_optional else R.string.mod_review_optional_changes),
                        fontSize = 13.sp, color = AppPalette.secondary())
                    optional.forEach { capability ->
                        val name = capability.name
                        val description = when {
                            name in old?.grantedCapabilities.orEmpty() -> getString(R.string.mod_review_grant_changed)
                            name == "rear.scene" -> getString(R.string.mod_review_rear_description)
                            else -> null
                        }
                        AppToggle(reviewCapabilityLabel(name), description, name in selected, enabled = !installing,
                            modifier = Modifier.testTag("mod_review_grant_$name"), compact = true) { changeGrant(name, it) }
                    }
                }
            }
            if (willRevoke.isNotEmpty()) {
                val names = willRevoke.sorted().joinToString(getString(R.string.mod_review_separator), transform = ::reviewCapabilityLabel)
                Text(getString(R.string.mod_review_revoked, names), color = AppPalette.destructive())
            }
            if (installError.isNotBlank()) Text(installError, color = AppPalette.destructive(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

            TextButton(getString(if (showDetails) R.string.mod_review_hide_details else R.string.mod_review_show_details),
                { showDetails = !showDetails }, Modifier.testTag("mod_review_details_toggle"), minHeight = 48.dp,
                insideMargin = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                colors = ButtonDefaults.textButtonColors().copy(color = Color.Transparent, textColor = AppPalette.accent()))
            AppSettingsReveal(showDetails) {
                Column(Modifier.testTag("mod_review_details"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (old != null) ReviewDetailText(getString(R.string.mod_review_author, pkg.authorName))
                    ReviewDetailText(getString(R.string.mod_review_fingerprint, pkg.authorFingerprint))
                    ReviewDetailText(getString(R.string.mod_review_version_code, pkg.versionCode))
                    if (pkg.requiredCapabilities.isNotEmpty()) ReviewDetailText(getString(R.string.mod_review_required,
                        pkg.requiredCapabilities.joinToString { "${it.name} v${it.minimumVersion}" }))
                    if (pkg.optionalCapabilities.isNotEmpty()) ReviewDetailText(getString(R.string.mod_review_optional_technical,
                        pkg.optionalCapabilities.joinToString { "${it.name} v${it.minimumVersion}" }))
                    if (pkg.requiredPermissions.isNotEmpty() || pkg.optionalPermissions.isNotEmpty()) {
                        ReviewDetailText(getString(R.string.mod_review_permission_note))
                        if (pkg.requiredPermissions.isNotEmpty()) ReviewDetailText(getString(R.string.mod_review_required,
                            pkg.requiredPermissions.joinToString()))
                        if (pkg.optionalPermissions.isNotEmpty()) ReviewDetailText(getString(R.string.mod_review_optional_technical,
                            pkg.optionalPermissions.joinToString()))
                    }
                    pkg.optionalCapabilities.filter { it in old?.optionalCapabilities.orEmpty() }.forEach { capability ->
                        val name = capability.name
                        AppToggle(reviewCapabilityLabel(name), null, name in selected, enabled = !installing,
                            modifier = Modifier.testTag("mod_review_retained_$name"), compact = true) { changeGrant(name, it) }
                    }
                }
            }
        }
    }

    @Composable
    private fun ReviewDetailText(text: String) {
        Text(text, fontSize = 13.sp, color = AppPalette.secondary())
    }

    private fun reviewCapabilityLabel(name: String): String = getString(when (name) {
        ModRearInfoBindings.CAPABILITY -> R.string.mod_review_rear_info
        "data.battery" -> R.string.mod_review_battery
        "rear.scene" -> R.string.mod_review_rear
        "rear.scene.keep_visible" -> R.string.mod_review_keep_visible
        "rear.region" -> R.string.mod_review_full_region
        "rear.scene.orientation" -> R.string.mod_review_orientation
        "rear.cast.virtual" -> R.string.mod_review_virtual_cast
        "rear.cast.direct_physical" -> R.string.mod_review_direct_cast
        "data.systemMetrics" -> R.string.mod_review_metrics
        "model.local" -> R.string.mod_review_mod_data
        "ui.native" -> R.string.mod_review_mod_ui
        "ui.dialog" -> R.string.mod_review_dialog
        "action.invoke" -> R.string.mod_review_actions
        "schedule.visible" -> R.string.mod_review_schedule
        "clock.snapshot" -> R.string.mod_review_clock
        "rear.notification" -> R.string.mod_review_notifications
        else -> R.string.mod_review_other_capability
    })

    @Composable
    private fun ModDangerActions(label: String, cancel: () -> Unit, confirm: () -> Unit,
        enabled: Boolean = true, details: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
        AppDialogDecisionContent(
            footer = { AppActionPair(getString(R.string.mod_review_cancel), cancel, label, confirm, primaryEnabled = enabled, destructive = true) },
            body = details,
        )
    }

    private fun reportDetailFeedback(modId: String, message: String, failed: Boolean = false) {
        if (visibleDetailId == modId) detailFeedback = ModFeedback(modId, message, failed)
    }

    fun reload() {
        if (closed) return
        val generation = ++inventoryGeneration
        inventoryRefreshing = true
        inventoryJob?.cancel()
        inventoryJob = scope.launch {
            try {
                refreshInstalledMods()
            } finally {
                if (generation == inventoryGeneration) inventoryRefreshing = false
            }
        }
    }

    private data class InventorySnapshot(
        val mods: List<InstalledMod>,
        val wallpaperWorks: Map<String, List<String>>,
    )

    /** Serialize refreshes so a lifecycle read cannot overwrite newer post-mutation data. */
    private suspend fun refreshInstalledMods() = inventoryMutex.withLock {
        if (closed) return@withLock
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val installed = ModPackageStore.list(this@ModSettingsPage)
                val installations = AiRearWallpaperInstallations.forApp(this@ModSettingsPage)
                val prefs = getSharedPreferences(AiRearWallpaperBinding.PREFS, MODE_PRIVATE)
                val works = installed.associate { mod -> mod.id to runCatching {
                    installations.forMod(mod.id).map {
                        val suffix = it.id.takeLast(6)
                        prefs.getString(it.titleKey, null)?.takeIf(String::isNotBlank)?.let { title -> "$title · $suffix" } ?: suffix
                    }
                }.getOrDefault(emptyList()) }
                InventorySnapshot(installed, works)
            }
        }
        if (closed) return@withLock
        result.onSuccess { snapshot ->
            listReadFailed = false
            mods = snapshot.mods
            wallpaperWorks = snapshot.wallpaperWorks
            loaded = true
        }.onFailure {
            android.util.Log.w("ModSettings", "Unable to read the installed Mod list", it)
            listReadFailed = true
        }
    }

    private fun enableBlock(mod: InstalledMod): String? = when {
        mod.requiredCapabilities.any { it.name !in mod.grantedCapabilities } ->
            getString(R.string.setting_mod_required_capability)
        else -> null
    }

    private fun guideModReview(mod: InstalledMod, reason: String) {
        recoveryGuide = RecoveryGuide(mod.name, reason, getString(R.string.setting_mod_import_update), ::importZip)
    }

    private fun requireEnabled(mod: InstalledMod, next: (() -> Unit)? = null) {
        if (mod.enabled) {
            next?.invoke()
            return
        }
        val reason = enableBlock(mod)
        if (reason != null) guideModReview(mod, reason)
        else recoveryGuide = RecoveryGuide(mod.name, getString(R.string.setting_mod_required),
            getString(R.string.setting_mod_enable), { changeEnabled(mod, true, fromDetail = true, after = next) },
            isSwitch = true)
    }

    private fun guideSceneGrant(mod: InstalledMod, capability: ModCapability, after: (() -> Unit)? = null) {
        recoveryGuide = RecoveryGuide(mod.name, getString(R.string.setting_mod_scene_missing),
            capabilityLabel(capability.name), { changeGrant(mod, capability, true, after) }, isSwitch = true)
    }

    private fun inspectArchive(uri: Uri, detailOrigin: String?) {
        working = true
        importError = null
        if (detailOrigin != null) detailFeedback = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri).use { input -> requireNotNull(input) { "无法打开 ZIP" }; readBounded(input, ModPackageReader.MAX_ZIP_BYTES) }
                    .let { bytes -> bytes to ModPackageReader.read(bytes.inputStream()) }
                }
            }
            working = false
            result.onSuccess { (bytes, pkg) -> stageReview(bytes, pkg, fromZip = true) }
                .onFailure {
                    android.util.Log.w("ModSettings", "Invalid imported Mod archive", it)
                    val message = getString(R.string.mod_import_invalid)
                    if (detailOrigin == null) importError = message
                    else reportDetailFeedback(detailOrigin, message, failed = true)
                }
        }
    }

    private var stagedArchive by mutableStateOf<ByteArray?>(null)

    private fun stageReview(bytes: ByteArray, candidate: VerifiedModPackage, fromZip: Boolean = false) {
        reviewFromZip = fromZip
        stagedArchive = bytes
        pending = candidate
    }

    private fun dismissInstall() {
        pending = null
        reviewFromZip = false
        stagedArchive = null
        installError = ""
    }

    private fun install(pkg: VerifiedModPackage, optional: Set<String>) {
        if (working) return
        val archive = stagedArchive ?: run { pending = null; return }
        val selected = optional + pkg.requiredCapabilities.map { it.name }
        working = true
        installing = true
        installError = ""
        val old = ModPackageStore.installed(this, pkg.id)
        if (old == null) commitInstall(pkg, archive, selected, null)
        else ModBrokerProvider.get(this).beginPackageReplacement(old.id, mainExecutor) { drained, reason ->
            if (!drained) {
                working = false
                installing = false
                installError = reason ?: getString(R.string.mod_update_unsafe)
            } else commitInstall(pkg, archive, selected, old)
        }
    }

    private fun commitInstall(pkg: VerifiedModPackage, archive: ByteArray, selected: Set<String>, old: InstalledMod?) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ModPackageStore.install(activity, archive, ModInstallDecision(pkg.authorFingerprint, selected), IsolatedModMigrationRunner(activity))
                }
            }
            var oldCastCleanupRequested = old == null
            if (old != null && result.isSuccess) {
                oldCastCleanupRequested = withContext(Dispatchers.IO) {
                    runCatching { closeModSessions(old)?.let { it.authorizationRevoked && it.cleanupRequested } == true }.getOrDefault(false)
                }
                withContext(Dispatchers.IO) {
                    runCatching { top.zainzh.rearscreen.platform.RearCapabilityCore.get(activity).displaySessions.closeOwnerSessions(sessionOwner(old), top.zainzh.rearscreen.platform.SceneCloseReason.OWNER_REVOKED) }
                }
            }
            if (old != null) {
                val closeUnconfirmed = isRuntimeCloseUnconfirmed(result.exceptionOrNull())
                // Never rebind the old worker merely because migration teardown
                // could not confirm slot release. Keep the Mod paused until an
                // explicit close completion path can safely resume it.
                if (!closeUnconfirmed) ModBrokerProvider.get(activity).finishPackageReplacement(old.id, result.isSuccess)
            }
            result.onSuccess {
                val fromZip = reviewFromZip
                refreshInstalledMods()
                dismissInstall()
                working = false
                installing = false
                if (fromZip) {
                    communitySelected = false
                    focusMod = it.id
                }
                if (old != null && !oldCastCleanupRequested) {
                    android.util.Log.w("ModSettings", "Updated ${it.id}; previous display cleanup request was not confirmed")
                }
                val message = when {
                    old == null -> R.string.mod_installed_feedback
                    !oldCastCleanupRequested -> R.string.mod_updated_cleanup_unconfirmed
                    else -> R.string.mod_updated_feedback
                }
                Toast.makeText(activity, getString(message, it.name), Toast.LENGTH_SHORT).show()
            }.onFailure {
                working = false
                installing = false
                installError = it.message ?: getString(R.string.mod_install_failed)
            }
        }
    }

    private fun changeEnabled(mod: InstalledMod, enabled: Boolean, fromDetail: Boolean = false, after: (() -> Unit)? = null) {
        if (working || closed || inventoryRefreshing) return
        if (enabled) enableBlock(mod)?.let { reason -> guideModReview(mod, reason); return }
        working = true
        if (fromDetail) detailFeedback = null else rowFeedback = null
        scope.launch(Dispatchers.IO) {
            runCatching {
                val updated = ModPackageStore.setEnabled(activity, mod.id, enabled)
                val cleanupRequested = enabled || runCatching { closeModSessions(updated)?.let { it.authorizationRevoked && it.cleanupRequested } == true }.getOrDefault(false)
                cleanupRequested
            }
                .onSuccess { cleanupRequested -> withContext(Dispatchers.Main) {
                    refreshInstalledMods()
                    if (!cleanupRequested) {
                        val message = getString(R.string.mod_disable_cleanup_unconfirmed)
                        if (fromDetail) reportDetailFeedback(mod.id, message, failed = true)
                        else rowFeedback = ModFeedback(mod.id, message, failed = true)
                    }
                    working = false
                    if (!closed) after?.invoke()
                } }
                .onFailure { withContext(Dispatchers.Main) {
                    refreshInstalledMods()
                    working = false
                    val message = it.message ?: getString(R.string.mod_status_update_failed)
                    if (fromDetail) reportDetailFeedback(mod.id, message, failed = true)
                    else rowFeedback = ModFeedback(mod.id, message, failed = true)
                } }
        }
    }

    private fun changeGrant(mod: InstalledMod, capability: ModCapability, enabled: Boolean, after: (() -> Unit)? = null) {
        if (working || closed || inventoryRefreshing) return
        working = true
        val fromDetail = visibleDetailId == mod.id
        if (fromDetail) {
            detailFeedback = null
            sceneFeedback = null
            sceneRequest++
        } else rowFeedback = null
        fun report(message: String, failed: Boolean) {
            if (fromDetail) reportDetailFeedback(mod.id, message, failed)
            else rowFeedback = ModFeedback(mod.id, message, failed)
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val updated = ModPackageStore.setCapabilityGrant(activity, mod.id, capability.name, capability.minimumVersion, enabled)
                val cleanupRequested = enabled || runCatching { closeModSessions(updated)?.let { it.authorizationRevoked && it.cleanupRequested } == true }.getOrDefault(false)
                cleanupRequested
            }
                .onSuccess { cleanupRequested -> withContext(Dispatchers.Main) {
                    refreshInstalledMods()
                    if (!cleanupRequested) report(getString(R.string.mod_grant_cleanup_unconfirmed), failed = true)
                    working = false
                    if (!closed) after?.invoke()
                } }
                .onFailure { withContext(Dispatchers.Main) {
                    refreshInstalledMods()
                    working = false
                    report(it.message ?: getString(R.string.mod_grant_update_failed), failed = true)
                } }
        }
    }

    private fun closeModSessions(mod: InstalledMod): top.zainzh.rearscreen.platform.ModCastRevocationSubmission? {
        val castCleanup = runCatching {
            top.zainzh.rearscreen.platform.revokeModControlledCastOwner(this, sessionOwner(mod))
        }.getOrNull()
        runCatching { ModBrokerProvider.get(this).invalidateAndWait(mod.id) }
        runCatching { top.zainzh.rearscreen.platform.RearCapabilityCore.get(this).displaySessions.closeOwnerSessions(sessionOwner(mod), top.zainzh.rearscreen.platform.SceneCloseReason.OWNER_REVOKED) }
        return castCleanup
    }

    private fun uninstall(mod: InstalledMod) {
        if (working) return
        working = true
        scope.launch(Dispatchers.IO) {
          try {
            val restored = try {
                AiRearModWallpaperRecovery.restoreBeforeUninstall(activity, mod.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) {
                    refreshInstalledMods()
                    val message = if (failure.message == getString(R.string.ai_rear_uninstall_connect))
                        getString(R.string.ai_rear_uninstall_connect)
                    else getString(R.string.ai_rear_uninstall_restore_first)
                    reportDetailFeedback(mod.id, message, failed = true)
                }
                return@launch
            }
            val disabled = runCatching { ModPackageStore.setEnabled(activity, mod.id, false) }
            if (disabled.isFailure) {
                withContext(Dispatchers.Main) {
                    reportDetailFeedback(mod.id, disabled.exceptionOrNull()?.message ?: getString(R.string.mod_disable_failed), failed = true)
                }
                return@launch
            }
            val workerDrained = runCatching {
                ModBrokerProvider.get(activity).invalidateAndWait(mod.id, "E_MOD_UNINSTALLED", "Mod 已卸载")
            }.isSuccess
            val castCleanup = runCatching {
                top.zainzh.rearscreen.platform.revokeModControlledCastOwner(activity, sessionOwner(mod))
            }.getOrNull()
            if (!workerDrained || castCleanup?.let { it.authorizationRevoked && it.cleanupRequested } != true) {
                withContext(Dispatchers.Main) {
                    reportDetailFeedback(mod.id, getString(R.string.mod_uninstall_cleanup_unconfirmed), failed = true)
                }
                return@launch
            }
            runCatching { top.zainzh.rearscreen.platform.RearCapabilityCore.get(activity).displaySessions.closeOwnerSessions(sessionOwner(mod), top.zainzh.rearscreen.platform.SceneCloseReason.OWNER_REVOKED) }
            val removal = runCatching { ModPackageStore.uninstall(activity, mod.id) }
            if (removal.isSuccess) withContext(Dispatchers.Main) {
                refreshInstalledMods()
                val message = if (restored > 0) getString(R.string.ai_rear_mod_uninstalled, mod.name)
                    else getString(R.string.mod_uninstalled_feedback, mod.name)
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            } else withContext(Dispatchers.Main) {
                refreshInstalledMods()
                reportDetailFeedback(mod.id, removal.exceptionOrNull()?.message ?: getString(R.string.mod_uninstall_failed), failed = true)
            }
          } finally {
            withContext(Dispatchers.Main) { working = false }
          }
        }
    }

    private fun openRear(id: String) {
        val mod = ModPackageStore.installed(this, id) ?: return
        val requestId = ++sceneRequest
        fun showFeedback(message: String, failed: Boolean = false, retry: Boolean = false, brief: Boolean = false) {
            if (visibleDetailId == id && sceneRequest == requestId) {
                sceneFeedback = SceneFeedback(message, failed, retry, brief)
            }
        }
        if (!mod.enabled || "rear.scene" !in mod.grantedCapabilities) {
            showFeedback(getString(R.string.mod_scene_permission_missing), failed = true)
            return
        }
        val verified = runCatching { ModPackageStore.find(this, id) }.getOrNull()
        if (verified == null || verified.authorFingerprint != mod.authorFingerprint ||
            verified.versionCode != mod.versionCode) {
            showFeedback(getString(R.string.mod_scene_package_unverified), failed = true)
            return
        }
        val request = initialModSceneRequest(ComponentName(this, ModRearSceneActivity::class.java), mod.grantedCapabilities)
        val owner = sessionOwner(mod)
        val core = top.zainzh.rearscreen.platform.RearCapabilityCore.get(this)
        val installedOwnerIsCurrent = {
            val current = ModPackageStore.installed(this, id)
            current != null && current.enabled && current.id == mod.id &&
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
                    withContext(Dispatchers.Main) { showFeedback(getString(R.string.mod_scene_resumed), brief = true) }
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
                        if (confirmed) showFeedback(getString(R.string.mod_scene_resumed), brief = true)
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
            val result = runCatching {
                core.displaySessions.openScene(owner, request, token, object : top.zainzh.rearscreen.platform.SceneObserver {
                    override fun onSceneEvent(sessionId: String, generation: Long, event: top.zainzh.rearscreen.platform.SceneEvent) {
                        when (event) {
                            top.zainzh.rearscreen.platform.SceneEvent.BackendLost -> scope.launch(Dispatchers.Main) {
                                showFeedback(getString(R.string.mod_scene_backend_lost), failed = true)
                            }
                            is top.zainzh.rearscreen.platform.SceneEvent.Closed -> {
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
            withContext(Dispatchers.Main) {
                result.onSuccess { opened ->
                    when (opened) {
                        is top.zainzh.rearscreen.platform.SceneOpenResult.Rejected -> {
                            android.util.Log.i("ModSceneOpen", "stage=busy_or_rejected error=${opened.code.name} retryable=${opened.retryable} region=${request.region.name} keepVisible=${request.keepVisible}")
                            showFeedback(sceneErrorMessage(opened.code), failed = true, retry = opened.retryable)
                        }
                        is top.zainzh.rearscreen.platform.SceneOpenResult.Accepted -> {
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
        }
    }

    private fun sceneErrorMessage(code: top.zainzh.rearscreen.platform.SceneError): String = when (code) {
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

    private fun sessionOwner(mod: InstalledMod): top.zainzh.rearscreen.platform.SessionOwner {
        val info = packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        val digest = cert?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { byte -> "%02x".format(byte) } } ?: error("无法确定宿主签名")
        return top.zainzh.rearscreen.platform.SessionOwner(android.os.Process.myUid(), packageName, digest,
            top.zainzh.rearscreen.platform.SessionPrincipal.SignedMod(mod.authorFingerprint, mod.id, mod.logicalSessionId))
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream(); val buffer = ByteArray(8192); var total = 0
        while (true) { val count = input.read(buffer); if (count < 0) break; total += count; require(total <= limit) { "ZIP 超过 2 MiB" }; output.write(buffer, 0, count) }
        return output.toByteArray()
    }

    private fun capabilityLabel(name: String): String = when (name) {
        ModRearInfoBindings.CAPABILITY -> getString(R.string.mod_capability_rear_viewport)
        "data.battery" -> getString(R.string.mod_capability_battery)
        "data.systemMetrics" -> getString(R.string.mod_capability_metrics)
        "rear.scene" -> getString(R.string.mod_capability_scene)
        "rear.scene.keep_visible" -> getString(R.string.mod_capability_keep_visible)
        "rear.notification" -> getString(R.string.mod_capability_notifications)
        "rear.info" -> getString(R.string.mod_capability_rear_info)
        else -> name
    }

    private fun brokerListener(done: (Boolean, String?) -> Unit) = object : ModBrokerListener {
        override fun onReady(modId: String, model: ModPersistedModel) = Unit
        override fun onModelCommitted(modId: String, eventId: String?, model: ModPersistedModel) = Unit
        override fun onError(modId: String, code: String, message: String) { done(false, message) }
        override fun onEffectRequested(modId: String, eventId: String) = Unit
    }
}
