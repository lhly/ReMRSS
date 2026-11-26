package top.zainzh.rearscreen

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.flow.drop
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowListPopup

/** Data and lifecycle for the Miuix app picker; preferences remain compatible with services. */
class AppPickerModel @JvmOverloads constructor(
    private val activity: MainActivity,
    saved: Bundle?,
    private val back: Runnable,
    private val modal: MiuixDialogUi? = null,
    private val openPermissions: Runnable? = null,
    private val lockedHomeSupported: Boolean = AiRearWallpaperSupport.supported(),
    private val canUseLockedHome: () -> Boolean = { AiRearWallpaperSupport.shellReady(activity) },
) {
    internal data class App(val info: ApplicationInfo, val name: String, val system: Boolean)
    private val preferences = activity.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
    private val selectedKey = "notification_selected_apps"
    private var lockedHomeRequest: java.util.function.Consumer<String>? = null

    fun setLockedHomeGuidance(request: java.util.function.Consumer<String>) { lockedHomeRequest = request }

    fun isLockedHomeCandidate(pkg: String): Boolean =
        !destroyed && pkg in selected && lockedHomeSupported && pkg in lockEligible

    private val executor = Executors.newFixedThreadPool(2)
    private val icons = LruCache<String, Drawable>(64)
    private var destroyed = false
    private var granted = queryGranted()
    internal var selected by mutableStateOf(preferences.getStringSet(selectedKey, emptySet()).orEmpty().toSet())
        private set
    private var lockedHomes by mutableStateOf(retainedLockedHomes())
    private var lockEligible by mutableStateOf(emptySet<String>())
    private var lockUnavailable by mutableStateOf(emptySet<String>())
    private var eligibilityRequest = 0
    internal var includeSystem by mutableStateOf(saved?.getBoolean("native_include_system", false) ?: false)
    private val searchInput = TextFieldState(saved?.getString("native_search", "").orEmpty())
    internal var searchOpen by mutableStateOf(saved?.getBoolean("picker_search_open", searchInput.text.isNotEmpty()) == true)
        private set
    internal var search: String
        get() = searchInput.text.toString()
        set(query) { if (query != search) searchInput.setTextAndPlaceCursorAtEnd(query) }
    internal var loading by mutableStateOf(false)
    internal var failure by mutableStateOf<String?>(null)
    internal var apps by mutableStateOf(emptyList<App>())
    private val list = saved.listState("picker_list")
    init { load() }
    fun onResume() {
        val next = queryGranted()
        selected = preferences.getStringSet(selectedKey, emptySet()).orEmpty().toSet()
        lockedHomes = retainedLockedHomes()
        if (next != granted) { granted = next; load() }
        else if (!loading) refreshLockEligibility()
    }

    internal fun openSearch() { searchOpen = true }
    fun hasOpenSearch() = searchOpen
    fun consumeSearchBack(): Boolean {
        if (!searchOpen) return false
        searchOpen = false
        search = ""
        return true
    }
    fun destroy() { destroyed = true; executor.shutdownNow(); icons.evictAll() }
    @JvmName("snapshotForExit")
    internal fun snapshotForExit(): AppPickerExitSnapshot = AppPickerExitSnapshot(
        apps = apps.toList(),
        selected = selected.toSet(),
        lockedHomes = lockedHomes,
        lockEligible = lockEligible,
        lockUnavailable = lockUnavailable,
        lockedHomeSupported = lockedHomeSupported,
        searchOpen = searchOpen,
        includeSystem = includeSystem,
        granted = granted,
        search = search,
        loading = loading,
        failure = failure,
        list = list,
        loadedIcons = icons.snapshot().mapNotNull { (packageName, drawable) ->
            (drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()?.let { packageName to it }
        }.toMap(),
    )
    fun saveState(bundle: Bundle) {
        bundle.putBoolean("native_include_system", includeSystem)
        bundle.putBoolean("picker_search_open", searchOpen)
        bundle.putString("native_search", search)
        bundle.saveList("picker_list", list)
    }
    private fun queryGranted() = activity.checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") == PackageManager.PERMISSION_GRANTED
    internal fun load() {
        if (destroyed || loading) return
        loading = true
        executor.execute {
            val result = runCatching {
                val manager = activity.packageManager
                manager.getInstalledApplications(0).asSequence().filter { it.packageName != activity.packageName }
                    .map {
                        App(it, manager.getApplicationLabel(it).toString(), it.flags and ApplicationInfo.FLAG_SYSTEM != 0 ||
                            it.packageName.startsWith("com.android.") || it.packageName.startsWith("com.google.android.") || it.packageName.startsWith("android"))
                    }.toList()
            }
            activity.runOnUiThread {
                if (destroyed) return@runOnUiThread
                loading = false
                apps = result.getOrDefault(emptyList())
                failure = result.exceptionOrNull()?.message
                refreshLockEligibility()
            }
        }
    }
    internal val queryPackagesGranted: Boolean get() = granted
    internal val canInteract: Boolean get() = !destroyed
    internal fun renderState() = AppPickerRenderState(apps, selected, lockedHomes, lockEligible, lockUnavailable,
        lockedHomeSupported, includeSystem, searchOpen, searchInput, loading, failure, list)

    private fun refreshLockEligibility() {
        if (!lockedHomeSupported || destroyed) return
        val installed = apps.mapTo(HashSet()) { it.info.packageName }
        val sources = selected.intersect(installed)
        lockEligible = lockEligible.intersect(sources)
        lockUnavailable = lockUnavailable.intersect(sources)
        val request = ++eligibilityRequest
        if (sources.isEmpty()) return
        executor.execute {
            val eligible = sources.filterTo(HashSet()) {
                AiRearAppCatalog.independentLauncher(activity, it) != null
            }
            activity.runOnUiThread {
                if (!destroyed && request == eligibilityRequest) {
                    lockEligible = eligible
                    lockUnavailable = sources - eligible
                }
            }
        }
    }

    internal fun chooseLockedHome(pkg: String, enabled: Boolean) {
        if (destroyed || pkg !in selected || !lockedHomeSupported) return
        if (!enabled) {
            saveLockedHome(pkg, false)
            return
        }
        val request = lockedHomeRequest
        if (request != null) request.accept(pkg) else confirmLockedHome(pkg)
    }

    fun confirmLockedHome(pkg: String) {
        if (destroyed || !validateLockedHomeGrant(pkg)) return
        val name = apps.firstOrNull { it.info.packageName == pkg }?.name ?: pkg
        modal?.showGuide(activity.getString(R.string.app_catalog_allow_locked_title, name),
            activity.getString(R.string.ui_notification_locked_home_warning),
            activity.getString(R.string.app_catalog_allow_locked),
            Runnable { if (!destroyed && validateLockedHomeGrant(pkg)) saveLockedHome(pkg, true) })
    }

    private fun validateLockedHomeGrant(pkg: String): Boolean {
        if (pkg !in lockEligible || pkg !in preferences.getStringSet(selectedKey, emptySet()).orEmpty()) return false
        if (canUseLockedHome()) return true
        modal?.show(activity.getString(R.string.ui_notification_locked_home),
            activity.getString(R.string.ui_notification_locked_home_shizuku_required),
            arrayOf(activity.getString(R.string.ui_go_to_settings), activity.getString(R.string.ui_cancel)),
            arrayOf(openPermissions, null))
        return false
    }

    private fun saveLockedHome(pkg: String, enabled: Boolean) {
        val prior = retainedLockedHomes()
        val next = if (enabled) prior + pkg else prior - pkg
        preferences.edit().putStringSet(RearNotificationCastRequest.HOME_APPS_PREF, next).apply()
        lockedHomes = next
    }

    internal fun choose(packages: List<String>, enabled: Boolean) {
        if (destroyed || packages.isEmpty()) return
        val requested = packages.toSet()
        val affected = if (enabled) emptySet() else retainedLockedHomes().intersect(requested)
        if (affected.isNotEmpty()) {
            modal?.showGuide(activity.getString(R.string.ui_notification_apps),
                activity.getString(R.string.ui_notification_disable_source_revokes_home),
                activity.getString(R.string.ui_notification_disable_source_confirm),
                Runnable {
                    if (destroyed) return@Runnable
                    if (!affected.containsAll(retainedLockedHomes().intersect(requested))) choose(packages, false)
                    else applySelection(requested, false)
                })
            return
        }
        applySelection(requested, enabled)
    }

    private fun retainedLockedHomes() = preferences.getStringSet(RearNotificationCastRequest.HOME_APPS_PREF, emptySet())
        .orEmpty()

    private fun applySelection(packages: Set<String>, enabled: Boolean) {
        val current = preferences.getStringSet(selectedKey, emptySet()).orEmpty()
        selected = if (enabled) current + packages else current - packages
        val edit = preferences.edit().putStringSet(selectedKey, selected.toSet())
        if (!enabled) {
            lockedHomes = retainedLockedHomes() - packages
            edit.putStringSet(RearNotificationCastRequest.HOME_APPS_PREF, lockedHomes)
        }
        edit.apply()
        refreshLockEligibility()
    }
    internal fun backFromContent() { back.run() }
    internal fun requestAccessFromContent() { activity.runAction("requestQueryAllPackagesPermission", null, null) }
    @Composable internal fun Content() { AppPickerSlot(this, null) }
    @Composable internal fun renderIcon(app: App) { AppIcon(app) }
    @Composable private fun AppIcon(app: App) {
        var bitmap by remember(app.info.packageName) { mutableStateOf(icons.get(app.info.packageName)?.toBitmap(80, 80)?.asImageBitmap()) }
        DisposableEffect(app.info.packageName) {
            if (destroyed || executor.isShutdown) return@DisposableEffect onDispose { }
            var attached = true
            val future: Future<*> = executor.submit {
                val icon = runCatching { activity.packageManager.getApplicationIcon(app.info).toBitmap(80, 80) }.getOrNull()
                activity.runOnUiThread { if (!destroyed && icon != null) {
                    icons.put(app.info.packageName, android.graphics.drawable.BitmapDrawable(activity.resources, icon))
                    if (attached) bitmap = icon.asImageBitmap()
                } }
            }
            onDispose { attached = false; future.cancel(true) }
        }
        val image = bitmap
        if (image != null) Image(image, contentDescription = null, modifier = Modifier.size(32.dp)) else Spacer(Modifier.size(32.dp))
    }
}

internal data class AppPickerExitSnapshot(
    val apps: List<AppPickerModel.App>,
    val selected: Set<String>,
    val lockedHomes: Set<String>,
    val lockEligible: Set<String>,
    val lockUnavailable: Set<String>,
    val lockedHomeSupported: Boolean,
    val searchOpen: Boolean,
    val includeSystem: Boolean,
    val granted: Boolean,
    val search: String,
    val loading: Boolean,
    val failure: String?,
    val list: LazyListState,
    val loadedIcons: Map<String, ImageBitmap>,
)

internal data class AppPickerRenderState(
    val apps: List<AppPickerModel.App>,
    val selected: Set<String>,
    val lockedHomes: Set<String>,
    val lockEligible: Set<String>,
    val lockUnavailable: Set<String>,
    val lockedHomeSupported: Boolean,
    val includeSystem: Boolean,
    val searchOpen: Boolean,
    val searchInput: TextFieldState,
    val loading: Boolean,
    val failure: String?,
    val list: LazyListState,
) {
    val search: String get() = searchInput.text.toString()
}

@Composable internal fun AppPickerSlot(
    model: AppPickerModel?, snapshot: AppPickerExitSnapshot?, lockedRecovery: SettingRecovery? = null,
) {
    val state = model?.renderState() ?: snapshot?.let {
        val input = remember(it) { TextFieldState(it.search) }
        AppPickerRenderState(it.apps, it.selected, it.lockedHomes, it.lockEligible, it.lockUnavailable,
            it.lockedHomeSupported, it.includeSystem, it.searchOpen, input, it.loading, it.failure, it.list)
    } ?: return
    val interactive = model?.canInteract == true
    val granted = model?.queryPackagesGranted ?: snapshot?.granted ?: false
    PickerContent(
        state = state,
        interactive = interactive,
        granted = granted,
        lockedRecovery = lockedRecovery,
        onBack = { model?.takeIf { it.canInteract }?.let { if (!it.consumeSearchBack()) it.backFromContent() } },
        onOpenSearch = { model?.takeIf { it.canInteract }?.openSearch() },
        onIncludeSystem = { included -> model?.takeIf { it.canInteract }?.let { it.includeSystem = included } },
        onChoose = { packages, enabled -> model?.takeIf { it.canInteract }?.choose(packages, enabled) },
        onChooseLocked = { pkg, enabled -> model?.takeIf { it.canInteract }?.chooseLockedHome(pkg, enabled) },
        onRefresh = { model?.takeIf { it.canInteract }?.load() },
        onRequestAccess = { model?.takeIf { it.canInteract }?.requestAccessFromContent() },
        icon = { app ->
            if (model != null && model.canInteract) model.renderIcon(app)
            else snapshot?.loadedIcons?.get(app.info.packageName)?.let {
                Image(it, contentDescription = null, modifier = Modifier.size(32.dp))
            } ?: Spacer(Modifier.size(32.dp))
        },
    )
}

private data class PromotionScroll(val packageName: String, val targetIndex: Int)

@Composable private fun PickerContent(
    state: AppPickerRenderState,
    interactive: Boolean,
    granted: Boolean,
    lockedRecovery: SettingRecovery?,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onIncludeSystem: (Boolean) -> Unit,
    onChoose: (List<String>, Boolean) -> Unit,
    onChooseLocked: (String, Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRequestAccess: () -> Unit,
    icon: @Composable (AppPickerModel.App) -> Unit,
) {
    val context = LocalContext.current
    fun s(key: String) = NativeStrings.get(context, key)
    val query = state.search.trim().lowercase(Locale.ROOT)
    val sorted = remember(state.apps) {
        appLetterGroups(state.apps, { it.name }, { it.info.packageName }).flatMap { it.apps }
    }
    val visible = remember(sorted, query, state.includeSystem, state.selected) {
        sorted.filter { app ->
            val pkg = app.info.packageName
            // Hiding new system candidates must not make already selected sources unmanageable.
            val inScope = state.includeSystem || !app.system || pkg in state.selected
            inScope && (app.name.contains(query, ignoreCase = true) || pkg.contains(query, ignoreCase = true))
        }
    }
    val (selected, others) = remember(visible, state.selected) { visible.partition { it.info.packageName in state.selected } }
    val visiblePackages = remember(visible) { visible.map { it.info.packageName } }
    val duplicateLabels = remember(state.apps) {
        state.apps.groupingBy { it.name.lowercase(Locale.ROOT) }.eachCount()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var requestFocus by remember { mutableStateOf(false) }
    var promotionScroll by remember(state.list) { mutableStateOf<PromotionScroll?>(null) }
    LaunchedEffect(state.selected, promotionScroll, interactive) {
        val pending = promotionScroll
        if (interactive && pending != null && pending.packageName in state.selected) {
            // Scroll against the new sections, after the promoted row is in the item provider.
            state.list.scrollToItem(pending.targetIndex)
            promotionScroll = null
        }
    }
    LaunchedEffect(state.searchOpen, requestFocus, interactive) {
        if (interactive && state.searchOpen && requestFocus) {
            requester.requestFocus()
            keyboard?.show()
            requestFocus = false
        }
    }
    if (interactive) LaunchedEffect(state.searchInput, state.list) {
        snapshotFlow { state.search }.drop(1).collect { state.list.requestScrollToItem(0) }
    }
    val back = { keyboard?.hide(); if (interactive) onBack() }
    val title = s("notification_apps")
    val more: @Composable () -> Unit = {
        NotificationCatalogMenu(state, visiblePackages.size, interactive,
            onOpen = { keyboard?.hide(); focus.clearFocus() },
            onIncludeSystem = {
                onIncludeSystem(it)
                state.list.requestScrollToItem(0)
            },
            onChoose = { enabled -> onChoose(visiblePackages, enabled) },
            onRefresh = onRefresh)
    }
    AppPageContent(title, back, "app_picker_back", scrollState = state.list,
        headerContent = { header ->
            if (state.searchOpen) {
                Row(header.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppBackButton(back, Modifier.testTag("app_picker_back"))
                    AppCatalogSearchField(state.searchInput, s("search_apps"),
                        modifier = Modifier.weight(1f).focusRequester(requester).testTag("app_search"),
                        interactive = interactive)
                    more()
                }
            } else {
                AppPageHeader(title, back, "app_picker_back", header) {
                    Row {
                        IconButton(onClick = { requestFocus = true; onOpenSearch() },
                            modifier = Modifier.size(48.dp).testTag("picker_open_search"),
                            enabled = interactive, backgroundColor = Color.Transparent, minWidth = 48.dp, minHeight = 48.dp) {
                            Icon(painterResource(R.drawable.ic_app_catalog_search), s("search_apps"),
                                Modifier.size(24.dp), AppPalette.text())
                        }
                        more()
                    }
                }
            }
        }) { pageModifier, headerInset ->
        LazyColumn(pageModifier.testTag("app_picker_list"), state = state.list,
            contentPadding = PaddingValues(start = 20.dp, top = headerInset, end = 20.dp, bottom = 20.dp)) {
            if (!granted) item("access") {
                TextButton(s("apps_access_help"), onRequestAccess, minHeight = 48.dp,
                    enabled = interactive, modifier = Modifier.testTag("apps_access_help"))
            }
            if (visible.isEmpty()) item("empty") {
                Text(state.failure ?: s(if (state.loading) "loading_apps" else "no_apps_found"),
                    Modifier.padding(top = 12.dp), color = AppPalette.secondary())
            }
            if (selected.isNotEmpty()) {
                item("selected_heading") {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.app_catalog_selected_heading),
                                Modifier.weight(1f).testTag("picker_selected_heading").semantics { heading() },
                                fontSize = 13.sp, color = AppPalette.secondary())
                            if (state.lockedHomeSupported) Text(stringResource(R.string.app_catalog_locked_column),
                                Modifier.semantics { heading() }, fontSize = 13.sp, color = AppPalette.secondary())
                        }
                        if (state.lockedHomeSupported && lockedRecovery != null) {
                            SettingRecoveryLine(lockedRecovery, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
                                interactive = interactive)
                        }
                    }
                }
                appCatalogCard(selected, { it.info.packageName }) { app ->
                    val pkg = app.info.packageName
                    NotificationAppRow(app, query, duplicateLabels, checked = true, interactive, { icon(app) },
                        onChoose = { onChoose(listOf(pkg), it) }) {
                        if (state.lockedHomeSupported) when (pkg) {
                            in state.lockEligible, in state.lockedHomes -> NotificationLockSwitch(app,
                                pkg in state.lockedHomes, interactive) { onChooseLocked(pkg, it) }
                            in state.lockUnavailable -> Text(stringResource(R.string.app_catalog_locked_unsupported),
                                fontSize = 12.sp, color = AppPalette.secondary())
                            else -> Spacer(Modifier.width(48.dp))
                        }
                    }
                }
            }
            if (others.isNotEmpty()) {
                if (selected.isNotEmpty()) item("other_heading") {
                    Text(stringResource(R.string.app_catalog_other_apps),
                        Modifier.padding(start = 14.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
                        fontSize = 13.sp, color = AppPalette.secondary())
                }
                appCatalogCard(others, { it.info.packageName }) { app ->
                    NotificationAppRow(app, query, duplicateLabels, checked = false, interactive, { icon(app) },
                        onChoose = { checked ->
                            val pkg = app.info.packageName
                            val list = state.list
                            val first = list.firstVisibleItemIndex
                            val firstItem = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }
                            if (checked && selected.isEmpty()) {
                                promotionScroll = PromotionScroll(pkg, 0)
                            } else if (checked && firstItem?.key == pkg) {
                                // The next row keeps its index and doesn't follow the promoted row up.
                                val next = (first + 1).coerceAtMost(list.layoutInfo.totalItemsCount - 1)
                                promotionScroll = PromotionScroll(pkg, next)
                                list.requestScrollToItem(next)
                            }
                            onChoose(listOf(pkg), checked)
                        })
                }
            }
        }
    }
}

@Composable private fun NotificationAppRow(
    app: AppPickerModel.App,
    query: String,
    duplicateLabels: Map<String, Int>,
    checked: Boolean,
    interactive: Boolean,
    icon: @Composable () -> Unit,
    onChoose: (Boolean) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val pkg = app.info.packageName
    val showPackage = (duplicateLabels[app.name.lowercase(Locale.ROOT)] ?: 0) > 1 ||
        query.isNotEmpty() && !app.name.contains(query, ignoreCase = true)
    AppCatalogRow(app.name, pkg.takeIf { showPackage }, icon = icon,
        modifier = Modifier.testTag("picker_app_$pkg").toggleable(checked, enabled = interactive,
            role = Role.Checkbox, onValueChange = onChoose),
        leading = {
            Checkbox(if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off,
                onClick = null, modifier = Modifier.clearAndSetSemantics { })
        },
        trailing = trailing)
}

@Composable private fun NotificationLockSwitch(
    app: AppPickerModel.App, checked: Boolean, interactive: Boolean, onChange: (Boolean) -> Unit,
) {
    val description = stringResource(R.string.app_catalog_locked_app, app.name)
    Box(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
        .testTag("picker_locked_${app.info.packageName}").semantics { contentDescription = description }
        .toggleable(checked, enabled = interactive, role = Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center) {
        Switch(checked, onCheckedChange = null, enabled = interactive, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable private fun NotificationCatalogMenu(
    state: AppPickerRenderState,
    visibleCount: Int,
    interactive: Boolean,
    onOpen: () -> Unit,
    onIncludeSystem: (Boolean) -> Unit,
    onChoose: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    fun s(key: String) = NativeStrings.get(context, key)
    var opened by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { onOpen(); opened = true },
            modifier = Modifier.size(48.dp).testTag("picker_more"),
            enabled = interactive, backgroundColor = Color.Transparent, minWidth = 48.dp, minHeight = 48.dp) {
            Icon(painterResource(R.drawable.ic_density_more), stringResource(R.string.rear_density_more),
                Modifier.size(24.dp), AppPalette.text())
        }
        WindowListPopup(show = interactive && opened,
            popupPositionProvider = ListPopupDefaults.dropdownPositionProvider(),
            alignment = PopupPositionProvider.Align.End, enableWindowDim = false,
            onDismissRequest = { opened = false }, minWidth = 48.dp) {
            Column(Modifier.width(IntrinsicSize.Max)
                .border(1.dp, AppPalette.secondary().copy(alpha = .22f), RoundedCornerShape(16.dp))
                .testTag("picker_more_menu")) {
                AppToggle(s("system_apps"), null, state.includeSystem, enabled = interactive,
                    modifier = Modifier.testTag("picker_system_apps_toggle"), onChange = onIncludeSystem)
                AppDivider()
                val canChoose = visibleCount > 0 && !state.loading
                if (canChoose && (state.search.isNotBlank() || !state.includeSystem)) {
                    Text(stringResource(if (state.search.isNotBlank()) R.string.app_catalog_batch_search
                        else R.string.app_catalog_batch_list),
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        fontSize = 12.sp, color = AppPalette.secondary())
                }
                NotificationMenuAction(stringResource(R.string.app_catalog_select_all),
                    "picker_select_visible", canChoose) { opened = false; onChoose(true) }
                NotificationMenuAction(stringResource(R.string.app_catalog_clear_all), "picker_clear_visible",
                    canChoose) { opened = false; onChoose(false) }
                AppDivider()
                NotificationMenuAction(s(if (state.loading) "loading_apps" else "refresh"),
                    "picker_refresh", !state.loading) { opened = false; onRefresh() }
            }
        }
    }
}

@Composable private fun NotificationMenuAction(label: String, tag: String, enabled: Boolean, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, fontSize = 15.sp, color = if (enabled) AppPalette.text() else AppPalette.secondary())
    }
}
