package hook.HyperBackscreen.ui.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 背屏录屏的前台服务：录制期间托住模块 App 进程（录制、停止、保存都在 [RearScreenRecorder] 里跑），
 * 这样离开录屏页、App 退到后台、从控制中心磁贴开始都不会把录制带走。
 *
 * 使用同一条实时通知显示累计录制时长，接收暂停、继续和结束保存操作。
 */
class RearRecordService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            if (intent?.identifier != null && intent.identifier == RearScreenRecorder.sessionId) {
                when (intent.action) {
                    ACTION_PAUSE -> RearScreenRecorder.pause(this)
                    ACTION_RESUME -> RearScreenRecorder.resume(this)
                    ACTION_STOP -> RearScreenRecorder.stop(this)
                }
            }
            if (watcher == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        // startForegroundService 发来的：5 秒内必须进前台，先上通知再启动录制。
        try {
            val state = RearScreenRecorder.state.value
            startForeground(NOTIFICATION_ID, build(if (state == RearRecorderState.Idle) RearRecorderState.Starting else state),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (error: Exception) {
            Log.w(TAG, "startForeground failed", error)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        RearScreenRecorder.start(this)
        if (watcher == null) {
            watcher = scope.launch {
                combine(RearScreenRecorder.state, RearScreenRecorder.pendingExports) { _, _ -> Unit }.collect {
                    val state = RearScreenRecorder.state.value
                    if (state == RearRecorderState.Idle && RearScreenRecorder.pendingExports.value == 0) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        notificationManager().notify(NOTIFICATION_ID, build(state))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        watcher = null
        super.onDestroy()
    }

    private fun build(state: RearRecorderState): Notification {
        ensureChannel()
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_rear_record)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        when (state) {
            is RearRecorderState.Recording -> {
                // 计时由系统按 when 走，不用每秒更新通知。
                builder.setContentTitle(getString(R.string.rear_record_notification_title))
                    .setWhen(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - state.startedAtElapsed))
                    .setUsesChronometer(true)
                    .setShowWhen(true)
                    .addAction(controlAction(ACTION_PAUSE, R.string.rear_record_pause))
                    .addAction(controlAction(ACTION_STOP, R.string.rear_record_stop))
            }
            is RearRecorderState.Paused -> {
                builder.setContentTitle(getString(R.string.rear_record_notification_paused))
                    .setContentText(formatDuration(state.durationMs / 1000))
                    .setShowWhen(false)
                    .addAction(controlAction(ACTION_RESUME, R.string.rear_record_resume))
                    .addAction(controlAction(ACTION_STOP, R.string.rear_record_stop))
            }
            RearRecorderState.Pausing -> builder.setContentTitle(getString(R.string.rear_record_pausing)).setShowWhen(false)
            RearRecorderState.Stopping -> builder.setContentTitle(getString(R.string.rear_record_stopping)).setShowWhen(false)
            RearRecorderState.Idle -> builder.setContentTitle(getString(R.string.rear_record_saving)).setShowWhen(false)
            else -> builder.setContentTitle(getString(R.string.rear_record_starting)).setShowWhen(false)
        }
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 && state != RearRecorderState.Idle) {
            builder.setRequestPromotedOngoing(true)
        }
        return builder.build()
    }

    private fun controlAction(action: String, label: Int): Notification.Action {
        val command = Intent(this, RearRecordService::class.java).setAction(action)
            .setIdentifier(RearScreenRecorder.sessionId)
        val pending = PendingIntent.getService(this, 0, command,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, getString(label), pending).build()
    }

    private fun ensureChannel() {
        val manager = notificationManager()
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.rear_record_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    companion object {
        private const val TAG = Constants.LOG_TAG + ":RearRecordService"
        private const val CHANNEL_ID = "rear_record"
        private const val NOTIFICATION_ID = 0x5245
        private const val ACTION_START = "hook.HyperBackscreen.action.REAR_RECORD_START"
        private const val ACTION_STOP = "hook.HyperBackscreen.action.REAR_RECORD_STOP"
        private const val ACTION_PAUSE = "hook.HyperBackscreen.action.REAR_RECORD_PAUSE"
        private const val ACTION_RESUME = "hook.HyperBackscreen.action.REAR_RECORD_RESUME"

        /** 开始录制（经前台服务）。返回 false 表示系统不允许此刻从后台启动前台服务。 */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, RearRecordService::class.java).setAction(ACTION_START))
            true
        } catch (error: Exception) {
            Log.w(TAG, "Cannot start foreground service", error)
            false
        }
    }
}
