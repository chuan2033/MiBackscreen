package hook.HyperBackscreen.ui.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import hook.HyperBackscreen.common.ActivityLaunch
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/** 下载失败的原因，界面据此给出对应的提示。 */
enum class DownloadFailure { NETWORK, HTTP, CHECKSUM, NO_URL }

/** 某个版本安装包的下载状态。没有下载记录时为 null，界面显示「立即更新」。 */
sealed interface UpdateDownload {
    val versionCode: Long

    data class Running(override val versionCode: Long, val downloaded: Long, val total: Long) : UpdateDownload

    /** 已下载并校验通过，等待安装。 */
    data class Ready(override val versionCode: Long, val file: File) : UpdateDownload

    data class Failed(override val versionCode: Long, val reason: DownloadFailure, val httpCode: Int = 0) : UpdateDownload
}

private class DownloadException(val reason: DownloadFailure, val httpCode: Int = 0) :
    IOException("update download failed: $reason $httpCode")

/**
 * 安装包的应用内下载。
 *
 * 写在应用私有缓存的 `updates/` 下，文件名带版本码与安装包 id：断网后再点「立即更新」从断点续传（Range 请求），
 * 换了包就从头下。下载完算 SHA-256 与服务端比对，不一致就删掉，校验通过后写一个 `.verified` 标记，
 * 之后打开弹窗直接显示「安装」。下载在进程级协程里进行，关掉弹窗不会中断，重新打开能看到进度。
 */
object UpdateDownloader {

    private const val DIR = "updates"
    private const val DONE_SUFFIX = ".verified"
    private const val BUFFER = 64 * 1024
    private const val PROGRESS_INTERVAL_MS = 200L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val _state = MutableStateFlow<UpdateDownload?>(null)
    val state: StateFlow<UpdateDownload?> = _state.asStateFlow()

    private var job: Job? = null

    private fun dir(context: Context): File = File(context.cacheDir, DIR).apply { mkdirs() }

    private fun fileFor(context: Context, info: UpdateInfo): File =
        File(dir(context), "farside-${info.versionCode}-${info.assetId}.apk")

    private fun markerOf(file: File) = File(file.path + DONE_SUFFIX)

    /** 已下载完整且校验通过的包，没有返回 null。 */
    private fun completed(context: Context, info: UpdateInfo): File? {
        val file = fileFor(context, info)
        return file.takeIf {
            it.isFile && markerOf(it).isFile && (info.fileSize <= 0L || it.length() == info.fileSize)
        }
    }

    /** 弹窗打开时调用：这个版本之前已经下载好了，直接进入「安装」。 */
    fun restore(context: Context, info: UpdateInfo) {
        val current = _state.value
        if (current?.versionCode == info.versionCode && current !is UpdateDownload.Failed) return
        val app = context.applicationContext
        scope.launch {
            val file = completed(app, info) ?: return@launch
            synchronized(this@UpdateDownloader) {
                if (job?.isActive != true) _state.value = UpdateDownload.Ready(info.versionCode, file)
            }
        }
    }

    /** 开始下载。已经在下载时什么也不做。 */
    fun start(context: Context, info: UpdateInfo) {
        val app = context.applicationContext
        synchronized(this) {
            if (job?.isActive == true) return
            if (info.downloadUrl.isBlank()) {
                _state.value = UpdateDownload.Failed(info.versionCode, DownloadFailure.NO_URL)
                return
            }
            _state.value = UpdateDownload.Running(info.versionCode, 0L, info.fileSize)
            UpdateChecker.reportDownloadStarted(app, info)
            job = scope.launch { run(app, info) }
        }
    }

    fun cancel() {
        synchronized(this) { job?.cancel() }
    }

    /** 新版本装上之后清掉缓存的安装包。 */
    fun clear(context: Context) {
        val app = context.applicationContext
        scope.launch {
            synchronized(this@UpdateDownloader) {
                if (job?.isActive == true) return@launch
                _state.value = null
            }
            File(app.cacheDir, DIR).listFiles()?.forEach { it.delete() }
        }
    }

    private suspend fun run(context: Context, info: UpdateInfo) {
        try {
            val file = download(context, info)
            _state.value = UpdateDownload.Ready(info.versionCode, file)
            Log.i(TAG, "update ${info.versionName} downloaded: ${file.length()} bytes")
        } catch (cancelled: CancellationException) {
            _state.value = null
            throw cancelled
        } catch (error: DownloadException) {
            Log.w(TAG, "update download failed: ${error.reason} http=${error.httpCode}")
            _state.value = UpdateDownload.Failed(info.versionCode, error.reason, error.httpCode)
        } catch (error: IOException) {
            Log.w(TAG, "update download failed", error)
            _state.value = UpdateDownload.Failed(info.versionCode, DownloadFailure.NETWORK)
        }
    }

    private suspend fun download(context: Context, info: UpdateInfo): File {
        completed(context, info)?.let { return it }
        val file = fileFor(context, info)
        // 只保留这一个包的残片，旧版本与换掉的包一并清掉
        dir(context).listFiles()?.filter { it.name != file.name }?.forEach { it.delete() }

        val offset = UpdatePolicy.resumeOffset(if (file.isFile) file.length() else 0L, info.fileSize)
        if (offset == 0L && file.exists()) file.delete()

        val request = Request.Builder()
            .url(info.downloadUrl)
            .apply { if (offset > 0L) header("Range", "bytes=$offset-") }
            .build()
        http.newCall(request).execute().use { response ->
            // 416：本地残片已经覆盖了全部内容，直接进校验
            if (response.code != 416) {
                if (!response.isSuccessful) throw DownloadException(DownloadFailure.HTTP, response.code)
                val body = response.body ?: throw DownloadException(DownloadFailure.NETWORK)
                val append = response.code == 206
                val start = if (append) offset else 0L
                val total = when {
                    info.fileSize > 0L -> info.fileSize
                    body.contentLength() > 0L -> start + body.contentLength()
                    else -> 0L
                }
                RandomAccessFile(file, "rw").use { out ->
                    if (!append) out.setLength(0L)
                    out.seek(start)
                    var written = start
                    var lastEmit = 0L
                    val buffer = ByteArray(BUFFER)
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= PROGRESS_INTERVAL_MS) {
                                lastEmit = now
                                _state.value = UpdateDownload.Running(info.versionCode, written, total)
                            }
                        }
                    }
                    _state.value = UpdateDownload.Running(info.versionCode, written, total)
                }
            }
        }

        val actual = sha256(file)
        if (!UpdatePolicy.sha256Matches(info.sha256, actual)) {
            file.delete()
            throw DownloadException(DownloadFailure.CHECKSUM)
        }
        markerOf(file).writeText(actual)
        return file
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val TAG = "Farside"
}

/** 把已下载的安装包交给系统安装器的结果。 */
enum class InstallStart { STARTED, NEEDS_PERMISSION, FAILED }

/**
 * 安装已下载的包：交给系统安装器（ACTION_VIEW + FileProvider）。
 * 没有「安装未知应用」权限时打开对应的设置页，回来后由弹窗接着安装。
 */
object UpdateInstaller {

    private const val APK_MIME = "application/vnd.android.package-archive"

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun install(context: Context, info: UpdateInfo, file: File): InstallStart {
        if (!canInstall(context)) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (ActivityLaunch.attempt { context.startActivity(settings) }) {
                InstallStart.NEEDS_PERMISSION
            } else {
                InstallStart.FAILED
            }
        }
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        } catch (error: IllegalArgumentException) {
            Log.w("Farside", "update package uri unavailable", error)
            return InstallStart.FAILED
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!ActivityLaunch.attempt { context.startActivity(intent) }) return InstallStart.FAILED
        UpdateChecker.recordPendingInstall(context, info)
        return InstallStart.STARTED
    }
}
