package top.zainzh.rearscreen

import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable private fun cameraAreaSummary(resource: Int, profile: RearCameraGapGeometry.Profile?): String {
    val summary = stringResource(resource)
    return if (profile != null && !profile.verified)
        summary + "\n" + stringResource(R.string.camera_area_template_unverified)
    else summary
}

@Composable
internal fun RearCameraAreaSettings(virtual: Boolean, recoverVirtual: () -> Unit, device: String = Build.DEVICE) {
    val context = LocalContext.current
    val preferences = remember(context) { RearCameraGapPreferences.preferences(context) }
    val batteryKey = RearCameraGapPreferences.ENABLED
    val statusKey = RearCameraGapPreferences.STATUS_ENABLED
    var battery by remember(preferences) { mutableStateOf(preferences.getBoolean(batteryKey, false)) }
    var status by remember(preferences) { mutableStateOf(preferences.getBoolean(statusKey, false)) }
    val profile = remember(device) { RearCameraGapGeometry.supported(device) }
    val canUseBattery = BuildConfig.VIRTUAL_CAST_ENABLED && Build.VERSION.SDK_INT >= 33 && profile != null
    val canUseStatus = canUseBattery && RearCameraStatusGeometry.supported(profile)
    DisposableEffect(preferences) {
        val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                batteryKey -> battery = preferences.getBoolean(batteryKey, false)
                statusKey -> status = preferences.getBoolean(statusKey, false)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(changed)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(changed) }
    }
    AppToggle(stringResource(R.string.camera_gap_battery_title),
        cameraAreaSummary(if (canUseBattery) R.string.camera_gap_battery_summary else R.string.camera_gap_battery_unavailable,
            profile.takeIf { canUseBattery }), battery, enabled = canUseBattery,
        onChange = { RearCameraGapPreferences.setEnabled(context, it) })
    AppDivider()
    AppToggle(stringResource(R.string.camera_status_title),
        cameraAreaSummary(if (canUseStatus) R.string.camera_status_summary else R.string.camera_status_unavailable,
            profile.takeIf { canUseStatus }), status, enabled = canUseStatus,
        onChange = { RearCameraGapPreferences.setStatusEnabled(context, it) })
    if (!virtual && ((battery && canUseBattery) || (status && canUseStatus))) {
        SettingRecoveryLine(SettingRecovery(stringResource(R.string.setting_camera_virtual_only),
            stringResource(R.string.setting_enable_virtual), Runnable(recoverVirtual)),
            Modifier.padding(start = 18.dp, end = 18.dp, bottom = 4.dp))
    }
}
