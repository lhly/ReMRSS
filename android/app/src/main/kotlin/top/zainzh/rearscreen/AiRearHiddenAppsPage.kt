package top.zainzh.rearscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text

@Composable internal fun AiRearHiddenAppsPage(
    apps: List<AiRearApp>?, loading: Boolean, back: () -> Unit, retry: () -> Unit,
) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    var hidden by remember(context) { mutableStateOf(AiRearAppCatalog.hiddenPackages(context)) }
    val matches = remember(apps, query) {
        apps.orEmpty().filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
            .distinctBy { it.packageName }
    }
    AppPageContent(stringResource(R.string.ai_rear_hidden_apps), back, "ai_rear_hidden_back",
        scrollState = list) { modifier, bottom ->
        LazyColumn(modifier.testTag("ai_rear_hidden_list"), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item("search") {
                AppCatalogSearchField(search, stringResource(R.string.ai_rear_search_apps),
                    Modifier.testTag("ai_rear_hidden_search"))
            }
            item("scope") { Text(stringResource(R.string.ai_rear_hidden_apps_scope), color = AppPalette.secondary()) }
            when {
                apps == null && loading -> item { Text(stringResource(R.string.ai_rear_loading), color = AppPalette.secondary()) }
                apps == null -> item {
                    AppCard { AppRow(stringResource(R.string.rear_density_retry),
                        stringResource(R.string.rear_density_failed), action = retry) }
                }
                matches.isEmpty() -> item {
                    Text(stringResource(if (query.isEmpty()) R.string.ai_rear_list_empty else R.string.ai_rear_picker_no_match),
                        color = AppPalette.secondary())
                }
                else -> items(matches, key = { it.packageName }) { app ->
                    AppCard {
                        AppToggle(app.label, app.packageName, app.packageName in hidden,
                            modifier = Modifier.testTag("ai_rear_hidden_" + app.packageName)) { checked ->
                            hidden = AiRearAppCatalog.setHidden(context, app.packageName, checked)
                        }
                    }
                }
            }
        }
    }
}
