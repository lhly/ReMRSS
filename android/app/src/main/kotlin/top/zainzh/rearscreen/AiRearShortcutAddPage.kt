package top.zainzh.rearscreen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowBottomSheet

@Composable
internal fun AiRearShortcutAddPage(
    draft: AiRearShortcutDraft,
    apps: List<AiRearApp>,
    loading: Boolean,
    back: () -> Unit,
    onAdd: (String) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val configured = remember(draft.entries) { draft.entries.map { it.component }.toSet() }
    // Added rows stay in place for feedback while the user continues through this visit.
    val alreadyPresent = rememberSaveable { ArrayList(configured) }
    val excluded = remember(alreadyPresent) { alreadyPresent.toSet() }
    val groups = remember(apps, excluded, query) {
        val visible = apps.filter { app ->
            app.canCast && app.component !in excluded &&
                (query.isEmpty() || app.label.contains(query, ignoreCase = true) ||
                    app.component.contains(query, ignoreCase = true))
        }
        appLetterGroups(visible, AiRearApp::label, AiRearApp::component)
    }
    val duplicates = remember(apps) { apps.groupingBy(AiRearApp::label).eachCount() }
    val anchors = remember(groups) { groups.appLetterAnchors() }
    LaunchedEffect(list, search) {
        snapshotFlow { search.text.toString() }.drop(1).collect { list.requestScrollToItem(0) }
    }
    val full = draft.full
    val countText = stringResource(R.string.ai_rear_shortcut_add_count, draft.entries.size, AiRearShortcutDraft.LIMIT)
    val addedText = stringResource(R.string.ai_rear_shortcut_added)
    val addAction = stringResource(R.string.ai_rear_shortcut_add_title)
    AppPageContent(addAction, { keyboard?.hide(); back() }, "ai_rear_shortcut_add_back",
        fadeEnabled = false) { modifier, _ ->
        Column(modifier.testTag("ai_rear_shortcut_add_page")) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 2.dp)) {
                AppCatalogSearchField(search, stringResource(R.string.ai_rear_search_apps),
                    modifier = Modifier.testTag("ai_rear_search"))
                Text(if (full) stringResource(R.string.ai_rear_shortcuts_full) else countText,
                    Modifier.padding(start = 2.dp, top = 9.dp, bottom = 4.dp).testTag("ai_rear_shortcut_add_status")
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp, color = AppPalette.secondary())
                if (!full && draft.allApps && draft.entries.size >= AiRearShortcutDraft.LIMIT - 1) {
                    Text(stringResource(R.string.ai_rear_shortcut_can_park),
                        Modifier.padding(start = 2.dp, bottom = 4.dp), fontSize = 13.sp, color = AppPalette.secondary())
                }
            }
            AppCatalogIndexLayout(Modifier.weight(1f).fillMaxWidth(), list, anchors) { endPadding ->
                LazyColumn(Modifier.fillMaxSize().testTag("ai_rear_shortcut_add_list"), state = list,
                    contentPadding = PaddingValues(start = 20.dp, end = endPadding, bottom = 20.dp)) {
                    if (groups.isEmpty()) item("empty") {
                        Text(stringResource(if (loading) R.string.ai_rear_list_loading else R.string.ai_rear_shortcuts_no_results),
                            Modifier.padding(vertical = 20.dp), fontSize = 14.sp, color = AppPalette.secondary())
                    }
                    appCatalogSections(groups, { "available:${it.component}" }) { app ->
                        val added = app.component in configured
                        val detail = app.component.substringBefore('/').takeIf {
                            (duplicates[app.label] ?: 0) > 1 ||
                                query.isNotEmpty() && !app.label.contains(query, ignoreCase = true)
                        }
                        ShortcutAppRow(app.component, app.label, detail,
                            Modifier.testTag("ai_rear_available_${app.component}")
                                .semantics { if (added) stateDescription = addedText }
                                .clickable(enabled = !full && !added, onClickLabel = addAction, role = Role.Button) {
                                    onAdd(app.component)
                                }.padding(end = 4.dp),
                            muted = full && !added) {
                            if (added) Text(addedText, Modifier.clearAndSetSemantics { },
                                fontSize = 12.sp, color = AppPalette.secondary())
                        }
                    }
                }
            }
        }
    }
}

/** Prepared with the launcher app directory, before the sheet is opened. */
internal class AiRearShortcutPickerCatalog(apps: List<AiRearApp>) {
    val ordered = appLetterGroups(apps, AiRearApp::label, AiRearApp::component).flatMap { it.apps }
    val labelCounts = apps.groupingBy(AiRearApp::label).eachCount()
}

@Composable
internal fun AiRearShortcutPickerSheet(
    show: Boolean,
    replacing: Boolean,
    draft: AiRearShortcutDraft,
    catalog: AiRearShortcutPickerCatalog?,
    loading: Boolean,
    dismiss: () -> Unit,
    choose: (String) -> Unit,
) {
    val title = stringResource(if (replacing) R.string.ai_rear_change_app else R.string.ai_rear_shortcut_add_title)
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = windowHeight < 500.dp
    var showSystem by rememberSaveable { mutableStateOf(false) }
    WindowBottomSheet(show = show, onDismissRequest = dismiss,
        insideMargin = DpSize(20.dp, 0.dp), enableNestedScroll = true) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focusManager = LocalFocusManager.current
        val finishSearch: () -> Unit = {
            focusManager.clearFocus()
            keyboard?.hide()
        }
        val close = { finishSearch(); dismiss() }
        val list = rememberLazyListState()
        val search = rememberTextFieldState()
        val query = search.text.toString().trim()
        val configured = remember(draft.entries) { draft.entries.map { it.component }.toSet() }
        val sorted = catalog?.ordered.orEmpty()
        val results = remember(sorted, configured, replacing, showSystem, query) {
            sorted.filter { app ->
                val checked = app.component in configured
                val eligible = if (replacing) app.canCast && !checked
                    else checked || app.canCast && (showSystem || !app.isSystem)
                eligible && (query.isEmpty() || app.label.contains(query, ignoreCase = true) ||
                    app.component.contains(query, ignoreCase = true))
            }
        }
        val duplicates = catalog?.labelCounts.orEmpty()
        LaunchedEffect(list, search) {
            snapshotFlow { search.text.toString() to showSystem }.drop(1).collect { list.requestScrollToItem(0) }
        }
        val full = !replacing && draft.full
        val searchLabel = stringResource(R.string.ai_rear_search_apps)
        val modeControl: @Composable () -> Unit = {
            if (replacing) {
                TextButton(stringResource(R.string.ai_rear_picker_done), close,
                    Modifier.testTag("ai_rear_picker_done"), minHeight = 48.dp,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp))
            } else {
                Row(Modifier.heightIn(min = 48.dp).testTag("ai_rear_picker_system_apps")
                    .toggleable(showSystem, role = Role.Switch, onValueChange = { showSystem = it }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ui_system_apps), fontSize = 13.sp, color = AppPalette.text())
                    Switch(showSystem, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
        val sheetHeight = windowHeight * if (windowHeight < 360.dp) .90f else .78f
        BoxWithConstraints(Modifier.fillMaxWidth().height(sheetHeight)) {
            val stackControls = compact && maxWidth < 300.dp * LocalDensity.current.fontScale
            Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("ai_rear_picker_sheet")) {
                if (stackControls) {
                    AppCatalogSearchField(search, searchLabel, modifier = Modifier.fillMaxWidth().testTag("ai_rear_search"),
                        onSearch = finishSearch)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { modeControl() }
                } else {
                    Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (compact) {
                            AppCatalogSearchField(search, searchLabel, modifier = Modifier.weight(1f).testTag("ai_rear_search"),
                                onSearch = finishSearch)
                        } else {
                            Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold, color = AppPalette.text())
                        }
                        modeControl()
                    }
                    if (!compact) AppCatalogSearchField(search, searchLabel, modifier = Modifier.testTag("ai_rear_search"),
                        onSearch = finishSearch)
                }
                val status = when {
                    full -> stringResource(R.string.ai_rear_capacity_reached)
                    !replacing && draft.allApps && draft.entries.size == AiRearShortcutDraft.LIMIT - 1 ->
                        stringResource(R.string.ai_rear_shortcut_can_park)
                    else -> null
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("ai_rear_picker_list"), state = list,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
                    if (results.isEmpty()) item("empty") {
                        val message = when {
                            loading -> R.string.ai_rear_list_loading
                            replacing -> R.string.ai_rear_shortcuts_no_results
                            else -> R.string.ai_rear_picker_no_match
                        }
                        Text(stringResource(message),
                            Modifier.padding(vertical = 16.dp), fontSize = 14.sp, color = AppPalette.secondary())
                    }
                    appCatalogCard(results, { it.component }) { app ->
                        val checked = app.component in configured
                        val enabled = replacing || checked || !full
                        val detail = app.component.substringBefore('/').takeIf {
                            (duplicates[app.label] ?: 0) > 1 ||
                                query.isNotEmpty() && !app.label.contains(query, ignoreCase = true)
                        }
                        val row = Modifier.testTag("ai_rear_available_${app.component}")
                        if (replacing) {
                            ShortcutAppRow(app.component, app.label, detail,
                                row.clickable(onClickLabel = title, role = Role.Button) {
                                    keyboard?.hide()
                                    choose(app.component)
                                })
                        } else {
                            ShortcutAppRow(app.component, app.label, detail,
                                row.toggleable(checked, enabled = enabled, role = Role.Checkbox,
                                    onValueChange = { choose(app.component) }),
                                muted = !enabled,
                                leading = {
                                    Checkbox(if (checked) ToggleableState.On else ToggleableState.Off,
                                        onClick = null, enabled = enabled, modifier = Modifier.clearAndSetSemantics { })
                                })
                        }
                    }
                }
                if (status != null && !compact) {
                    Text(status, Modifier.padding(start = 2.dp, bottom = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 13.sp, color = AppPalette.secondary())
                }
            }
        }
    }
}

/** App name and artwork align the same way in the ordered list and the picker. */
@Composable
internal fun ShortcutAppRow(
    component: String, name: String, detail: String?, modifier: Modifier = Modifier, muted: Boolean = false,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    AppCatalogRow(name, detail, modifier, muted = muted, leading = leading, icon = {
        AiRearArtworkIcon(component, Modifier.fillMaxSize().alpha(if (muted) .55f else 1f), placeholder = false)
    }, trailing = trailing)
}
