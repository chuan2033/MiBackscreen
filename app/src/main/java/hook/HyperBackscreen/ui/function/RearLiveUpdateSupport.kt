package hook.HyperBackscreen.ui.function

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** 背屏中心带通知监听服务时才有实时通知；授权由背屏中心启动后自行补上。 */
internal object RearLiveUpdateSupport {
    private val listener = ComponentName(
        "com.xiaomi.subscreencenter",
        "com.xiaomi.subscreencenter.smartassistant.SmartAssistantNotificationListenerService",
    )

    fun isAvailable(context: Context): Boolean = try {
        context.packageManager.getServiceInfo(listener, PackageManager.ComponentInfoFlags.of(0))
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
