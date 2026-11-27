package top.zainzh.rearscreen

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.window.WindowListPopup

internal enum class AppAnimationSpeed(val label: Int, val durationFactor: Float, val settleStiffness: Float) {
    ELEGANT(R.string.app_animation_elegant, 1.15f, 360f),
    BALANCED(R.string.app_animation_balanced, 1f, 400f),
    FAST(R.string.app_animation_fast, .64f, 1000f),
}

internal const val ANIMATION_SPEED_KEY = "app_animation_speed"

internal fun animationPrefs(context: Context) = context.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
internal fun readAnimationSpeed(prefs: SharedPreferences) =
    AppAnimationSpeed.entries.firstOrNull { it.name == prefs.getString(ANIMATION_SPEED_KEY, null) } ?: AppAnimationSpeed.BALANCED

@Composable
internal fun observeAppAnimationSpeed(): AppAnimationSpeed {
    val context = LocalContext.current
    val preferences = remember(context) { animationPrefs(context) }
    var speed by remember(preferences) { mutableStateOf(readAnimationSpeed(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == ANIMATION_SPEED_KEY) speed = readAnimationSpeed(prefs)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        speed = readAnimationSpeed(preferences)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return speed
}

@Composable
internal fun AppAnimationSpeedRow() {
    val speed = observeAppAnimationSpeed()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        AppRow(stringResource(R.string.app_animation_speed), null, Modifier.testTag("app_animation_speed"),
            action = { open = true }, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(speed.label), color = AppPalette.secondary(), fontSize = 14.sp)
                    Icon(painterResource(R.drawable.ic_navigation_forward), null,
                        Modifier.size(12.dp).rotate(90f), AppPalette.secondary())
                }
            })
        WindowListPopup(show = open, popupPositionProvider = ListPopupDefaults.dropdownPositionProvider(),
            alignment = PopupPositionProvider.Align.End, enableWindowDim = false,
            onDismissRequest = { open = false }, minWidth = 48.dp) {
            Column(Modifier.width(IntrinsicSize.Max).selectableGroup()
                .border(1.dp, AppPalette.secondary().copy(alpha = .22f), RoundedCornerShape(16.dp))) {
                AppAnimationSpeed.entries.forEach { option ->
                    val selected = speed == option
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("app_animation_${option.name.lowercase()}")
                        .selectable(selected, role = Role.RadioButton) {
                            open = false
                            if (option != speed) animationPrefs(context).edit()
                                .putString(ANIMATION_SPEED_KEY, option.name).apply()
                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(option.label), fontSize = 15.sp,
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
