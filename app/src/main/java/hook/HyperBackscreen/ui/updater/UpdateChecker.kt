package hook.HyperBackscreen.ui.updater

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import hook.HyperBackscreen.BuildConfig
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.ui.aegis.AegisEndpoint
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * 一个版本的更新说明：Markdown 原文（有的话优先用它排版）、净化后的 HTML、纯文本摘要，
 * 以及这个版本自己的标题与更新类型（`optional` / `recommended` / `force`）。
 */
@Serializable
data class ReleaseNotes(
    val versionName: String,
    val markdown: String,
    val html: String,
    val summary: String,
    val title: String = "",
    val updateType: String = "",
)

/**
 * 一个版本。检查更新时 [changelog] 是这次跨越的全部版本（新的在前），版本历史里为空。
 * [downloadUrl] 为空表示服务端没有给这台设备可用的安装包。
 */
@Serializable
data class UpdateInfo(
    val releaseId: Long,
    val versionName: String,
    val versionCode: Long,
    val title: String,
    val publishedAt: String,
    val notes: ReleaseNotes,
    val changelog: List<ReleaseNotes> = emptyList(),
    /** 强制更新：弹窗不能关闭。 */
    val force: Boolean = false,
    /** 这次跨越的版本里最重的一档更新类型，原样保存服务端取值。 */
    val updateType: String = "",
    val downloadUrl: String = "",
    val assetId: Long = 0L,
    /** 安装包字节数，服务端没给时为 0。 */
    val fileSize: Long = 0L,
    /** 安装包 SHA-256（十六进制），服务端没给时为空，下载后不做校验。 */
    val sha256: String = "",
) {
    val type: UpdateType get() = UpdateType.of(updateType)
}

/**
 * 版本历史的读取结果。[failed] 表示这次没拿到数据且也没有可用的旧缓存，
 * 页面要和「确实没有发布」区分开。
 */
data class ReleaseHistory(val releases: List<UpdateInfo>, val failed: Boolean)

/** 一次检查的结果：有新版 / 已是最新 / 检查失败（网络或接口异常），三者要区分开展示。 */
sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object Failed : UpdateCheckResult
}

/**
 * 检查更新与版本历史，数据来自 Aegis 发布中心（`/releases/check`、`/releases`）。
 *
 * 是否有新版、更新类型、选哪个安装包都由服务端按版本码、渠道、灰度与 ABI 判定，客户端不比较版本号。
 * 检查结果在进程内缓存，两次真实请求之间至少隔服务端建议的 `nextCheckAfter`。
 * 检查失败不覆盖缓存、也不计入节流，之前查到的新版本会保留，下次可以立即重试。
 */
object UpdateChecker {

    private const val PLATFORM = "android"
    private const val DEFAULT_INTERVAL_MS = 10L * 60 * 1000
    private const val HISTORY_PAGE_SIZE = 50

    private const val EVENT_DOWNLOADED = "downloaded"
    private const val EVENT_INSTALLED = "installed"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cached: UpdateInfo? = null

    @Volatile
    private var checkedAt = 0L

    @Volatile
    private var intervalMs = DEFAULT_INTERVAL_MS

    /** 上次真实检查的墙钟时间（毫秒）；0 表示从未检查过。用于「上次检测」展示。 */
    @Volatile
    var lastCheckAtWallClock: Long = 0L
        private set

    /** 最近一次真实请求是否失败；用于页面提示「检查更新失败」。 */
    @Volatile
    var lastCheckFailed: Boolean = false
        private set

    /** 上次成功检查的结果；可能过期，仅供展示。 */
    fun last(): UpdateInfo? = cached

    private fun due(): Boolean {
        val at = checkedAt
        return at == 0L || SystemClock.elapsedRealtime() - at >= intervalMs
    }

    /**
     * 查一次。
     *
     * @param force 忽略节流强制发起请求；页面上的手动「检查更新」用它，
     *   否则启动自动检查之后的间隔内点按钮没有任何反应。
     */
    suspend fun check(context: Context, force: Boolean = false): UpdateCheckResult {
        if (!force && !due()) {
            return cached?.let { UpdateCheckResult.Available(it) } ?: UpdateCheckResult.UpToDate
        }
        val outcome = fetch(context.applicationContext)
        if (outcome == null) {
            // 失败时保留之前的缓存与检测时间，不能把已查到的新版本清掉、更不能显示成「已是最新」。
            lastCheckFailed = true
            return UpdateCheckResult.Failed
        }
        val (result, nextCheckAfterSeconds) = outcome
        cached = (result as? UpdateCheckResult.Available)?.info
        lastCheckFailed = false
        checkedAt = SystemClock.elapsedRealtime()
        intervalMs = if (nextCheckAfterSeconds > 0) nextCheckAfterSeconds * 1000 else DEFAULT_INTERVAL_MS
        lastCheckAtWallClock = System.currentTimeMillis()
        return result
    }

    private suspend fun fetch(context: Context): Pair<UpdateCheckResult, Long>? {
        if (!AegisEndpoint.isConfigured) {
            Log.w(TAG, "update check skipped: aegis.properties is missing")
            return null
        }
        return try {
            val locale = Locale.getDefault()
            val payload = AegisEndpoint.call(context) { client ->
                client.releases.check(
                    versionCode = BuildConfig.VERSION_CODE.toLong(),
                    platform = PLATFORM,
                    abis = Build.SUPPORTED_ABIS.orEmpty().toList(),
                    osVersion = Build.VERSION.SDK_INT,
                    deviceId = AegisEndpoint.deviceId(context),
                    model = Build.MODEL.orEmpty(),
                    locale = locale.toLanguageTag(),
                    region = locale.country.ifBlank { null },
                )
            }
            val check = decode(payload, ReleaseCheck.serializer()) ?: ReleaseCheck()
            Log.i(
                TAG,
                "update check: hasUpdate=${check.hasUpdate} type=${check.updateType} " +
                    "target=${check.release?.versionCode} next=${check.nextCheckAfter}s",
            )
            val release = check.release
            val result = if (check.hasUpdate && release != null) {
                UpdateCheckResult.Available(check.toUpdateInfo(release))
            } else {
                UpdateCheckResult.UpToDate
            }
            result to check.nextCheckAfter
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "update check failed", e)
            null
        }
    }

    /**
     * 全部可见的版本，新的在前。用于「版本历史」。
     *
     * 非空结果缓存 [HISTORY_CACHE_MS]：内存一份，cacheDir 里再存一份，App 重启后离线也能看；空结果每次都重新请求。
     * 缓存过期后请求失败时，退回旧缓存继续展示；连旧缓存都没有才算失败。[force] 用于页面上的「重试」。
     */
    suspend fun history(context: Context, force: Boolean = false): ReleaseHistory = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val cachedHistory = historyCache ?: readHistoryCache(app)?.also { historyCache = it }
        // 空列表不算有效缓存：服务端某一刻还没有版本（例如刚接入、尚未导入），不能让页面一小时内都显示为空。
        if (!force && cachedHistory != null && cachedHistory.releases.isNotEmpty() &&
            now - cachedHistory.fetchedAt in 0 until HISTORY_CACHE_MS
        ) {
            return@withContext ReleaseHistory(cachedHistory.releases, failed = false)
        }
        try {
            val releases = readHistory(app)
            val fresh = HistoryCache(now, releases)
            historyCache = fresh
            writeHistoryCache(app, fresh)
            ReleaseHistory(releases, failed = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "release history failed", e)
            cachedHistory?.let { ReleaseHistory(it.releases, failed = false) }
                ?: ReleaseHistory(emptyList(), failed = true)
        }
    }

    /** 逐页取完：服务端每页最多 50 条。 */
    private suspend fun readHistory(context: Context): List<UpdateInfo> {
        check(AegisEndpoint.isConfigured) { "aegis.properties is missing" }
        val deviceId = AegisEndpoint.deviceId(context)
        val releases = ArrayList<UpdateInfo>()
        var page = 1
        while (true) {
            val payload = AegisEndpoint.call(context) { client ->
                client.releases.history(page, HISTORY_PAGE_SIZE, PLATFORM, deviceId)
            }
            val result = decode(payload, ReleasePage.serializer()) ?: ReleasePage()
            result.items.mapTo(releases) { it.toUpdateInfo() }
            if (result.items.isEmpty() || page >= result.totalPages) break
            page++
        }
        Log.i(TAG, "release history: ${releases.size} versions")
        return releases.sortedByDescending { it.versionCode }
    }

    private const val HISTORY_CACHE_MS = 60L * 60 * 1000
    private const val HISTORY_CACHE_FILE = "release_history_aegis.json"

    @Serializable
    private data class HistoryCache(val fetchedAt: Long, val releases: List<UpdateInfo>)

    @Volatile
    private var historyCache: HistoryCache? = null

    private fun readHistoryCache(context: Context): HistoryCache? = try {
        val file = File(context.cacheDir, HISTORY_CACHE_FILE)
        if (!file.isFile) null
        else AegisEndpoint.json.decodeFromString(HistoryCache.serializer(), file.readText())
    } catch (e: Exception) {
        Log.w(TAG, "release history cache unreadable", e)
        null
    }

    private fun writeHistoryCache(context: Context, cache: HistoryCache) {
        try {
            val file = File(context.cacheDir, HISTORY_CACHE_FILE)
            val tmp = File(context.cacheDir, "$HISTORY_CACHE_FILE.tmp")
            tmp.writeText(AegisEndpoint.json.encodeToString(HistoryCache.serializer(), cache))
            if (!tmp.renameTo(file)) tmp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "release history cache write failed", e)
        }
    }

    /** 应用内开始下载安装包时上报一次「开始下载」。 */
    fun reportDownloadStarted(context: Context, info: UpdateInfo) {
        report(context.applicationContext, info.releaseId, EVENT_DOWNLOADED, info.assetId)
    }

    /** 把安装包交给系统安装器时记下这个版本，新版本首次启动时据此上报「已安装」。 */
    fun recordPendingInstall(context: Context, info: UpdateInfo) {
        PrefsBridge.writeAegisPendingInstall(context.applicationContext, info.versionCode, info.releaseId, info.assetId)
    }

    /**
     * 启动时调用：上次从这里安装的版本现在已经装上，上报一次「已安装」并清掉缓存的安装包。
     * 同一设备同一天同一事件服务端只计一次。
     */
    fun reportInstalledIfUpdated(context: Context) {
        val app = context.applicationContext
        val pending = PrefsBridge.readAegisPendingInstall(app) ?: return
        val versionCode = pending[0]
        if (BuildConfig.VERSION_CODE.toLong() < versionCode) return
        PrefsBridge.clearAegisPendingInstall(app)
        UpdateDownloader.clear(app)
        if (BuildConfig.VERSION_CODE.toLong() == versionCode) {
            report(app, pending[1], EVENT_INSTALLED, pending[2])
        }
    }

    /** 漏斗上报。失败只记日志：统计不该打断更新流程。 */
    private fun report(context: Context, releaseId: Long, event: String, assetId: Long) {
        if (releaseId <= 0L || !AegisEndpoint.isConfigured) return
        scope.launch {
            try {
                AegisEndpoint.call(context) { client ->
                    client.releases.reportEvent(
                        releaseId = releaseId,
                        event = event,
                        assetId = assetId.takeIf { it > 0L },
                        deviceId = AegisEndpoint.deviceId(context),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.i(TAG, "release event report failed: $event", e)
            }
        }
    }

    private fun <T> decode(element: JsonElement, serializer: kotlinx.serialization.KSerializer<T>): T? =
        if (element is JsonNull) null else AegisEndpoint.json.decodeFromJsonElement(serializer, element)

    private fun ReleaseCheck.toUpdateInfo(release: ReleaseView): UpdateInfo {
        val asset = asset ?: release.assets.firstOrNull()
        val crossed = changelog.map {
            ReleaseNotes(it.version, it.notesMarkdown, it.notes, it.summary, it.title, it.updateType)
        }
        val type = updateType.ifBlank { release.updateType }
        return release.toUpdateInfo().copy(
            changelog = crossed.ifEmpty { listOf(release.notesOf()) },
            force = UpdateType.of(type) == UpdateType.FORCE,
            updateType = type,
            downloadUrl = asset?.downloadUrl.orEmpty(),
            assetId = asset?.id ?: 0L,
            fileSize = asset?.fileSize ?: 0L,
            sha256 = asset?.sha256.orEmpty(),
        )
    }

    private fun ReleaseView.toUpdateInfo(): UpdateInfo = UpdateInfo(
        releaseId = id,
        versionName = version,
        versionCode = versionCode,
        title = title,
        publishedAt = publishedAt,
        notes = notesOf(),
        updateType = updateType,
        downloadUrl = assets.firstOrNull()?.downloadUrl.orEmpty(),
        assetId = assets.firstOrNull()?.id ?: 0L,
        fileSize = assets.firstOrNull()?.fileSize ?: 0L,
        sha256 = assets.firstOrNull()?.sha256.orEmpty(),
    )

    private fun ReleaseView.notesOf() = ReleaseNotes(version, notesMarkdown, notes, summary, title, updateType)

    private const val TAG = "Farside"
}
