package hook.HyperBackscreen.ui.function

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.SectionTitle
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 背屏实时通知的短时演示。 */
@Composable
internal fun RearLiveUpdateSettings() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val feedback = LocalUiFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var available by remember { mutableStateOf<Boolean?>(null) }

    suspend fun refresh() {
        available = withContext(Dispatchers.IO) { RearLiveUpdateSupport.isAvailable(context) }
    }

    LaunchedEffect(context) { refresh() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch { refresh() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun postDemo() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { RearLiveUpdateDemo.post(context) }
            feedback?.show(
                resources.getString(
                    when (result) {
                        RearLiveUpdateDemo.Result.POSTED -> R.string.rear_live_update_demo_posted
                        RearLiveUpdateDemo.Result.NOTIFICATIONS_DISABLED -> R.string.rear_live_update_demo_permission
                        RearLiveUpdateDemo.Result.PROMOTION_DISABLED -> R.string.rear_live_update_demo_promotion
                        RearLiveUpdateDemo.Result.INVALID -> R.string.rear_live_update_demo_invalid
                        RearLiveUpdateDemo.Result.FAILED -> R.string.rear_live_update_demo_failed
                    }
                )
            )
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) postDemo() else feedback?.show(resources.getString(R.string.rear_live_update_demo_permission))
    }

    SectionTitle(text = stringResource(R.string.rear_live_update_title))
    CardBlock(pressFeedbackType = PressFeedbackType.None) {
        BasicComponent(
            title = stringResource(R.string.rear_live_update_demo_title),
            summary = when (available) {
                null -> stringResource(R.string.rear_live_update_checking)
                false -> stringResource(R.string.rear_live_update_unavailable)
                true -> null
            },
            bottomAction = {
                Button(
                    onClick = {
                        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            postDemo()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(48.dp),
                    enabled = available == true,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.rear_live_update_demo_send))
                }
            },
        )
    }
}
