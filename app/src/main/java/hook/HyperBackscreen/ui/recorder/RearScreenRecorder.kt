package hook.HyperBackscreen.ui.recorder

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.Constants
import java.io.File
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** 录屏状态；[Recording.startedAtElapsed] 用 elapsedRealtime，界面据此算计时。 */
internal sealed interface RearRecorderState {
    data object Idle : RearRecorderState
    data object Starting : RearRecorderState
    data class Recording(val segmentStartMs: Long, val previousMs: Long) : RearRecorderState {
        val startedAtElapsed get() = segmentStartMs - previousMs

        fun elapsedAt(now: Long) = (now - startedAtElapsed).coerceIn(previousMs, RearScreenRecorder.LIMIT_MS)
    }
    data object Pausing : RearRecorderState
    data class Paused(val durationMs: Long) : RearRecorderState
    data object Stopping : RearRecorderState
}

/** 一次录制的结果，界面收到后弹提示；没有界面在听时改用 Toast。 */
internal sealed interface RearRecorderEvent {
    data class Saved(val displayName: String) : RearRecorderEvent
    data class Failed(@get:StringRes val messageRes: Int) : RearRecorderEvent
}

/**
 * 每次暂停结束一个 MP4 片段，继续录制时创建新片段，结束时统一写入相册。
 */
internal object RearScreenRecorder {
    private const val TAG = Constants.LOG_TAG + ":RearRecorder"
    const val MAX_DURATION_SECONDS = RearRecordScripts.MAX_DURATION_SECONDS
    const val LIMIT_MS = MAX_DURATION_SECONDS * 1000
    private val controls = Executors.newSingleThreadExecutor()
    private val exports = RecordingExportQueue(Executors.newSingleThreadExecutor())
    val pendingExports: StateFlow<Int> = exports.pending
    private var cleanedStagingDirectory = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val mutableState = MutableStateFlow<RearRecorderState>(RearRecorderState.Idle)
    val state: StateFlow<RearRecorderState> = mutableState

    private val mutableEvents = MutableSharedFlow<RearRecorderEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<RearRecorderEvent> = mutableEvents

    @Volatile private var cachedIds: RearDisplayIds? = null
    @Volatile private var session: Session? = null
    val sessionId: String? get() = session?.id

    private class Session {
        val id = UUID.randomUUID().toString()
        val segments = mutableListOf<RecordedSegment>()
        val durationMs get() = segments.sumOf { it.durationMs }
        var active: Segment? = null
        var watcher: Job? = null
        var wasPaused = false
    }

    private class Segment(val process: Process, val pid: Int, val file: File, val clock: RearRecorderState.Recording)

    @Synchronized
    fun start(context: Context) {
        if (mutableState.value != RearRecorderState.Idle) return
        val current = Session()
        session = current
        mutableState.value = RearRecorderState.Starting
        val app = context.applicationContext
        controls.execute { startSegment(app, current) }
    }

    private fun command(block: (Session) -> Unit) {
        val target = session ?: return
        controls.execute { if (session === target) block(target) }
    }

    fun pause(context: Context) = command { current ->
        if (mutableState.value !is RearRecorderState.Recording) return@command
        mutableState.value = RearRecorderState.Pausing
        try {
            closeSegment(current)
            if (current.durationMs >= LIMIT_MS) finish(context.applicationContext, current)
            else {
                current.wasPaused = true
                mutableState.value = RearRecorderState.Paused(current.durationMs)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Cannot close recording segment", error)
            finish(context.applicationContext, current)
        }
    }

    fun resume(context: Context) = command { current ->
        if (mutableState.value !is RearRecorderState.Paused) return@command
        mutableState.value = RearRecorderState.Starting
        startSegment(context.applicationContext, current)
    }

    fun stop(context: Context) = command { current -> finish(context.applicationContext, current) }

    private fun startSegment(context: Context, current: Session) {
        val result = try {
            val dir = File(context.cacheDir, "rear-record")
            check(dir.isDirectory || dir.mkdir())
            // 仅在进程首次录制时清理遗留片段，后续片段由各自的保存任务清理。
            if (!cleanedStagingDirectory) {
                dir.listFiles()?.filter { it.name.startsWith("clip-") && it.extension == "mp4" }
                    ?.forEach { it.delete() }
                cleanedStagingDirectory = true
            }
            val file = File.createTempFile("clip-", ".mp4", dir)
            try {
                launchSegment(context, current, file)
            } finally {
                if (current.active == null) file.delete()
            }
        } catch (error: Exception) {
            Log.w(TAG, "Start failed", error)
            R.string.rear_record_failed_start
        }
        if (result != null) {
            if (current.segments.isEmpty()) releaseRecording()
            else mutableState.value = RearRecorderState.Paused(current.durationMs)
            emit(context, RearRecorderEvent.Failed(result))
        }
    }

    private fun launchSegment(context: Context, current: Session, file: File): Int? {
        val ids = cachedIds ?: when (val resolved = resolveDisplayIds()) {
            is Resolution.Resolved -> resolved.ids.also { cachedIds = it }
            Resolution.NoRoot -> return R.string.rear_record_failed_no_root
            Resolution.NotFound -> return R.string.rear_record_failed_display
        }
        val remaining = LIMIT_MS - current.durationMs
        val process = try {
            RootShell.start(RearRecordScripts.record(ids, file, (remaining + 999) / 1000))
        } catch (error: Exception) {
            Log.w(TAG, "Cannot launch screenrecord", error)
            return R.string.rear_record_failed_no_root
        }
        val stderrTail = StringBuilder()
        // stdout 第一行是 shell 的 pid（exec 之后就是 screenrecord 的 pid），其余输出一律丢弃。
        val pidReader = Executors.newSingleThreadExecutor()
        val pid = try {
            pidReader.submit<Int?> {
                val reader = process.inputStream.bufferedReader()
                val first = reader.readLine()?.trim()?.toIntOrNull()
                Thread({ runCatching { reader.forEachLine { } } }, "RearRecorderStdout").apply {
                    isDaemon = true
                    start()
                }
                first
            }.get(15, TimeUnit.SECONDS)
        } catch (_: Exception) {
            null
        } finally {
            pidReader.shutdownNow()
        }
        Thread({
            runCatching {
                process.errorStream.bufferedReader().forEachLine { line ->
                    synchronized(stderrTail) {
                        stderrTail.append(line).append('\n')
                        if (stderrTail.length > 4096) stderrTail.delete(0, stderrTail.length - 4096)
                    }
                }
            }
        }, "RearRecorderStderr").apply {
            isDaemon = true
            start()
        }
        if (pid == null || pid <= 1) {
            process.destroyForcibly()
            cachedIds = null
            return R.string.rear_record_failed_start
        }
        // screenrecord 参数不对（例如 display id 失效）会立刻退出：等一下再确认还活着。
        val startMs = SystemClock.elapsedRealtime()
        if (process.waitFor(minOf(400L, remaining), TimeUnit.MILLISECONDS) && file.length() == 0L) {
            Log.w(TAG, "screenrecord exited early: ${synchronized(stderrTail) { stderrTail.toString() }}")
            cachedIds = null
            return R.string.rear_record_failed_start
        }
        val clock = RearRecorderState.Recording(startMs, current.durationMs)
        val segment = Segment(process, pid, file, clock)
        current.active = segment
        mutableState.value = clock
        current.watcher = scope.launch {
            runInterruptible {
                process.waitFor(LIMIT_MS - clock.elapsedAt(SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS)
            }
            controls.execute {
                if (session === current && current.active === segment) finish(context, current)
            }
        }
        return null
    }

    private fun closeSegment(current: Session) {
        val segment = current.active ?: return
        current.active = null
        val duration = (segment.clock.elapsedAt(SystemClock.elapsedRealtime()) - segment.clock.previousMs).coerceAtLeast(1)
        current.watcher?.cancel()
        try {
            stopProcess(segment)
            check(segment.file.length() > 0L)
            current.segments += RecordedSegment(segment.file, duration)
        } catch (error: Exception) {
            segment.file.delete()
            throw error
        }
    }

    private fun finish(context: Context, current: Session) {
        mutableState.value = RearRecorderState.Stopping
        try {
            closeSegment(current)
        } catch (error: Exception) {
            Log.w(TAG, "Cannot finish recording", error)
            if (current.segments.isEmpty()) {
                releaseRecording()
                emit(context, RearRecorderEvent.Failed(R.string.rear_record_failed_save))
                return
            }
        }
        val segments = current.segments.toList()
        val wasPaused = current.wasPaused
        exports.submit {
            try {
                emit(context, saveToGallery(context, segments, wasPaused))
            } catch (error: Exception) {
                Log.w(TAG, "Cannot publish recording id=${current.id}", error)
                emit(context, RearRecorderEvent.Failed(R.string.rear_record_failed_save))
            } finally {
                segments.forEach { it.file.delete() }
            }
        }
        releaseRecording()
        Log.i(TAG, "Capture closed id=${current.id}, ready for next recording")
    }

    private fun releaseRecording() {
        session = null
        mutableState.value = RearRecorderState.Idle
    }

    private fun stopProcess(segment: Segment) {
        val process = segment.process
        if (!process.isAlive) return
        for ((signal, waitSeconds) in listOf("INT" to 15L, "TERM" to 3L, "KILL" to 2L)) {
            RootShell.run(RearRecordScripts.signal(segment.pid, signal), 10)
            if (process.waitFor(waitSeconds, TimeUnit.SECONDS)) return
            Log.w(TAG, "screenrecord did not exit after SIG$signal")
        }
        process.destroyForcibly()
        error("screenrecord did not finish")
    }

    private fun saveToGallery(context: Context, segments: List<RecordedSegment>, wasPaused: Boolean): RearRecorderEvent {
        if (segments.isEmpty()) return RearRecorderEvent.Failed(R.string.rear_record_failed_empty)
        for (segment in segments) {
            // screenrecord 创建的文件归 root 所有，后台保存前交还给模块。
            check(RootShell.run(RearRecordScripts.returnSegment(segment.file, android.os.Process.myUid()), 10)?.exitCode == 0)
        }
        val displayName = "Backscreen_" +
            SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".mp4"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MiBackscreen")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openFileDescriptor(uri, "rw")).use {
                if (wasPaused) writeRearRecording(it.fileDescriptor, segments)
                else copyRearRecording(it.fileDescriptor, segments.single().file)
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            Log.i(TAG, "Published $displayName mode=${if (wasPaused) "merge" else "copy"} segments=${segments.size}")
            return RearRecorderEvent.Saved(displayName)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
    private sealed interface Resolution {
        data class Resolved(val ids: RearDisplayIds) : Resolution
        data object NoRoot : Resolution
        data object NotFound : Resolution
    }

    private fun resolveDisplayIds(): Resolution {
        val result = RootShell.run(RearRecordScripts.RESOLVE, 30) ?: return Resolution.NoRoot
        val text = result.text
        if (!text.contains("${RearRecordScripts.UID_MARKER}=0")) return Resolution.NoRoot
        val displayPart = text.substringAfter(RearRecordScripts.DISPLAY_MARKER, "")
            .substringBefore(RearRecordScripts.SURFACE_FLINGER_MARKER)
        val surfaceFlingerPart = text.substringAfter(RearRecordScripts.SURFACE_FLINGER_MARKER, "")
        val ids = RearDisplayIdParser.resolve(displayPart, surfaceFlingerPart)
        if (ids == null) {
            Log.w(TAG, "Rear display not found in dumpsys output (${text.length} chars)")
            return Resolution.NotFound
        }
        Log.i(TAG, "Rear display resolved: logical=${ids.logicalId} physical=${ids.physicalId}")
        return Resolution.Resolved(ids)
    }

    private fun emit(context: Context, event: RearRecorderEvent) {
        if (mutableEvents.subscriptionCount.value > 0 && mutableEvents.tryEmit(event)) return
        // 页面已经不在（切后台 / 已销毁）：用 Toast 告知结果。
        val message = when (event) {
            is RearRecorderEvent.Saved -> context.getString(R.string.rear_record_saved, event.displayName)
            is RearRecorderEvent.Failed -> context.getString(event.messageRes)
        }
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    }
}
