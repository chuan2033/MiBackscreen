package hook.HyperBackscreen.ui.updater

/** 更新类型。认不出的取值按可选处理：看不懂就当成最不打扰的那一档。 */
enum class UpdateType(val wire: String) {
    OPTIONAL("optional"),
    RECOMMENDED("recommended"),
    FORCE("force"),
    ;

    companion object {
        fun of(raw: String): UpdateType = entries.firstOrNull { it.wire == raw.trim().lowercase() } ?: OPTIONAL
    }
}

/** 发布时间离现在多久，界面按语言换成「刚刚」「3 小时前」或日期。 */
sealed interface ReleaseAge {
    data object JustNow : ReleaseAge
    data class Minutes(val count: Long) : ReleaseAge
    data class Hours(val count: Long) : ReleaseAge
    data class Days(val count: Long) : ReleaseAge
    data class OnDate(val epochMillis: Long) : ReleaseAge
}

/** 应用内下载与更新弹窗用到的判定，全部是纯函数。 */
object UpdatePolicy {
    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS
    private const val WEEK_MS = 7 * DAY_MS

    /**
     * 断点续传：已有的部分文件从哪里接着下。
     * 已下载长度小于总长时续传；等于或超过总长的残片交给重新下载，没有残片从头下。
     * 总长未知（0）时只要有残片就续传，服务端不支持 Range 时会回 200，由下载器从头写。
     */
    fun resumeOffset(existingBytes: Long, totalBytes: Long): Long = when {
        existingBytes <= 0L -> 0L
        totalBytes > 0L && existingBytes >= totalBytes -> 0L
        else -> existingBytes
    }

    /** 两个 SHA-256 十六进制串是否一致。服务端没给校验值时视为通过，只能信任传输层。 */
    fun sha256Matches(expected: String, actual: String): Boolean {
        val want = expected.trim().lowercase()
        if (want.isEmpty()) return true
        return want == actual.trim().lowercase()
    }

    /** 下载进度 0..1；总长未知时返回 null，界面显示不定进度。 */
    fun fraction(downloaded: Long, total: Long): Float? =
        if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else null

    /** 近一周内说相对时间，更早的给日期。时钟被往回拨（发布时间在将来）时也给日期。 */
    fun releaseAge(publishedMillis: Long, nowMillis: Long): ReleaseAge {
        val elapsed = nowMillis - publishedMillis
        return when {
            elapsed < 0L -> ReleaseAge.OnDate(publishedMillis)
            elapsed < MINUTE_MS -> ReleaseAge.JustNow
            elapsed < HOUR_MS -> ReleaseAge.Minutes(elapsed / MINUTE_MS)
            elapsed < DAY_MS -> ReleaseAge.Hours(elapsed / HOUR_MS)
            elapsed < WEEK_MS -> ReleaseAge.Days(elapsed / DAY_MS)
            else -> ReleaseAge.OnDate(publishedMillis)
        }
    }

    /** 标题里已经写了版本号时，信息行不再重复一遍「版本 x.y.z」。 */
    fun showVersionMeta(version: String, title: String): Boolean =
        version.isNotBlank() && title.isNotBlank() && !title.contains(version)
}
