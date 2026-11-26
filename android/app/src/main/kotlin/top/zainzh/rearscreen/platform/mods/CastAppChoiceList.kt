package top.zainzh.rearscreen.platform.mods

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.zainzh.rearscreen.AiRearArtworkIcon
import top.zainzh.rearscreen.AiRearArtworkScope
import top.zainzh.rearscreen.AppCatalogIndexLayout
import top.zainzh.rearscreen.AppCatalogRow
import top.zainzh.rearscreen.AppPalette
import top.zainzh.rearscreen.PageFrame
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.appCatalogSections
import top.zainzh.rearscreen.appLetterAnchors
import top.zainzh.rearscreen.appLetterGroups
import top.zainzh.rearscreen.needsAppCatalogIndex
import java.util.Locale

/** Shared presentation only: the two callers retain their task identities and confirmation paths. */
@Composable
internal fun <T> CastAppChoiceList(
    choices: List<T>, name: (T) -> String, packageName: (T) -> String, identity: (T) -> String,
    artwork: (T) -> String,
    listTag: String, backTag: String, status: String?, interactive: Boolean, error: String? = null,
    choose: (T) -> Unit, cancel: () -> Unit,
    samePackageDetail: (@Composable (T) -> String)? = null,
) {
    val list = rememberLazyListState()
    val groups = remember(choices) { appLetterGroups(choices, name, identity) }
    val repeatedNames = remember(choices) { choices.groupingBy { name(it).lowercase(Locale.ROOT) }.eachCount() }
    val repeatedPackages = remember(choices) {
        choices.groupingBy { name(it).lowercase(Locale.ROOT) to packageName(it) }.eachCount()
    }
    val showLetters = groups.needsAppCatalogIndex()
    val feedback = error ?: status?.takeIf(String::isNotBlank)
    val anchors = remember(groups, showLetters, feedback != null) {
        if (showLetters) groups.appLetterAnchors(firstRow = if (feedback == null) 0 else 1) else emptyMap()
    }
    PageFrame(stringResource(R.string.app_catalog_choose_main_target), cancel, backTag, scrollState = list) { modifier, inset ->
        AiRearArtworkScope {
            AppCatalogIndexLayout(modifier, list, anchors, interactive) { endPadding ->
                LazyColumn(Modifier.fillMaxSize().testTag(listTag), state = list,
                    contentPadding = PaddingValues(start = 20.dp, top = inset, end = endPadding, bottom = 20.dp)) {
                    if (feedback != null) item("status") {
                        Text(feedback, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            fontSize = 13.sp, color = if (error == null) AppPalette.secondary() else AppPalette.destructive())
                    }
                    appCatalogSections(groups, identity, showLetters, inCard = true) { choice ->
                        val label = name(choice)
                        val nameKey = label.lowercase(Locale.ROOT)
                        val pkg = packageName(choice)
                        val detail = when {
                            (repeatedPackages[nameKey to pkg] ?: 0) > 1 && samePackageDetail != null -> samePackageDetail(choice)
                            (repeatedNames[nameKey] ?: 0) > 1 -> pkg
                            else -> null
                        }
                        AppCatalogRow(label, detail,
                            icon = { AiRearArtworkIcon(artwork(choice), Modifier.size(32.dp), allowPackageIcon = true) },
                            modifier = Modifier.clickable(enabled = interactive, role = Role.Button) { choose(choice) })
                    }
                }
            }
        }
    }
}
