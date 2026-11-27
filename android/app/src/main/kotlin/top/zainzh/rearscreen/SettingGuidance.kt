package top.zainzh.rearscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet

/** One actionable reason; an unsupported device can explain the limit without an empty link. */
data class SettingRecovery @JvmOverloads constructor(
    val reason: String, val label: String?, val action: Runnable?, val opensControl: Boolean = false,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingRecoveryLine(recovery: SettingRecovery, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val style = MiuixTheme.textStyles.main.copy(fontSize = 13.sp, fontWeight = FontWeight.Normal)
    FlowRow(modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        Text(recovery.reason, style = style, color = AppPalette.secondary())
        val label = recovery.label
        val action = recovery.action
        if (label != null && action != null && interactive) {
            TextButton(label, action::run, Modifier.testTag("setting_recovery_link"),
                minWidth = 48.dp, minHeight = 48.dp, insideMargin = PaddingValues(0.dp), textStyle = style,
                colors = ButtonDefaults.textButtonColors().copy(color = Color.Transparent, textColor = AppPalette.accent()))
        }
    }
}

/** Same bounded, dismissible sheet for a prerequisite switch, choice, or consequential action. */
@Composable
internal fun SettingGuideSheet(show: Boolean, title: String, reason: String, onDismiss: () -> Unit,
    body: @Composable () -> Unit,
) {
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .78f }
    WindowBottomSheet(show = show, onDismissRequest = onDismiss,
        insideMargin = DpSize(20.dp, 0.dp), enableNestedScroll = true) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
            .inactiveInteractionIsolation(!show).navigationBarsPadding()
            .padding(bottom = 8.dp).testTag("setting_guide_sheet"),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, Modifier.semantics { heading() }, fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold, color = AppPalette.text())
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (reason.isNotEmpty()) Text(reason, Modifier.testTag("modal_message"), fontSize = 14.sp,
                    color = AppPalette.secondary())
                body()
            }
        }
    }
}

@Composable
internal fun SettingGuideToggle(title: String, checked: Boolean, modifier: Modifier = Modifier,
    enabled: Boolean = true, onChange: (Boolean) -> Unit,
) {
    AppToggle(title, null, checked, enabled = enabled, modifier = modifier, compact = true, onChange = onChange)
}

@Composable
internal fun SettingGuideDecision(label: String, apply: () -> Unit, cancel: () -> Unit) {
    AppActionPair(stringResource(R.string.ui_cancel), cancel, label, apply,
        secondaryModifier = Modifier.testTag("modal_action_1"), primaryModifier = Modifier.testTag("modal_action_0"))
}
