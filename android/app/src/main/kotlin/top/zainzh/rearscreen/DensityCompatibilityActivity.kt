package top.zainzh.rearscreen

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.window.WindowListPopup
import java.text.Collator
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private object DensityBulkOperation {
    var running by mutableStateOf(false)
}

class DensityCompatibilityActivity : ComponentActivity() {
    private lateinit var page: DensityCompatibilityPage
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!BuildConfig.VIRTUAL_CAST_ENABLED) { finish(); return }
        page = DensityCompatibilityPage(this, state)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!page.closeSearch()) finish()
            }
        })
        miuixContent { AppPageWindow { page.Content(::finish) } }
    }

    override fun onDestroy() {
        if (::page.isInitialized) page.close()
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) {
        if (::page.isInitialized) page.save(out)
        super.onSaveInstanceState(out)
    }
}

/** Per-App policy editor; never changes an already running cast. */
internal class DensityCompatibilityPage(private val host: ComponentActivity, saved: Bundle?) {
    private fun getString(id: Int) = host.getString(id)
    private fun getString(id: Int, vararg args: Any) = host.getString(id, *args)
    private data class App(val packageName: String, val label: String, val component: String)
    private data class Catalog(val apps: List<App>, val labels: Map<String, Int>)
    private data class Choice(val enabled: Boolean, val dpi: Int)
    private data class Snapshot(val catalog: Catalog, val choices: Map<String, Choice>)
    private enum class AppFilter(val label: Int, val testTag: String) {
        ALL(R.string.app_catalog_all, "density_all_apps"),
        ENABLED(R.string.app_catalog_enabled, "density_enabled_group"),
        DISABLED(R.string.app_catalog_disabled, "density_disabled_group"),
    }
    private enum class BulkAction(val label: Int, val testTag: String) {
        ENABLE(R.string.rear_density_bulk_enable, "density_bulk_enable"),
        DISABLE(R.string.rear_density_bulk_disable, "density_bulk_disable"),
        RESET(R.string.rear_density_bulk_reset, "density_bulk_reset"),
    }
    private var filter by mutableStateOf(AppFilter.entries.getOrElse(saved?.getInt("density_filter") ?: 0) { AppFilter.ALL })
    private var searching by mutableStateOf(saved?.getBoolean("density_search_open", !saved.getString("density_search").isNullOrEmpty()) == true)
    private var resetOpen by mutableStateOf(saved?.getBoolean("density_reset_open") == true)
    private var feedbackToast: Toast? = null
    private var snapshot by mutableStateOf<Snapshot?>(null)
    private val apps get() = snapshot?.catalog?.apps.orEmpty()
    private val search = TextFieldState(saved?.getString("density_search").orEmpty())
    private var loading by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    private var editingPackage by mutableStateOf(saved?.getString("density_editing_package"))
    private var draft by mutableStateOf(saved?.getString("density_dpi_draft").orEmpty())
    private var invalid by mutableStateOf(saved?.getBoolean("density_dpi_invalid", false) ?: false)
    private val list = saved.listState("density_list")
    private val preferences = RearDensityPreferences.preferences(host)
    private var session = 0
    private var active = false
    private var packageChanges: BroadcastReceiver? = null
    private var closed = false
    private var generation = 0
    // Only the worker reads or writes this catalog; preference changes don't enumerate packages.
    private var queriedCatalog: Catalog? = null
    private val preferenceRefreshQueued = AtomicBoolean(false)
    private val refreshPreferences = Runnable {
        preferenceRefreshQueued.set(false)
        if (!closed) load()
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && (key.startsWith("enabled:") || key.startsWith("dpi:"))
            && preferenceRefreshQueued.compareAndSet(false, true)) mainHandler.post(refreshPreferences)
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "density-compat-worker").apply { isDaemon = true }
        }
        val mainHandler = Handler(Looper.getMainLooper())
    }


    fun prepare() {
        if (closed || packageChanges != null) return
        packageChanges = observeAppPackageChanges(host) { load(refreshCatalog = true) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        load()
    }

    fun close() {
        closed = true
        packageChanges?.let(host::unregisterReceiver)
        packageChanges = null
        preferences.unregisterOnSharedPreferenceChangeListener(listener)
        mainHandler.removeCallbacks(refreshPreferences)
        feedbackToast?.cancel()
    }

    val searchOpen get() = searching

    fun closeSearch(): Boolean {
        if (!searching) return false
        WindowCompat.getInsetsController(host.window, host.window.decorView).hide(WindowInsetsCompat.Type.ime())
        searching = false
        search.edit { replace(0, length, "") }
        return true
    }

    @Composable fun Content(back: () -> Unit, interactive: () -> Boolean = { true }) = AiRearArtworkScope {
        DisposableEffect(Unit) {
            prepare()
            onDispose { }
        }
        TrackInteraction(interactive)
        LayoutAdaptationContent(back, interactive)
    }

    @Composable
    private fun TrackInteraction(interactive: () -> Boolean) {
        if (interactive()) DisposableEffect(Unit) {
            active = true
            session++
            onDispose {
                active = false
                session++
                feedbackToast?.cancel()
                feedbackToast = null
            }
        }
    }

    @Composable
    private fun LayoutAdaptationContent(back: () -> Unit, interactive: () -> Boolean) {
        LaunchedEffect(list) {
            snapshotFlow { search.text.toString() }.drop(1).collect { if (interactive()) list.requestScrollToItem(0) }
        }
        val keyboard = LocalSoftwareKeyboardController.current
        val focusManager = LocalFocusManager.current
        val focusRequester = remember { FocusRequester() }
        var focusSearch by remember { mutableStateOf(false) }
        LaunchedEffect(focusSearch, searching) {
            if (focusSearch && searching && interactive()) {
                focusRequester.requestFocus()
                keyboard?.show()
                focusSearch = false
            }
        }

        val compactEditor = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            && WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val query = search.text.toString().trim().lowercase(Locale.ROOT)
        val prepared = snapshot
        val choices = prepared?.choices.orEmpty()
        val filterStates = choices.takeUnless { filter == AppFilter.ALL }
        val visible = remember(apps, query, filter, filterStates) {
            if (query.isEmpty() && filterStates == null) apps else apps.filter { app ->
                val matchesQuery = query.isEmpty() || app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
                matchesQuery && (filterStates == null ||
                    (filterStates[app.packageName]?.enabled == true) == (filter == AppFilter.ENABLED))
            }
        }
        val labels = prepared?.catalog?.labels.orEmpty()
        val title = getString(R.string.rear_density_title)
        val onBack: () -> Unit = {
            if (interactive()) {
                focusSearch = false
                if (!closeSearch()) back()
            }
        }
        val hasApps = !loading && !failed && apps.isNotEmpty()
        val bulkRunning = DensityBulkOperation.running
        val bulkEnabled = hasApps && !bulkRunning
        val prepareMenu = { keyboard?.hide(); focusManager.clearFocus() }
        AppPageContent(title, onBack, "density_back", scrollState = list, headerContent = { modifier ->
            DensityToolbar(title, modifier, onBack, interactive(), focusRequester,
                openSearch = { searching = true; focusSearch = true },
                prepareMenu = prepareMenu, bulkEnabled = bulkEnabled)
        }) { pageModifier, _ ->
            LazyColumn(pageModifier.testTag("density_app_list"), state = list,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
                if (hasApps) item("scope") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            AppSection(getString(R.string.rear_density_name_order))
                        }
                        DensityFilter(interactive(), prepareMenu)
                    }
                }
                if (loading || failed || visible.isEmpty()) item("status") {
                    Text(getString(if (loading) R.string.rear_density_loading else if (failed) R.string.rear_density_failed else R.string.rear_density_empty),
                        Modifier.padding(horizontal = 14.dp, vertical = 16.dp), fontSize = 14.sp, color = AppPalette.secondary())
                    if (failed) TextButton(getString(R.string.rear_density_retry), { load(refreshCatalog = true) }, minHeight = 48.dp, enabled = interactive())
                } else {
                    itemsIndexed(visible, key = { _, app -> app.packageName }) { index, app ->
                        val choice = choices[app.packageName]
                        val enabled = choice?.enabled == true
                        val dpi = choice?.dpi ?: 0
                        val currentDpi = if (dpi == 0) VirtualCastRequest.DEFAULT_DENSITY_DPI else dpi
                        val identify = (labels[app.label.lowercase(Locale.ROOT)] ?: 0) > 1 ||
                            query.isNotEmpty() && !app.label.contains(query, ignoreCase = true)
                        DensityAppRow(app, app.packageName.takeIf { identify }, currentDpi, enabled, !bulkRunning,
                            first = index == 0, last = index == visible.lastIndex, edit = {
                                if (interactive()) {
                                    editingPackage = app.packageName
                                    draft = currentDpi.toString()
                                    invalid = false
                                }
                            }, toggle = { checked ->
                                if (interactive()) {
                                    RearDensityPreferences.setEnabled(host, app.packageName, checked)
                                    val feedback = if (checked) R.string.rear_density_enabled_next_cast
                                        else R.string.rear_density_disabled_next_cast
                                    showFeedback(getString(feedback, app.label))
                                }
                            })
                    }
                }
            }
        }
        WindowDialog(show = resetOpen && interactive(), title = getString(BulkAction.RESET.label),
            onDismissRequest = { resetOpen = false }) {
            AppDialogDecisionContent(footer = {
                AppActionPair(
                    getString(R.string.rear_density_layout_cancel), { resetOpen = false },
                    getString(R.string.rear_density_bulk_reset_confirm), {
                        resetOpen = false
                        applyBulk(BulkAction.RESET)
                    },
                    secondaryModifier = Modifier.testTag("density_bulk_reset_cancel"),
                    primaryModifier = Modifier.testTag("density_bulk_reset_confirm"),
                    primaryEnabled = bulkEnabled, destructive = true,
                )
            }) {
                Text(getString(R.string.rear_density_bulk_reset_message, apps.size, VirtualCastRequest.DEFAULT_DENSITY_DPI),
                    fontSize = 15.sp, color = AppPalette.text())
            }
        }
        WindowDialog(show = editingPackage != null && interactive(), title = if (compactEditor) null else getString(R.string.rear_density_layout_title),
            onDismissRequest = { editingPackage = null; keyboard?.hide() }) {
            Column(Modifier.fillMaxWidth()
                .heightIn(max = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * if (compactEditor) 1f else .72f }),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!compactEditor) {
                        Text(apps.find { it.packageName == editingPackage }?.label ?: editingPackage.orEmpty(), color = AppPalette.text())
                    }
                    TextField(draft, { draft = it; invalid = false }, label = getString(R.string.rear_density_layout_input),
                        textStyle = MiuixTheme.textStyles.main.copy(color = AppPalette.text()),
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (saveDraft()) keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().testTag("density_dpi_input"))
                    if (invalid) Text(getString(R.string.rear_density_layout_error), color = AppPalette.destructive())
                    if (!compactEditor) {
                        if (editingPackage?.let { choices[it]?.enabled } != true) {
                            Text(getString(R.string.rear_density_layout_off_help), fontSize = 13.sp,
                                color = AppPalette.secondary())
                        }
                        Text(getString(R.string.rear_density_layout_help), fontSize = 13.sp, color = AppPalette.secondary())
                    }
                    TextButton(getString(R.string.rear_density_layout_reset), {
                        editingPackage?.let { RearDensityPreferences.setLayoutDensity(host, it, 0) }
                        editingPackage = null; keyboard?.hide()
                    }, Modifier.fillMaxWidth().testTag("density_dpi_reset"), minHeight = 48.dp,
                        colors = ButtonDefaults.textButtonColors().copy(color = Color.Transparent, textColor = AppPalette.accent()))
                }
                AppActionPair(getString(R.string.rear_density_layout_cancel), { editingPackage = null; keyboard?.hide() },
                    getString(R.string.rear_density_layout_save), { if (saveDraft()) keyboard?.hide() },
                    primaryModifier = Modifier.testTag("density_dpi_save"))
            }
        }
    }

    @Composable
    private fun DensityToolbar(
        title: String, modifier: Modifier, back: () -> Unit, interactive: Boolean,
        focusRequester: FocusRequester, openSearch: () -> Unit,
        prepareMenu: () -> Unit, bulkEnabled: Boolean,
    ) {
        if (searching) {
            Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppBackButton(back, Modifier.testTag("density_back"))
                AppCatalogSearchField(search, getString(R.string.rear_density_search_hint),
                    Modifier.weight(1f).focusRequester(focusRequester).testTag("density_app_search"), interactive)
                DensityMore(interactive, prepareMenu, bulkEnabled)
            }
        } else {
            AppPageHeader(title, back, "density_back", modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DensityToolbarButton(R.drawable.ic_app_catalog_search, getString(R.string.rear_density_search),
                        "density_open_search", interactive, openSearch)
                    DensityMore(interactive, prepareMenu, bulkEnabled)
                }
            }
        }
    }

    @Composable
    private fun DensityMore(interactive: Boolean, prepareMenu: () -> Unit, bulkEnabled: Boolean) {
        var opened by remember { mutableStateOf(false) }
        LaunchedEffect(interactive) { if (!interactive) opened = false }
        Box {
            DensityToolbarButton(R.drawable.ic_density_more, getString(R.string.rear_density_more),
                "density_more", interactive) {
                prepareMenu()
                opened = true
            }
            WindowListPopup(show = interactive && opened,
                popupPositionProvider = ListPopupDefaults.dropdownPositionProvider(),
                alignment = PopupPositionProvider.Align.End, enableWindowDim = false,
                onDismissRequest = { opened = false }, minWidth = 180.dp) {
                Column(Modifier.widthIn(min = 180.dp, max = 280.dp).densityPopupOutline().testTag("density_more_menu")) {
                    BulkAction.entries.forEach { action ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(action.testTag)
                            .clickable(enabled = bulkEnabled, role = Role.Button) {
                                opened = false
                                if (action == BulkAction.RESET) resetOpen = true else applyBulk(action)
                            }.padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(getString(action.label), fontSize = 15.sp, color = when {
                                !bulkEnabled -> AppPalette.secondary()
                                action == BulkAction.RESET -> AppPalette.destructive()
                                else -> AppPalette.text()
                            })
                        }
                    }
                    if (apps.isNotEmpty()) {
                        AppDivider()
                        val message = if (DensityBulkOperation.running) R.string.rear_density_bulk_running
                            else R.string.rear_density_bulk_summary
                        Text(getString(message, apps.size), Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            color = AppPalette.secondary(), fontSize = 12.sp)
                    }
                }
            }
        }
    }

    @Composable
    private fun DensityFilter(interactive: Boolean, prepareMenu: () -> Unit) {
        var opened by remember { mutableStateOf(false) }
        LaunchedEffect(interactive) { if (!interactive) opened = false }
        val label = getString(filter.label)
        val filterDescription = getString(R.string.rear_density_filter)
        Box(contentAlignment = Alignment.CenterEnd) {
            Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("density_filter")
                .semantics {
                    contentDescription = filterDescription
                    stateDescription = label
                }.clickable(enabled = interactive, role = Role.Button) {
                    prepareMenu()
                    opened = true
                }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val color = if (filter == AppFilter.ALL) AppPalette.secondary() else AppPalette.accent()
                Text(label, Modifier.clearAndSetSemantics { }, color = color,
                    fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Icon(painterResource(R.drawable.ic_navigation_forward), null,
                    Modifier.size(12.dp).rotate(90f), color)
            }
            WindowListPopup(show = interactive && opened,
                popupPositionProvider = ListPopupDefaults.dropdownPositionProvider(),
                alignment = PopupPositionProvider.Align.End, enableWindowDim = false,
                onDismissRequest = { opened = false }, minWidth = 48.dp) {
                Column(Modifier.width(IntrinsicSize.Max).densityPopupOutline().selectableGroup()
                    .testTag("density_filter_menu")) {
                    AppFilter.entries.forEach { option ->
                        val selected = filter == option
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .testTag(option.testTag).selectable(selected, role = Role.RadioButton) {
                                opened = false
                                if (!selected) {
                                    filter = option
                                    list.requestScrollToItem(0)
                                }
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(getString(option.label), fontSize = 15.sp,
                                color = if (selected) AppPalette.accent() else AppPalette.text())
                            Box(Modifier.padding(start = 10.dp).size(16.dp), contentAlignment = Alignment.Center) {
                                if (selected) Icon(painterResource(R.drawable.ic_density_selected), null,
                                    Modifier.fillMaxSize(), AppPalette.accent())
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Modifier.densityPopupOutline() =
        border(1.dp, AppPalette.secondary().copy(alpha = .22f), RoundedCornerShape(16.dp))

    @Composable
    private fun DensityToolbarButton(icon: Int, label: String, tag: String, enabled: Boolean, action: () -> Unit) {
        IconButton(onClick = action, modifier = Modifier.size(48.dp).testTag(tag),
            enabled = enabled, backgroundColor = Color.Transparent, minWidth = 48.dp, minHeight = 48.dp) {
            Icon(painterResource(icon), label, Modifier.size(24.dp), AppPalette.text())
        }
    }

    @Composable
    private fun DensityAppRow(
        app: App, packageLabel: String?, dpi: Int, enabled: Boolean, interactive: Boolean,
        first: Boolean, last: Boolean, edit: () -> Unit, toggle: (Boolean) -> Unit,
    ) {
        val shape = RoundedCornerShape(topStart = if (first) 26.dp else 0.dp, topEnd = if (first) 26.dp else 0.dp,
            bottomStart = if (last) 26.dp else 0.dp, bottomEnd = if (last) 26.dp else 0.dp)
        val dpiDescription = getString(R.string.rear_density_layout_value, dpi)
        val editLabel = getString(R.string.rear_density_layout_title)
        Row(Modifier.fillMaxWidth().clip(shape).background(CardDefaults.defaultColors().color)
            .padding(start = 16.dp, end = 8.dp).testTag("density_app_${app.packageName}"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 68.dp).testTag("density_dpi_${app.packageName}")
                .semantics { stateDescription = dpiDescription }
                .clickable(enabled = interactive, role = Role.Button, onClickLabel = editLabel, onClick = edit)
                .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AiRearArtworkIcon(app.component, Modifier.size(40.dp), placeholder = false)
                Column(Modifier.weight(1f)) {
                    Text(app.label, fontSize = 16.sp, color = AppPalette.text())
                    if (packageLabel != null) Text(packageLabel, fontSize = 12.sp, color = AppPalette.secondary())
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(dpi.toString(), Modifier.clearAndSetSemantics { },
                        fontSize = 13.sp, color = AppPalette.secondary(), maxLines = 1, softWrap = false)
                    Icon(painterResource(R.drawable.ic_navigation_forward), null,
                        Modifier.size(14.dp), AppPalette.secondary())
                }
            }
            Box(Modifier.size(48.dp).testTag("density_toggle_${app.packageName}")
                .semantics { contentDescription = app.label }
                .toggleable(enabled, enabled = interactive, role = Role.Switch, onValueChange = toggle),
                contentAlignment = Alignment.Center) {
                Switch(enabled, onCheckedChange = null, enabled = interactive,
                    modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }

    private fun showFeedback(message: String) {
        feedbackToast?.cancel()
        feedbackToast = Toast.makeText(host, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun applyBulk(action: BulkAction) {
        if (loading || failed || apps.isEmpty() || DensityBulkOperation.running) return
        val targets = apps.map { it.packageName }
        DensityBulkOperation.running = true
        val token = session
        val application = host.applicationContext
        worker.execute {
            val result = runCatching {
                when (action) {
                    BulkAction.ENABLE -> RearDensityPreferences.setAllEnabled(application, targets, true)
                    BulkAction.DISABLE -> RearDensityPreferences.setAllEnabled(application, targets, false)
                    BulkAction.RESET -> RearDensityPreferences.resetAll(application, targets)
                }
            }
            mainHandler.post {
                DensityBulkOperation.running = false
                if (!active || token != session || host.isDestroyed || host.isFinishing) return@post
                showFeedback(if (result.isSuccess) getString(R.string.rear_density_bulk_done, targets.size)
                    else getString(R.string.rear_density_bulk_error))
            }
        }
    }

    private fun saveDraft(): Boolean {
        val value = draft.trim().toIntOrNull()
        if (value == null || value !in 72..640) { invalid = true; return false }
        val pkg = editingPackage ?: return false
        RearDensityPreferences.setLayoutDensity(host, pkg, value)
        editingPackage = null
        return true
    }
    private fun load(refreshCatalog: Boolean = false) {
        if (closed) return
        val request = ++generation
        if (snapshot == null) {
            loading = true
            failed = false
        }
        worker.execute {
            val result = runCatching {
                if (refreshCatalog) queriedCatalog = null
                val catalog = queriedCatalog ?: queryCatalog().also { queriedCatalog = it }
                val stored = preferences.all
                val choices = catalog.apps.associate { app ->
                    val enabled = stored[RearDensityPreferences.key(app.packageName)] == true
                    val dpi = RearDensityPreferences.validLayoutDensity(
                        stored[RearDensityPreferences.dpiKey(app.packageName)] as? Int ?: 0,
                    )
                    app.packageName to Choice(enabled, dpi)
                }
                Snapshot(catalog, choices)
            }
            mainHandler.post {
                if (closed || request != generation || host.isDestroyed || host.isFinishing) return@post
                result.onSuccess { snapshot = it }
                failed = result.isFailure && snapshot == null
                loading = false
            }
        }
    }

    private fun queryCatalog(): Catalog {
        val collator = Collator.getInstance(host.resources.configuration.locales[0])
        val manager = host.packageManager
        val apps = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }.filter { it.activityInfo.packageName != host.packageName }
            .map { result ->
                val info = result.activityInfo
                App(info.packageName, manager.getApplicationLabel(info.applicationInfo).toString(),
                    ComponentName(info.packageName, info.name).flattenToString())
            }.sortedWith(compareBy(collator, App::label).thenBy(App::packageName))
        return Catalog(apps, apps.groupingBy { it.label.lowercase(Locale.ROOT) }.eachCount())
    }
    fun save(out: Bundle) {
        out.putString("density_search", search.text.toString())
        out.putBoolean("density_search_open", searching)
        out.putBoolean("density_reset_open", resetOpen)
        out.putInt("density_filter", filter.ordinal)
        out.putString("density_editing_package", editingPackage)
        out.putString("density_dpi_draft", draft)
        out.putBoolean("density_dpi_invalid", invalid)
        out.saveList("density_list", list)
    }
}
