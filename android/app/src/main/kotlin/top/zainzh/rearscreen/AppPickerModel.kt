package top.zainzh.rearscreen

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    private val canUseLockedHome: () -> Boolean = { AiRearWallpaperSupport.ready(activity) },
) {
    internal data class App(val info: ApplicationInfo, val name: String, val system: Boolean)
    private val preferences = activity.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
    private val selectedKey = "notification_selected_apps"
    private var lockedHomeRequest: java.util.function.Consumer<String>? = null
    private var lockedHomeConfirmation: java.util.function.BiConsumer<String, Runnable>? = null
    private var lockedHomeConfirmationGeneration = 0L

    fun setLockedHomeGuidance(request: java.util.function.Consumer<String>) { lockedHomeRequest = request }
    fun setLockedHomeConfirmation(request: java.util.function.BiConsumer<String, Runnable>) {
        lockedHomeConfirmation = request
    }

    fun invalidateLockedHomeConfirmations() { lockedHomeConfirmationGeneration++ }

    fun isLockedHomeCandidate(pkg: String): Boolean =
        !destroyed && pkg in selected && lockedHomeSupported && pkg in lockEligible

    private val executor = Executors.newFixedThreadPool(2)
    private val catalog = NotificationAppCatalog(activity)
    private val catalogListener = { refreshLockEligibility() }
    private var destroyed = false
    internal var selected by mutableStateOf(preferences.getStringSet(selectedKey, emptySet()).orEmpty().toSet())
        private set
    fun selectionCount(): Int = selected.size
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
    internal val loading get() = catalog.loading
    internal val failure get() = catalog.failure
    internal val apps get() = catalog.snapshot.apps
    private val list = saved.listState("picker_list")
    init {
        catalog.prepare()
        catalog.addListener(catalogListener)
    }

    fun onResume() {
        selected = preferences.getStringSet(selectedKey, emptySet()).orEmpty().toSet()
        lockedHomes = retainedLockedHomes()
        catalog.prepare()
        if (!loading) refreshLockEligibility()
    }

    internal fun openSearch() { searchOpen = true }
    fun hasOpenSearch() = searchOpen
    fun consumeSearchBack(): Boolean {
        if (!searchOpen) return false
        searchOpen = false
        search = ""
        return true
    }
    fun destroy() {
        destroyed = true
        catalog.removeListener(catalogListener)
        executor.shutdownNow()
        catalog.close()
    }
    fun saveState(bundle: Bundle) {
        bundle.putBoolean("native_include_system", includeSystem)
        bundle.putBoolean("picker_search_open", searchOpen)
        bundle.putString("native_search", search)
        bundle.saveList("picker_list", list)
    }
    companion object {
        @JvmStatic fun copySavedState(from: Bundle, to: Bundle) {
            to.putBoolean("native_include_system", from.getBoolean("native_include_system"))
            val search = from.getString("native_search", "")
            to.putString("native_search", search)
            to.putBoolean("picker_search_open", from.getBoolean("picker_search_open", search.isNotEmpty()))
            to.saveList("picker_list", from.listState("picker_list"))
        }
    }

    internal fun load() { if (!destroyed) catalog.refresh() }
    internal val queryPackagesGranted get() = catalog.granted
    internal val canInteract: Boolean get() = !destroyed
    internal fun renderState() = AppPickerRenderState(apps, catalog.snapshot.duplicateLabels, selected, lockedHomes, lockEligible, lockUnavailable,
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
        val confirmationGeneration = lockedHomeConfirmationGeneration
        modal?.showGuide(activity.getString(R.string.app_catalog_allow_locked_title, name),
            activity.getString(R.string.ui_notification_locked_home_warning),
            activity.getString(R.string.app_catalog_allow_locked),
            Runnable {
                if (destroyed || confirmationGeneration != lockedHomeConfirmationGeneration ||
                    !hasLockedHomeCandidate(pkg)) return@Runnable
                val confirm = lockedHomeConfirmation
                if (confirm == null) {
                    if (validateLockedHomeGrant(pkg)) saveLockedHome(pkg, true)
                } else {
                    confirm.accept(pkg, Runnable {
                        if (!destroyed && confirmationGeneration == lockedHomeConfirmationGeneration &&
                            hasLockedHomeCandidate(pkg))
                            saveLockedHome(pkg, true)
                    })
                }
            })
    }

    private fun validateLockedHomeGrant(pkg: String): Boolean {
        if (!hasLockedHomeCandidate(pkg)) return false
        if (canUseLockedHome()) return true
        modal?.show(activity.getString(R.string.ui_notification_locked_home),
            activity.getString(R.string.ui_notification_locked_home_connection_required),
            arrayOf(activity.getString(R.string.ui_go_to_settings), activity.getString(R.string.ui_cancel)),
            arrayOf(openPermissions, null))
        return false
    }

    private fun hasLockedHomeCandidate(pkg: String): Boolean =
        pkg in lockEligible && pkg in preferences.getStringSet(selectedKey, emptySet()).orEmpty()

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
    @Composable internal fun Content() { AppPickerSlot(this) }
    @Composable internal fun renderIcon(app: App) { AppIcon(app) }
    @Composable private fun AppIcon(app: App) {
        val pkg = app.info.packageName
        var bitmap by remember(app.info) { mutableStateOf(catalog.icon(pkg)) }
        DisposableEffect(app.info) {
            if (bitmap != null || destroyed) return@DisposableEffect onDispose { }
            var attached = true
            val future: Future<*> = executor.submit {
                val icon = catalog.loadIcon(app.info)
                activity.runOnUiThread {
                    if (attached && !destroyed && icon != null) {
                        catalog.rememberIcon(pkg, icon)
                        bitmap = icon
                    }
                }
            }
            onDispose { attached = false; future.cancel(true) }
        }
        val image = bitmap
        if (image != null) Image(image, contentDescription = null, modifier = Modifier.size(32.dp)) else Spacer(Modifier.size(32.dp))
    }
}

internal data class AppPickerRenderState(
    val apps: List<AppPickerModel.App>,
    val duplicateLabels: Map<String, Int>,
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
    model: AppPickerModel,
    active: () -> Boolean = { true },
    lockedRecovery: SettingRecovery? = null,
) {
    val state by remember(model) { derivedStateOf { model.renderState() } }
    val acceptsActions = remember(model, active) { { active() && model.canInteract } }
    PickerContent(
        state = state,
        active = active,
        granted = model.queryPackagesGranted,
        lockedRecovery = lockedRecovery,
        onBack = { if (acceptsActions() && !model.consumeSearchBack()) model.backFromContent() },
        onOpenSearch = { if (acceptsActions()) model.openSearch() },
        onIncludeSystem = { included -> if (acceptsActions()) model.includeSystem = included },
        onChoose = { packages, enabled -> if (acceptsActions()) model.choose(packages, enabled) },
        onChooseLocked = { pkg, enabled -> if (acceptsActions()) model.chooseLockedHome(pkg, enabled) },
        onRefresh = { if (acceptsActions()) model.load() },
        onRequestAccess = { if (acceptsActions()) model.requestAccessFromContent() },
        icon = { model.renderIcon(it) },
    )
}

private data class PromotionScroll(val packageName: String, val targetIndex: Int)

@Composable private fun PickerContent(
    state: AppPickerRenderState,
    active: () -> Boolean,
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
    val visible = remember(state.apps, query, state.includeSystem, state.selected) {
        state.apps.filter { app ->
            val pkg = app.info.packageName
            // Hiding new system candidates must not make already selected sources unmanageable.
            val inScope = state.includeSystem || !app.system || pkg in state.selected
            inScope && (app.name.contains(query, ignoreCase = true) || pkg.contains(query, ignoreCase = true))
        }
    }
    val (selected, others) = remember(visible, state.selected) { visible.partition { it.info.packageName in state.selected } }
    val visiblePackages = remember(visible) { visible.map { it.info.packageName } }
    val duplicateLabels = state.duplicateLabels
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var requestFocus by remember { mutableStateOf(false) }
    var promotionScroll by remember(state.list) { mutableStateOf<PromotionScroll?>(null) }
    LaunchedEffect(state.selected, promotionScroll) {
        val pending = promotionScroll
        if (active() && pending != null && pending.packageName in state.selected) {
            // Scroll against the new sections, after the promoted row is in the item provider.
            state.list.scrollToItem(pending.targetIndex)
            promotionScroll = null
        }
    }
    LaunchedEffect(state.searchOpen, requestFocus) {
        if (active() && state.searchOpen && requestFocus) {
            requester.requestFocus()
            keyboard?.show()
            requestFocus = false
        }
    }
    LaunchedEffect(state.searchInput, state.list) {
        snapshotFlow { state.search }.drop(1).collect { if (active()) state.list.requestScrollToItem(0) }
    }
    val back = { keyboard?.hide(); if (active()) onBack() }
    val title = s("notification_apps")
    val more: @Composable () -> Unit = {
        NotificationCatalogMenu(state, visiblePackages.size, active(),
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
                        interactive = active())
                    more()
                }
            } else {
                AppPageHeader(title, back, "app_picker_back", header) {
                    Row {
                        IconButton(onClick = { requestFocus = true; onOpenSearch() },
                            modifier = Modifier.size(48.dp).testTag("picker_open_search"),
                            enabled = active(), backgroundColor = Color.Transparent, minWidth = 48.dp, minHeight = 48.dp) {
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
                    enabled = active(), modifier = Modifier.testTag("apps_access_help"))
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
                                interactive = active())
                        }
                    }
                }
                appCatalogCard(selected, { it.info.packageName }) { app ->
                    val pkg = app.info.packageName
                    NotificationAppRow(app, query, duplicateLabels, checked = true, { icon(app) },
                        onChoose = { onChoose(listOf(pkg), it) }) {
                        if (state.lockedHomeSupported) when (pkg) {
                            in state.lockEligible, in state.lockedHomes -> NotificationLockSwitch(app,
                                pkg in state.lockedHomes) { onChooseLocked(pkg, it) }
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
                    NotificationAppRow(app, query, duplicateLabels, checked = false, { icon(app) },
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
    icon: @Composable () -> Unit,
    onChoose: (Boolean) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val pkg = app.info.packageName
    val showPackage = (duplicateLabels[app.name.lowercase(Locale.ROOT)] ?: 0) > 1 ||
        query.isNotEmpty() && !app.name.contains(query, ignoreCase = true)
    AppCatalogRow(app.name, pkg.takeIf { showPackage }, icon = icon,
        modifier = Modifier.testTag("picker_app_$pkg").toggleable(checked,
            role = Role.Checkbox, onValueChange = onChoose),
        leading = {
            Checkbox(if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off,
                onClick = null, modifier = Modifier.clearAndSetSemantics { })
        },
        trailing = trailing)
}

@Composable private fun NotificationLockSwitch(
    app: AppPickerModel.App, checked: Boolean, onChange: (Boolean) -> Unit,
) {
    val description = stringResource(R.string.app_catalog_locked_app, app.name)
    Box(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
        .testTag("picker_locked_${app.info.packageName}").semantics { contentDescription = description }
        .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center) {
        Switch(checked, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { })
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
    LaunchedEffect(interactive) { if (!interactive) opened = false }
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
