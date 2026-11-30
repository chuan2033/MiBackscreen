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
                SwitchPreference(
                    checked = faceEnrollmentCompat,
                    onCheckedChange = onFaceEnrollmentCompatChange,
                    title = stringResource(R.string.face_enrollment_compat_title),
                    summary = stringResource(R.string.face_enrollment_compat_summary)
                )
            }
        }
        rearMusicSettings(musicWidgetWhitelistPackages, rearMedia, onRearMediaChange, onWhitelistClick)
        item(key = "notifications") { RearLiveUpdateSettings() }
        item(key = "widgets") { RearWidgetSettings(onAddWidget) }
    }
}
