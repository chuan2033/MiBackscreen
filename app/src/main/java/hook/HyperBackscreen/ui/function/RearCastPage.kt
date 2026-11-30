package hook.HyperBackscreen.ui.function

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.rearCastSettings() {
    item(key = "cast_usage") {
        SmallTitle(
            text = stringResource(R.string.rear_cast_title),
            insideMargin = PaddingValues(16.dp, 8.dp)
        )
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            BasicComponent(
                title = stringResource(R.string.rear_cast_tile_usage_title),
                summary = stringResource(R.string.rear_cast_tile_usage_summary)
            )
            BasicComponent(
                title = stringResource(R.string.rear_cast_panel_usage_title),
                summary = stringResource(R.string.rear_cast_panel_usage_summary)
            )
        }
    }
}
