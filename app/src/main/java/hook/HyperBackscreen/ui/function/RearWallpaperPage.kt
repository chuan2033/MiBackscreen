package hook.HyperBackscreen.ui.function

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.hook.subscreen.AutoWallpaperRotationPolicy
import hook.HyperBackscreen.model.AutoWallpaperInterval
import hook.HyperBackscreen.model.AutoWallpaperOrder
import hook.HyperBackscreen.ui.components.AnimatedPreferenceVisibility
import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.SectionTitle
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.DialogButtonRow
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun RearWallpaperPage(
    autoWallpaperInterval: Int,
    autoWallpaperOrder: AutoWallpaperOrder,
    onAutoWallpaperIntervalChange: (Int) -> Unit,
    onAutoWallpaperOrderChange: (AutoWallpaperOrder) -> Unit,
    disableLongPress: Boolean,
    onDisableLongPressChange: (Boolean) -> Unit,
    removeWallpaperLimit: Boolean,
    onRemoveWallpaperLimitChange: (Boolean) -> Unit,
    fixRearScreenApply: Boolean,
    onFixRearScreenApplyChange: (Boolean) -> Unit,
    rearMedia: RearMediaSwitches,
    onRearMediaChange: (RearMediaSwitch, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var showCustomIntervalDialog by remember { mutableStateOf(false) }
    val customInterval = autoWallpaperInterval.takeIf { minutes ->
        minutes > 0 && AutoWallpaperInterval.entries.none { it.minutes == minutes }
    }
    val customIntervalText = remember(showCustomIntervalDialog) {
        TextFieldState((customInterval ?: 30).toString())
    }

    DetailPageScaffold(title = stringResource(R.string.rear_wallpaper_title), onBack = onBack) {
        item(key = "wallpaper") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    checked = disableLongPress,
                    onCheckedChange = onDisableLongPressChange,
                    title = stringResource(R.string.home_disable_long_press_title)
                )
                AppDropdownPreference(
                    items = AutoWallpaperInterval.entries.map { stringResource(it.labelRes) } +
                        if (customInterval != null) {
                            stringResource(R.string.auto_wallpaper_interval_custom_value, customInterval)
                        } else {
                            stringResource(R.string.auto_wallpaper_interval_custom)
                        },
                    selectedIndex = AutoWallpaperInterval.entries.indexOfFirst {
                        it.minutes == autoWallpaperInterval
                    }.takeIf { it >= 0 } ?: AutoWallpaperInterval.entries.size,
                    title = stringResource(R.string.auto_wallpaper_interval_title),
                    onSelectedIndexChange = { index ->
                        if (index == AutoWallpaperInterval.entries.size) {
                            showCustomIntervalDialog = true
                        } else {
                            AutoWallpaperInterval.entries.getOrNull(index)
                                ?.let { onAutoWallpaperIntervalChange(it.minutes) }
                        }
                    }
                )
                AnimatedPreferenceVisibility(
                    visible = autoWallpaperInterval != 0
                ) {
                    AppDropdownPreference(
                        items = AutoWallpaperOrder.entries.map { stringResource(it.labelRes) },
                        selectedIndex = autoWallpaperOrder.ordinal,
                        title = stringResource(R.string.auto_wallpaper_order_title),
                        onSelectedIndexChange = { index ->
                            AutoWallpaperOrder.entries.getOrNull(index)
                                ?.let(onAutoWallpaperOrderChange)
                        }
                    )
                }
                SwitchPreference(
                    checked = removeWallpaperLimit,
                    onCheckedChange = onRemoveWallpaperLimitChange,
                    title = stringResource(R.string.home_remove_wallpaper_limit_title)
                )
                SwitchPreference(
                    checked = fixRearScreenApply,
                    onCheckedChange = onFixRearScreenApplyChange,
                    title = stringResource(R.string.home_fix_apply_title)
                )
            }
        }
        item(key = "video_wallpaper") {
            SectionTitle(text = stringResource(R.string.video_wallpaper_title))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    checked = rearMedia.videoResume,
                    onCheckedChange = { onRearMediaChange(RearMediaSwitch.VIDEO_RESUME, it) },
                    title = stringResource(R.string.rear_video_resume_title)
                )
                SwitchPreference(
                    checked = rearMedia.videoUnlockLimits,
                    onCheckedChange = { onRearMediaChange(RearMediaSwitch.VIDEO_UNLOCK_LIMITS, it) },
                    title = stringResource(R.string.rear_video_unlock_limits_title),
                    summary = stringResource(R.string.rear_video_unlock_limits_summary)
                )
                SwitchPreference(
                    checked = rearMedia.videoKeepAudio,
                    onCheckedChange = { onRearMediaChange(RearMediaSwitch.VIDEO_KEEP_AUDIO, it) },
                    title = stringResource(R.string.rear_video_keep_audio_title),
                    summary = stringResource(R.string.rear_video_keep_audio_summary)
                )
            }
        }
    }
    AppDialog(
        show = showCustomIntervalDialog,
        title = stringResource(R.string.auto_wallpaper_interval_custom_title),
        summary = stringResource(R.string.auto_wallpaper_interval_custom_summary,
            AutoWallpaperRotationPolicy.MAX_INTERVAL_MINUTES),
        onDismissRequest = { showCustomIntervalDialog = false },
    ) {
        val minutes = customIntervalText.text.toString().toIntOrNull()
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassTextField(
                state = customIntervalText,
                modifier = Modifier.fillMaxWidth(),
            )
            DialogButtonRow(
                modifier = Modifier.padding(top = 12.dp),
                secondaryText = stringResource(R.string.common_cancel),
                onSecondary = { showCustomIntervalDialog = false },
                primaryText = stringResource(R.string.common_confirm),
                primaryEnabled = minutes != null && minutes in 1..AutoWallpaperRotationPolicy.MAX_INTERVAL_MINUTES,
                onPrimary = {
                    minutes?.let(onAutoWallpaperIntervalChange)
                    showCustomIntervalDialog = false
                },
            )
        }
    }
}
