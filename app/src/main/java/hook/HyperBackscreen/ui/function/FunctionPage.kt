package hook.HyperBackscreen.ui.function

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.R
import hook.HyperBackscreen.batteryring.BatteryRingGeometry
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.navigation.HomeRoute
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun FunctionPage(
    enable18ProFeatures: Boolean,
    native18ProFeatures: Boolean,
    onEnable18ProFeaturesChange: (Boolean) -> Unit,
    onOpen: (HomeRoute) -> Unit,
) {
    Column {
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            // 系统已原生支持时模块不再解锁：开关显示为关闭并置灰，保存的值留给旧系统使用。
            SwitchPreference(
                checked = enable18ProFeatures && !native18ProFeatures,
                onCheckedChange = onEnable18ProFeaturesChange,
                title = stringResource(R.string.home_enable_18_pro_features_title),
                summary = if (native18ProFeatures) {
                    stringResource(R.string.home_enable_18_pro_features_native_summary)
                } else {
                    null
                },
                enabled = !native18ProFeatures
            )
        }
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            ArrowPreference(
                title = stringResource(R.string.rear_screen_timing_title),
                onClick = { onOpen(HomeRoute.RearScreenTiming) }
            )
            ArrowPreference(
                title = stringResource(R.string.rear_wallpaper_title),
                onClick = { onOpen(HomeRoute.RearWallpaper) }
            )
            ArrowPreference(
                title = stringResource(R.string.rear_content_title),
                summary = stringResource(R.string.rear_content_summary),
                onClick = { onOpen(HomeRoute.RearContent) }
            )
            ArrowPreference(
                title = stringResource(R.string.rear_apps_title),
                summary = stringResource(R.string.rear_apps_summary),
                onClick = { onOpen(HomeRoute.RearDesktop) }
            )
            if (BatteryRingGeometry.isCalibratedDevice(Build.DEVICE)) {
                ArrowPreference(
                    title = stringResource(R.string.function_battery_color_title),
                    onClick = { onOpen(HomeRoute.BatteryColor) }
                )
            }
        }
    }
}

