package hook.HyperBackscreen.ui.function

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun RearContentPage(
    removeAppCardLimit: Boolean,
    onRemoveAppCardLimitChange: (Boolean) -> Unit,
    musicWidgetWhitelistPackages: String,
    rearMedia: RearMediaSwitches,
    onRearMediaChange: (RearMediaSwitch, Boolean) -> Unit,
    onWhitelistClick: () -> Unit,
    disableRearScreenCover: Boolean,
    onDisableRearScreenCoverChange: (Boolean) -> Unit,
    faceEnrollmentCompat: Boolean,
    native18ProFeatures: Boolean,
    onFaceEnrollmentCompatChange: (Boolean) -> Unit,
    onAddWidget: () -> Unit,
    onBack: () -> Unit,
) {
    DetailPageScaffold(title = stringResource(R.string.rear_content_title), onBack = onBack) {
        item(key = "content_options") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    checked = removeAppCardLimit,
                    onCheckedChange = onRemoveAppCardLimitChange,
                    title = stringResource(R.string.home_remove_app_card_limit_title)
                )
                SwitchPreference(
                    checked = disableRearScreenCover,
                    onCheckedChange = onDisableRearScreenCoverChange,
                    title = stringResource(R.string.config_disable_rear_cover_title)
                )
                // 系统已原生支持 18 Pro 背屏功能时，AI 伙伴的人脸检查由系统自己读到录入数，开关置灰。
                SwitchPreference(
                    checked = faceEnrollmentCompat && !native18ProFeatures,
                    onCheckedChange = onFaceEnrollmentCompatChange,
                    title = stringResource(R.string.face_enrollment_compat_title),
                    summary = stringResource(
                        if (native18ProFeatures) R.string.home_enable_18_pro_features_native_summary
                        else R.string.face_enrollment_compat_summary
                    ),
                    enabled = !native18ProFeatures
                )
            }
        }
        rearMusicSettings(musicWidgetWhitelistPackages, rearMedia, onRearMediaChange, onWhitelistClick)
        item(key = "notifications") { RearLiveUpdateSettings() }
        item(key = "widgets") { RearWidgetSettings(onAddWidget) }
    }
}
