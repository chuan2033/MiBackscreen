package hook.HyperBackscreen.panel

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants

/** 背屏中心通过模块应用读取和切换网络状态。 */
internal object RearNetworkClient {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun query(context: Context, type: String, done: (Boolean?) -> Unit) {
        call(context, Constants.PANEL_NETWORK_METHOD_QUERY, type, done)
    }

    fun toggle(context: Context, type: String, done: (Boolean?) -> Unit) {
        call(context, Constants.PANEL_NETWORK_METHOD_TOGGLE, type, done)
    }

    private fun call(context: Context, method: String, type: String, done: (Boolean?) -> Unit) {
        val app = context.applicationContext ?: context
        try {
            BackgroundTasks.execute {
                val state = try {
                    val result = app.contentResolver.call(
                        Uri.parse("content://${Constants.PANEL_PREFERENCE_AUTHORITY}"), method, type, null,
                    )
                    result?.takeIf { it.getBoolean(Constants.EXTRA_NETWORK_AVAILABLE, false) }
                        ?.getBoolean(Constants.EXTRA_NETWORK_ENABLED)
                } catch (error: Throwable) {
                    Log.w(Constants.LOG_TAG, "Rear network request failed: $type", error)
                    null
                }
                mainHandler.post { done(state) }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            Log.w(Constants.LOG_TAG, "Rear network request queue unavailable", error)
            mainHandler.post { done(null) }
        }
    }
}
