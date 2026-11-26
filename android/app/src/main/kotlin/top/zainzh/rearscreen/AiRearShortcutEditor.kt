package top.zainzh.rearscreen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

@Composable internal fun AiRearShortcutEditor(
    draft: AiRearShortcutDraft,
    apps: List<AiRearApp>,
    loading: Boolean,
    back: () -> Unit,
    limit: Int = AiRearShortcutDraft.LIMIT,
    allowAllApps: Boolean = true,
    openAdd: (() -> Unit)? = null,
    savedList: LazyListState? = null,
    update: (AiRearShortcutDraft) -> Unit,
) {
    val list = savedList ?: rememberLazyListState()
    val density = LocalDensity.current
    val order = remember { AiRearShortcutOrder(gap = 0f) }
    val keys = remember(draft.entries) { draft.entries.map { it.key } }
    LaunchedEffect(keys) { order.retain(keys) }
    KeepShortcutDragInView(order, keys, list)

    val keyboard = LocalSoftwareKeyboardController.current
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val catalog = remember(apps) { apps.associateBy { it.component } }
    val duplicateLabels = remember(apps) { apps.groupingBy { it.label }.eachCount() }
    val configured = remember(draft.entries) { draft.entries.mapTo(HashSet()) { it.component } }
    var addedThisVisit by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val visible = remember(apps, configured, addedThisVisit, query, openAdd == null) {
        if (openAdd != null) return@remember emptyList()
        apps.filter { it.canCast && (it.component !in configured || it.component in addedThisVisit) &&
            (query.isEmpty() || it.label.contains(query, ignoreCase = true) || it.component.contains(query, ignoreCase = true)) }
    }
    val groups = remember(visible) { appLetterGroups(visible, { it.label }, { it.component }) }
    val searchRow = if (allowAllApps) 3 else 2
    val anchors = remember(groups, searchRow) {
        if (groups.needsAppCatalogIndex()) groups.appLetterAnchors(searchRow + 1, includeHeaders = false)
        else emptyMap()
    }
    if (openAdd == null) LaunchedEffect(list, search, searchRow) {
        snapshotFlow { search.text.toString() }.drop(1).collect { list.requestScrollToItem(searchRow) }
    }
    val dragging = order.movingKey != null
    val full = draft.entries.size >= limit
    val grid = draft.grid
    val capacity = grid.visibleShortcutCapacity(limit, reserveAllApps = allowAllApps)
    val assigned = grid.boundShortcutCount(capacity) { catalog[it]?.canCast == true }
    val canParkAnother = allowAllApps && draft.allApps && assigned == capacity && !full

    var searchFocused by remember { mutableStateOf(false) }
    AppPageContent(stringResource(R.string.ai_rear_shortcuts_title), {
        keyboard?.hide()
        back()
    }, "ai_rear_shortcuts_back", scrollState = list, fadeEnabled = !searchFocused && !dragging) { modifier, inset ->
        LazyColumn(modifier.fillMaxSize().shortcutOrderViewport(order, with(density) { inset.toPx() })
                .testTag("ai_rear_shortcuts"), state = list,
            contentPadding = PaddingValues(start = 20.dp, top = if (openAdd == null) inset else inset + 12.dp,
                end = 20.dp, bottom = 24.dp)) {
            if (allowAllApps) item("all_apps") {
                AppCard(Modifier.padding(bottom = 10.dp)) {
                    val hint = if (openAdd == null) R.string.ai_rear_all_apps_hint else R.string.ai_rear_shortcuts_library_hint
                    AppToggle(stringResource(R.string.ai_rear_all_apps), stringResource(hint),
                        checked = draft.allApps, enabled = !dragging,
                        modifier = Modifier.testTag("ai_rear_library"), onChange = { update(draft.withAllApps(it)) })
                }
            }
            item("selected_heading") {
                AppSection(stringResource(R.string.ai_rear_bound_count, assigned, capacity))
            }
            item("ordered") {
                if (draft.entries.isEmpty()) {
                    ShortcutListStatus(if (openAdd == null) R.string.ai_rear_shortcuts_empty
                        else R.string.ai_rear_shortcuts_manage_empty)
                } else {
                    // Keeping at most six rows in one measured group also keeps a grabbed handle alive while scrolling.
                    AppCard {
                        Column(Modifier.fillMaxWidth().shortcutOrderGroup(order)) {
                            val placement = order.placement(keys)
                            draft.entries.forEachIndexed { index, entry ->
                                key(entry.key) {
                                    val app = catalog[entry.component]
                                    val parked = draft.parked(index)
                                    val packageName = entry.component.substringBefore('/')
                                    val name = app?.label ?: packageName
                                    val detail = when {
                                        parked -> stringResource(R.string.ai_rear_shortcut_parked)
                                        !loading && app?.canCast != true -> stringResource(R.string.ai_rear_app_unavailable_short)
                                        (duplicateLabels[name] ?: 0) > 1 -> packageName
                                        else -> null
                                    }
                                    val removeLabel = stringResource(R.string.ai_rear_remove_app, name)
                                    val position = shortcutRowPlacement(order, entry.key, index, placement)
                                        .testTag(if (order.movingKey == entry.key) "ai_rear_dragging_${entry.key}"
                                            else "ai_rear_selected_${entry.key}")
                                    Column(position.background(CardDefaults.defaultColors().color)) {
                                        ShortcutAppRow(entry.component, name, detail, modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                                            muted = parked) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (keys.size > 1) ShortcutDragHandle(order, entry.key, keys, index, name) { key, to ->
                                                    update(draft.move(key, to))
                                                }
                                                IconButton(onClick = { update(draft.remove(entry.key)) }, enabled = !dragging,
                                                    modifier = Modifier.size(48.dp).testTag("ai_rear_remove_${entry.key}")) {
                                                    Icon(painterResource(R.drawable.ic_ai_rear_remove), removeLabel,
                                                        Modifier.size(20.dp), tint = AppPalette.secondary())
                                                }
                                            }
                                        }
                                        if (index < keys.lastIndex) AppDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (openAdd != null) {
                item("add_shortcuts") {
                    if (full) ShortcutListStatus(R.string.ai_rear_shortcuts_full)
                    TextButton(stringResource(R.string.ai_rear_shortcut_add_title), openAdd,
                        Modifier.fillMaxWidth().padding(top = 16.dp).testTag("ai_rear_open_shortcut_add"),
                        minHeight = 48.dp, cornerRadius = 16.dp, enabled = !full && !dragging,
                        colors = ButtonDefaults.textButtonColorsPrimary())
                }
            }
            if (openAdd == null) {
                item("available_search") {
                    Column(Modifier.padding(bottom = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { AppSection(stringResource(R.string.ai_rear_shortcut_add_title)) }
                            AppAlphabetMenu(list, anchors, !dragging)
                        }
                        if (full) ShortcutListStatus(if (allowAllApps) R.string.ai_rear_shortcuts_full else R.string.ai_rear_theme_shortcuts_full)
                        else if (canParkAnother) ShortcutListStatus(R.string.ai_rear_shortcut_can_park)
                        AppCatalogSearchField(search, stringResource(R.string.ai_rear_search_apps),
                            modifier = Modifier.testTag("ai_rear_search").onFocusChanged { searchFocused = it.hasFocus }, interactive = !dragging)
                    }
                }
                if (visible.isEmpty()) item("empty_results") {
                    ShortcutListStatus(if (loading) R.string.ai_rear_list_loading else R.string.ai_rear_shortcuts_no_results)
                }
                appCatalogSections(groups, { "available:${it.component}" }, showLetters = false, inCard = true) { app ->
                    val detail = app.component.substringBefore('/').takeIf {
                        (duplicateLabels[app.label] ?: 0) > 1 ||
                            query.isNotEmpty() && !app.label.contains(query, ignoreCase = true)
                    }
                    val added = app.component in configured
                    val addedText = stringResource(R.string.ai_rear_shortcut_added)
                    val addLabel = stringResource(R.string.ai_rear_add_shortcuts)
                    ShortcutAppRow(app.component, app.label, detail,
                        modifier = Modifier.testTag("ai_rear_available_${app.component}")
                            .semantics { if (added) stateDescription = addedText }
                            .clickable(enabled = !full && !dragging && !added, onClickLabel = addLabel, role = Role.Button) {
                                if (app.component !in addedThisVisit) addedThisVisit = ArrayList(addedThisVisit + app.component)
                                update(draft.add(app.component))
                            }, muted = full && !added) {
                        if (added) Text(addedText, Modifier.clearAndSetSemantics { },
                            fontSize = 12.sp, color = AppPalette.secondary())
                        else if (!full) Icon(painterResource(R.drawable.ic_ai_rear_add), null,
                            Modifier.size(18.dp), AppPalette.accent())
                    }
                }
            }
        }
    }
}

@Composable private fun ShortcutListStatus(label: Int) {
    Text(stringResource(label), Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        fontSize = 13.sp, color = AppPalette.secondary())
}
