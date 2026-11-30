package hook.HyperBackscreen.ui.function

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.PackageListCodec
import hook.HyperBackscreen.ui.components.CardBlock
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.doubleTapSettings(
    wakePackages: String,
    sleepPackages: String,
    onWakeAppsClick: () -> Unit,
    onSleepAppsClick: () -> Unit,
) {
    item(key = "double_tap") {
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            ArrowPreference(
                title = stringResource(R.string.rear_double_tap_wake_section),
                summary = countSummary(PackageListCodec.parse(wakePackages).size),
                onClick = onWakeAppsClick
            )
            ArrowPreference(
                title = stringResource(R.string.rear_double_tap_sleep_section),
                summary = countSummary(PackageListCodec.parse(sleepPackages).size),
                onClick = onSleepAppsClick
            )
        }
    }
}

@Composable
private fun countSummary(count: Int): String = if (count == 0) {
    stringResource(R.string.double_tap_wake_summary_none)
} else {
    pluralStringResource(R.plurals.double_tap_wake_summary_count, count, count)
}
