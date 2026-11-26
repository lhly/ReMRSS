package top.zainzh.rearscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Flat app row; only the caller's real action gets a control. */
@Composable internal fun AppCatalogRow(
    name: String,
    detail: String?,
    modifier: Modifier = Modifier,
    labelModifier: Modifier = Modifier,
    labelChevron: Boolean = false,
    muted: Boolean = false,
    leading: @Composable () -> Unit = {},
    icon: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().then(modifier).heightIn(min = 52.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        leading()
        if (icon != null) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { icon() }
        Row(Modifier.weight(1f).then(labelModifier), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 16.sp, color = if (muted) AppPalette.secondary() else AppPalette.text())
                if (!detail.isNullOrEmpty() && detail != name) Text(detail, fontSize = 12.sp, color = AppPalette.secondary())
            }
            if (labelChevron) Icon(painterResource(R.drawable.ic_navigation_forward), null,
                Modifier.size(16.dp), AppPalette.secondary())
        }
        trailing()
    }
}

@Composable internal fun AppCatalogSearchField(
    input: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    onSearch: (() -> Unit)? = null,
) {
    TextField(state = input, label = label, lineLimits = TextFieldLineLimits.SingleLine, readOnly = !interactive,
        modifier = modifier.fillMaxWidth().then(if (interactive) Modifier else Modifier.focusProperties { canFocus = false }),
        colors = TextFieldDefaults.textFieldColors(labelColor = AppPalette.secondary()),
        textStyle = MiuixTheme.textStyles.main.copy(color = AppPalette.text()),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text,
            imeAction = if (onSearch == null) ImeAction.Default else ImeAction.Search),
        onKeyboardAction = onSearch?.let { KeyboardActionHandler { it() } },
        leadingIcon = {
            Icon(painterResource(R.drawable.ic_app_catalog_search), null,
                Modifier.padding(start = 14.dp, end = 8.dp).size(20.dp), AppPalette.secondary())
        })
}
