package hook.HyperBackscreen.bridge

import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.ui.recorder.RootShell

/** 由模块进程执行背屏快捷面板的网络开关。 */
internal object RearNetworkControl {
    fun status(context: Context, type: String?): Boolean? = try {
        when (type) {
            Constants.PANEL_NETWORK_WIFI -> {
                if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) null
                else context.getSystemService(WifiManager::class.java)?.isWifiEnabled
            }
            Constants.PANEL_NETWORK_MOBILE_DATA -> {
                val subId = SubscriptionManager.getDefaultDataSubscriptionId()
                if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_DATA) ||
                    subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID
                ) null
                else context.getSystemService(TelephonyManager::class.java)
                    ?.createForSubscriptionId(subId)?.isDataEnabled
            }
            else -> null
        }
    } catch (error: SecurityException) {
        // 读移动数据状态需要的权限被系统收回时，状态按未知处理，面板不显示这个开关的状态
        Log.w(Constants.LOG_TAG, "Rear network status denied: $type", error)
        null
    } catch (error: RuntimeException) {
        Log.w(Constants.LOG_TAG, "Rear network status unavailable: $type", error)
        null
    }

    fun toggle(context: Context, type: String?): Boolean? {
        val current = status(context, type) ?: return null
        val desired = !current
        val command = when (type) {
            Constants.PANEL_NETWORK_WIFI -> "svc wifi ${if (desired) "enable" else "disable"}\n"
            Constants.PANEL_NETWORK_MOBILE_DATA -> "svc data ${if (desired) "enable" else "disable"}\n"
            else -> return null
        }
        val result = RootShell.run(command, timeoutSeconds = 12, maxStdoutBytes = 2 * 1024)
        if (result?.exitCode != 0) {
            Log.w(Constants.LOG_TAG, "Rear network toggle failed: $type, exit=${result?.exitCode}")
            return null
        }
        repeat(20) {
            val updated = status(context, type)
            if (updated == desired) return updated
            try {
                Thread.sleep(200)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
        Log.w(Constants.LOG_TAG, "Rear network state did not change: $type")
        return null
    }
}
