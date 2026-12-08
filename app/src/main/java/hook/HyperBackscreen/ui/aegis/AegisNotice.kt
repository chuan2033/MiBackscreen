package hook.HyperBackscreen.ui.aegis

import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * 一条应用公告，对应 Aegis `GET /notices`（免登录）。
 *
 * 服务端只下发已发布、且在投放窗口内的公告，置顶在前；`content` 是净化过的 HTML，
 * `summary` 是服务端提取的纯文本摘要。字段都有默认值：服务端加字段或省略可空字段都不影响解析。
 */
@Serializable
internal data class AegisNotice(
    val id: Long = 0L,
    val title: String = "",
    val content: String = "",
    val summary: String = "",
    /** 分类：`notice` / `activity` / `maintenance` / `update` / `security`。 */
    val type: String = "",
    /** 紧要程度：`normal` / `important` / `critical`。 */
    val level: String = "",
    /** 生命周期：`draft` / `published` / `archived`。 */
    val status: String = "",
    val pinned: Boolean = false,
    val startTime: String? = null,
    val endTime: String? = null,
    val publishedAt: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
) {
    val levelTier: NoticeLevel get() = NoticeLevel.of(level)

    /**
     * 已读记号挂靠的版本：正文改过、重新发布之后，这条重新算未读。
     */
    val revision: String
        get() = updatedAt.ifBlank { publishedAt.orEmpty() }.ifBlank { createdAt }

    /** 展示用时间：优先发布时间，没有就用创建时间。 */
    val displayTime: String get() = publishedAt.orEmpty().ifBlank { createdAt }

    /** 标题与正文都空的条目在弹窗里只是一张空白页。 */
    val isRenderable: Boolean get() = title.isNotBlank() || content.isNotBlank() || summary.isNotBlank()
}

/** 紧要程度。认不出的取值按 [NORMAL] 处理：看不懂就当成最普通的一条，不当成最紧急的一条。 */
internal enum class NoticeLevel {
    NORMAL,
    IMPORTANT,

    /** 必须让用户看到：不受「不再提醒」与「今天已弹过」限制。 */
    CRITICAL;

    companion object {
        fun of(raw: String): NoticeLevel = when (raw.trim().lowercase()) {
            "critical" -> CRITICAL
            "important" -> IMPORTANT
            else -> NORMAL
        }
    }
}

/** 一条公告的已读记号：同一条公告的 [revision] 变了就失效。 */
@Serializable
internal data class NoticeReadMark(
    val id: Long,
    val revision: String,
    val readAt: Long,
)

/** `/notices` 的响应解析失败：有数据但一条都解不出来，界面应当当作失败，而不是「没有公告」。 */
internal class NoticePayloadException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * 解析 `/notices` 的 `data`：服务端返回数组。逐条解析，坏一条只丢这一条；
 * 有数据却一条都解不出来时抛 [NoticePayloadException]。
 */
internal fun decodeNotices(json: Json, payload: JsonElement): List<AegisNotice> {
    val array = when (payload) {
        is JsonNull -> return emptyList()
        is JsonArray -> payload
        else -> throw NoticePayloadException("Unexpected /notices payload: ${payload::class.simpleName}")
    }
    var firstFailure: Throwable? = null
    val notices = array.mapNotNull { element ->
        try {
            json.decodeFromJsonElement(AegisNotice.serializer(), element)
        } catch (error: SerializationException) {
            firstFailure = firstFailure ?: error
            null
        } catch (error: IllegalArgumentException) {
            firstFailure = firstFailure ?: error
            null
        }
    }
    if (notices.isEmpty() && array.isNotEmpty()) {
        throw NoticePayloadException("No notice in /notices could be decoded", firstFailure)
    }
    return notices
}

/**
 * 会被展示的公告，按「置顶、紧要程度、发布时间、id」从前到后排好。
 * 服务端已经过滤排序过，客户端再过一遍：顺序是展示语义，不依赖传输时恰好的顺序。
 */
internal fun List<AegisNotice>.presentable(): List<AegisNotice> =
    filter { (it.status.isBlank() || it.status.equals("published", ignoreCase = true)) && it.isRenderable }
        .sortedWith(
            compareByDescending<AegisNotice> { it.pinned }
                .thenByDescending { it.levelTier.ordinal }
                .thenByDescending { parseNoticeTime(it.displayTime) ?: 0L }
                .thenByDescending { it.id },
        )

/** 此刻在投放窗口内的公告。解析不了的时间按「没有限制」处理，不因为时间格式让公告消失。 */
internal fun List<AegisNotice>.activeAt(nowMillis: Long): List<AegisNotice> = filter { notice ->
    val start = notice.startTime?.let(::parseNoticeTime)
    val end = notice.endTime?.let(::parseNoticeTime)
    (start == null || start <= nowMillis) && (end == null || end >= nowMillis)
}

/** RFC 3339 时间（`2026-10-08T02:00:00Z`、带时区偏移或小数秒）转毫秒，解析不了返回 null。 */
internal fun parseNoticeTime(raw: String): Long? {
    if (raw.isBlank()) return null
    return try {
        OffsetDateTime.parse(raw.trim()).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** 本地记住的公告状态：已读记号、「不再提醒」名单、上次弹窗时刻。 */
internal data class NoticeLocalState(
    val marks: Map<Long, NoticeReadMark> = emptyMap(),
    val mutedIds: Set<Long> = emptySet(),
    val lastDialogAt: Long = 0L,
) {
    fun hasRead(notice: AegisNotice): Boolean = marks[notice.id]?.revision == notice.revision
}

/**
 * 这次启动弹窗要摊开哪几条。返回空表示不弹。
 *
 * - 只弹未读的；用户点过「不再提醒」的不弹，紧急（[NoticeLevel.CRITICAL]）的照弹。
 * - 距上次弹窗不满一天时只弹紧急的：一天之内不反复打扰，停服、安全类公告除外。
 * - 一次最多 [MAX_DIALOG_NOTICES] 条，再多也只在弹窗里翻这几条。
 */
internal fun launchDialogNotices(
    notices: List<AegisNotice>,
    local: NoticeLocalState,
    nowMillis: Long,
): List<AegisNotice> {
    val candidates = notices.filter { notice ->
        !local.hasRead(notice) && (notice.levelTier == NoticeLevel.CRITICAL || notice.id !in local.mutedIds)
    }
    val quietToday = local.lastDialogAt > 0L && nowMillis >= local.lastDialogAt &&
        nowMillis - local.lastDialogAt < DAY_MILLIS
    val shown = if (quietToday) candidates.filter { it.levelTier == NoticeLevel.CRITICAL } else candidates
    return shown.take(MAX_DIALOG_NOTICES)
}

/** 合并已读记号，只留最近 [MAX_READ_MARKS] 条：公告只增不减，被挤掉的那些早已不再下发。 */
internal fun mergeReadMarks(
    existing: Map<Long, NoticeReadMark>,
    added: List<NoticeReadMark>,
): List<NoticeReadMark> {
    val merged = existing.toMutableMap()
    added.forEach { merged[it.id] = it }
    return merged.values.sortedByDescending { it.readAt }.take(MAX_READ_MARKS)
}

internal val READ_MARKS_SERIALIZER = ListSerializer(NoticeReadMark.serializer())

internal const val MAX_DIALOG_NOTICES = 5
internal const val MAX_READ_MARKS = 300
private const val DAY_MILLIS = 24L * 60 * 60 * 1000
