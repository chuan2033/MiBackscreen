package hook.HyperBackscreen.ui.function

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.bridge.RearCastClient
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearCastPolicy
import hook.HyperBackscreen.common.RearDesktopPolicy
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.SectionTitle
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.recorder.RearRecordControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun RearDesktopPage(onRearScreenTimingClick: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val feedback = LocalUiFeedback.current
    val scope = rememberCoroutineScope()
    var density by remember { mutableIntStateOf(PrefsBridge.readRearDesktopDensityForUi(context)) }
    var castDensity by remember { mutableStateOf(PrefsBridge.readRearCastDensityForUi(context)) }
    var avoidCamera by remember { mutableStateOf(PrefsBridge.readRearAvoidCameraForUi(context)) }
    var resetting by remember { mutableStateOf(false) }

    DetailPageScaffold(
        title = stringResource(R.string.rear_apps_title),
        onBack = onBack,
        topSpacing = 0.dp,
    ) {
        item(key = "density") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                val labels = RearDesktopPolicy.DENSITY_OPTIONS.map { densityLabel(context, it) }
                AppDropdownPreference(
                    items = labels,
                    selectedIndex = RearDesktopPolicy.DENSITY_OPTIONS.indexOf(density).coerceAtLeast(0),
                    title = stringResource(R.string.rear_desktop_density_title),
                    summary = stringResource(R.string.rear_desktop_density_summary),
                    onSelectedIndexChange = { index ->
                        val value = RearDesktopPolicy.DENSITY_OPTIONS.getOrNull(index) ?: return@AppDropdownPreference
                        density = value
                        scope.launch {
                            val synced = withContext(Dispatchers.IO) {
                                PrefsBridge.writeRearDesktopDensityFromUi(context, value)
                            }
                            if (synced) {
                                refreshSessionDensity(context)
                            } else {
                                feedback?.show(resources.getString(R.string.rear_desktop_density_pending))
                            }
                        }
                    }
                )
                SwitchPreference(
                    checked = castDensity,
                    onCheckedChange = { enabled ->
                        castDensity = enabled
                        scope.launch {
                            val synced = withContext(Dispatchers.IO) {
                                PrefsBridge.writeRearCastDensityFromUi(context, enabled)
                            }
                            if (synced) {
                                refreshSessionDensity(context)
                            } else {
                                feedback?.show(resources.getString(R.string.rear_desktop_density_pending))
                            }
                        }
                    },
                    title = stringResource(R.string.rear_cast_density_title),
                    summary = stringResource(R.string.rear_cast_density_summary)
                )
                SwitchPreference(
                    checked = avoidCamera,
                    onCheckedChange = { enabled ->
                        avoidCamera = enabled
                        scope.launch {
                            val synced = withContext(Dispatchers.IO) {
                                PrefsBridge.writeRearAvoidCameraFromUi(context, enabled)
                            }
                            if (!synced) feedback?.show(resources.getString(R.string.rear_desktop_density_pending))
                        }
                    },
                    title = stringResource(R.string.rear_avoid_camera_title),
                    summary = stringResource(R.string.rear_avoid_camera_summary)
                )
                // 与背屏录屏同样的排版：标题、说明，下面一个整行按钮；会结束背屏上的应用并重启背屏中心，按钮用错误色。
                BasicComponent(
                    title = stringResource(R.string.rear_display_reset_title),
                    summary = stringResource(R.string.rear_display_reset_summary),
                    bottomAction = {
                        Button(
                            onClick = {
                                if (!resetting) {
                                    resetting = true
                                    resetRearDisplay(context) { message ->
                                        resetting = false
                                        feedback?.show(message)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(48.dp),
                            enabled = !resetting,
                            colors = ButtonDefaults.buttonColors(
                                color = MiuixTheme.colorScheme.error,
                                contentColor = MiuixTheme.colorScheme.onError
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.rear_display_reset_action),
                                color = MiuixTheme.colorScheme.onError
                            )
                        }
                    }
                )
                ArrowPreference(
                    title = stringResource(R.string.rear_screen_timing_title),
                    onClick = onRearScreenTimingClick
                )
            }
        }
        rearCastSettings()
        item(key = "recording") {
            SectionTitle(text = stringResource(R.string.rear_record_title))
            RearRecordControls()
        }
    }
}

/**
 * 档位或「投到背屏时也调整密度」已同步到远程偏好：请 system_server 为正在显示的会话或投放重新读取。
 * 两者都没有时系统回报 NO_SESSION。
 */
private fun refreshSessionDensity(context: Context) {
    RearCastClient.send(context.applicationContext, Constants.REAR_CAST_OP_DENSITY_REFRESH, Bundle(),
        RearCastClient.ResultCallback { outcome, _, _ ->
            Log.d(Constants.LOG_TAG, "Rear desktop density refresh -> $outcome")
        })
}

/**
 * 请 system_server 恢复背屏官方密度：结束背屏上的会话与投放，清除背屏强制密度，重启背屏中心。
 * [onResult] 在主线程收到要提示给用户的文字。
 */
private fun resetRearDisplay(context: Context, onResult: (String) -> Unit) {
    val app = context.applicationContext
    RearCastClient.send(app, Constants.REAR_CAST_OP_DISPLAY_RESET, Bundle(),
        RearCastClient.ResultCallback { outcome, _, _ ->
            Log.i(Constants.LOG_TAG, "Rear display reset -> $outcome")
            val message = when (outcome) {
                RearCastPolicy.Outcome.DONE -> R.string.rear_display_reset_done
                RearCastPolicy.Outcome.NOT_ACTIVE -> R.string.rear_cast_not_active
                RearCastPolicy.Outcome.TIMEOUT -> R.string.rear_cast_timeout
                RearCastPolicy.Outcome.DENIED -> R.string.rear_cast_denied
                RearCastPolicy.Outcome.API_UNAVAILABLE -> R.string.rear_cast_api_unavailable
                else -> R.string.rear_display_reset_failed
            }
            onResult(app.getString(message))
        })
}

private fun densityLabel(context: Context, density: Int): String =
    if (density == RearDesktopPolicy.DENSITY_UNCHANGED) {
        context.getString(R.string.rear_desktop_density_unchanged)
    } else {
        context.getString(R.string.rear_desktop_density_value, density)
    }
