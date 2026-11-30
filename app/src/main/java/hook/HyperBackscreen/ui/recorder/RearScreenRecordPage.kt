package hook.HyperBackscreen.ui.recorder

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun RearScreenRecordPage(onBack: () -> Unit) {
    DetailPageScaffold(title = stringResource(R.string.rear_record_title), onBack = onBack) {
        item { RearRecordControls() }
    }
}

@Composable
internal fun RearRecordControls() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val feedback = LocalUiFeedback.current
    val state by RearScreenRecorder.state.collectAsState()
    // 录制通知（计时 + 停止按钮）需要通知权限。首次点「开始录屏」先弹权限框，用户选完再开始录；
    // 不给也照样录，只是通知栏里看不到，可以用磁贴停止。永久拒绝后系统不再弹框，回调直接返回，同样开始录。
    fun startRecording() {
        if (!RearRecordService.start(context)) feedback?.show(resources.getString(R.string.rear_record_failed_start))
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        startRecording()
    }

    LaunchedEffect(Unit) {
        RearScreenRecorder.events.collect { event ->
            val message = when (event) {
                is RearRecorderEvent.Saved -> resources.getString(R.string.rear_record_saved, event.displayName)
                is RearRecorderEvent.Failed -> resources.getString(event.messageRes)
            }
            feedback?.show(message)
        }
    }

    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state) {
        while (state is RearRecorderState.Recording) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }

    CardBlock(pressFeedbackType = PressFeedbackType.None) {
        val current = state
        val summary = when (current) {
            RearRecorderState.Idle -> stringResource(R.string.rear_record_idle_summary)
            RearRecorderState.Starting -> stringResource(R.string.rear_record_starting)
            RearRecorderState.Pausing -> stringResource(R.string.rear_record_pausing)
            is RearRecorderState.Paused -> formatDuration(current.durationMs / 1000)
            is RearRecorderState.Recording -> stringResource(
                R.string.rear_record_recording,
                formatDuration(current.elapsedAt(now) / 1000L),
                formatDuration(RearScreenRecorder.MAX_DURATION_SECONDS)
            )
            RearRecorderState.Stopping -> stringResource(R.string.rear_record_stopping)
        }
        BasicComponent(
            title = when (current) {
                is RearRecorderState.Recording -> stringResource(R.string.rear_record_state_recording)
                is RearRecorderState.Paused -> stringResource(R.string.rear_record_paused)
                else -> null
            },
            summary = summary,
            bottomAction = {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val active = current is RearRecorderState.Recording || current is RearRecorderState.Paused
                    if (active) {
                        Button(
                            onClick = {
                                if (current is RearRecorderState.Paused) RearScreenRecorder.resume(context)
                                else RearScreenRecorder.pause(context)
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(stringResource(if (current is RearRecorderState.Paused) R.string.rear_record_resume
                                else R.string.rear_record_pause))
                        }
                    }
                    Button(
                        onClick = {
                            if (active) RearScreenRecorder.stop(context)
                            else if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else startRecording()
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        enabled = current == RearRecorderState.Idle || active,
                        colors = if (active) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(stringResource(if (active) R.string.rear_record_stop else R.string.rear_record_start))
                    }
                }
            }
        )
    }
}

/** 秒数格式化成 mm:ss。 */
internal fun formatDuration(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    return "%02d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)
}
