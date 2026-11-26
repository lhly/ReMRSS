package top.zainzh.rearscreen

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowBottomSheet

private enum class AutomationCommand(val label: Int, val suffix: String, val tag: String) {
    SWITCH(R.string.automation_switch, "switch?current=1", "switch"),
    RETURN(R.string.automation_return, "return?current=1", "return"),
    SCREENSHOT(R.string.automation_screenshot, "screenshot", "screenshot"),
    CONFIG(R.string.automation_config, "config?dpi=300&rotation=0", "config"),
}

@Composable
internal fun AutomationCommandsSheet(show: Boolean, conflict: String, visit: Int, dismiss: () -> Unit) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var copied by remember(visit) { mutableStateOf<AutomationCommand?>(null) }
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    WindowBottomSheet(show = show, onDismissRequest = dismiss, insideMargin = DpSize(20.dp, 0.dp),
        enableNestedScroll = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = windowHeight * .79f)
            .padding(bottom = 12.dp).testTag("automation_sheet")) {
            Text(stringResource(R.string.ui_uri_title), Modifier.padding(bottom = 8.dp).semantics { heading() },
                fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = AppPalette.text())
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (conflict.isNotEmpty()) {
                    Text(conflict, Modifier.padding(bottom = 10.dp).testTag("automation_conflict")
                        .semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 13.sp, color = AppPalette.text())
                    AppDivider()
                }
                AutomationCommand.entries.forEachIndexed { index, command ->
                    if (index != 0) AppDivider()
                    val label = stringResource(command.label)
                    val value = "${BuildConfig.URI_SCHEME}://${command.suffix}"
                    val isCopied = copied == command
                    val feedback = stringResource(if (isCopied) R.string.ui_copied else R.string.automation_copy)
                    val copyLabel = stringResource(R.string.automation_copy_label, label)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppPalette.text())
                            Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = AppPalette.secondary())
                        }
                        TextButton(feedback, {
                            clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
                            copied = command
                        }, Modifier.testTag("automation_copy_${command.tag}").semantics {
                            contentDescription = if (isCopied) "$copyLabel · $feedback" else copyLabel
                            liveRegion = LiveRegionMode.Polite
                        }, enabled = clipboard != null, minHeight = 48.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            colors = ButtonDefaults.textButtonColors().copy(
                                color = AppPalette.accent().copy(alpha = .085f), textColor = AppPalette.accent()))
                    }
                }
            }
        }
    }
}
