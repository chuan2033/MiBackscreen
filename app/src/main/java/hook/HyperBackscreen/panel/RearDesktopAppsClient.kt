package hook.HyperBackscreen.panel

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants

/** 背屏中心经受保护的 Provider 更新桌面应用名单。 */
internal object RearDesktopAppsClient {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun toggleFavorite(context: Context, component: ComponentName, done: (String?) -> Unit) {
        update(context, Constants.PANEL_DESKTOP_APP_OP_TOGGLE_FAVORITE, component, done)
    }

    fun recordRecent(context: Context, component: ComponentName) {
        update(context, Constants.PANEL_DESKTOP_APP_OP_RECORD_RECENT, component) { }
    }

    private fun update(context: Context, op: String, component: ComponentName, done: (String?) -> Unit) {
        val app = context.applicationContext ?: context
        try {
            BackgroundTasks.execute {
                val updated = try {
                    val extras = Bundle().apply {
                        putString(Constants.EXTRA_REAR_DESKTOP_COMPONENT, component.flattenToString())
                    }
                    val result = app.contentResolver.call(
                        Uri.parse("content://${Constants.PANEL_PREFERENCE_AUTHORITY}"),
                        Constants.PANEL_DESKTOP_APP_METHOD_UPDATE, op, extras,
                    )
                    result?.takeIf { it.getBoolean(Constants.EXTRA_PREFERENCE_ACCEPTED, false) }
                        ?.getString(Constants.EXTRA_PREFERENCE_VALUE)
                } catch (error: Throwable) {
                    Log.w(Constants.LOG_TAG, "Rear desktop app list update failed", error)
                    null
                }
                mainHandler.post { done(updated) }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            Log.w(Constants.LOG_TAG, "Rear desktop app list queue unavailable", error)
            mainHandler.post { done(null) }
        }
    }
}
