package hook.HyperBackscreen.ui.aegis

import android.content.Context
import android.util.Log
import hook.HyperBackscreen.bridge.PrefsBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/**
 * 启动公告弹窗的进程级入口。
 *
 * `/notices` 每次真正查库都会给返回的公告累加阅读量，所以一个进程只拉一次：冷启动时拉，
 * 结果留在 [pending] 里，Activity 重建（旋转、改主题）后照样拿到同一份，用户处理完才清空。
 * 已读与「不再提醒」记在本地：公告是全员同一份，服务端不为每个人记读没读过。
 */
internal object NoticeCenter {

    private val lock = Mutex()

    /** 本进程要弹的公告；null 表示还没拉过，空表示拉过且没有要弹的或已经处理完。 */
    @Volatile
    private var pending: List<AegisNotice>? = null

    /**
     * 这次启动要弹的公告。拉取失败时返回空，不弹也不记「已处理」，下次冷启动再试。
     */
    suspend fun launchNotices(context: Context): List<AegisNotice> {
        if (!AegisEndpoint.isConfigured) return emptyList()
        val app = context.applicationContext
        return lock.withLock {
            pending ?: try {
                val now = System.currentTimeMillis()
                val payload = AegisEndpoint.call(app) { it.content.notices() }
                val notices = decodeNotices(AegisEndpoint.json, payload).presentable().activeAt(now)
                launchDialogNotices(notices, localState(app), now).also {
                    Log.i(TAG, "notices: ${notices.size} active, ${it.size} for the launch dialog")
                    pending = it
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "notice fetch failed", error)
                emptyList()
            }
        }
    }

    fun mutedIds(context: Context): Set<Long> = readMutedIds(context.applicationContext)

    fun setMuted(context: Context, id: Long, muted: Boolean) {
        val app = context.applicationContext
        val ids = readMutedIds(app).toMutableSet()
        if (muted) ids.add(id) else ids.remove(id)
        PrefsBridge.writeNoticeMutedIds(app, ids.sorted().joinToString(ID_SEPARATOR))
    }

    /**
     * 弹窗关掉了。[markRead] 为真表示用户读完点了「知道了」，这几条记为已读；
     * 点「稍后再看」或点弹窗外面只记「今天弹过」，下次冷启动（满一天后）还会再弹。
     */
    fun consume(context: Context, shown: List<AegisNotice>, markRead: Boolean) {
        val app = context.applicationContext
        pending = emptyList()
        val now = System.currentTimeMillis()
        PrefsBridge.writeNoticeLastDialogAt(app, now)
        if (markRead && shown.isNotEmpty()) {
            val marks = mergeReadMarks(
                readMarks(app),
                shown.map { NoticeReadMark(it.id, it.revision, now) },
            )
            PrefsBridge.writeNoticeReadMarks(app, AegisEndpoint.json.encodeToString(READ_MARKS_SERIALIZER, marks))
        }
    }

    private fun localState(context: Context) = NoticeLocalState(
        marks = readMarks(context),
        mutedIds = readMutedIds(context),
        lastDialogAt = PrefsBridge.readNoticeLastDialogAt(context),
    )

    /** 存坏了就当没读过：重新看一遍公告可以接受，弹窗出错不行。 */
    private fun readMarks(context: Context): Map<Long, NoticeReadMark> {
        val raw = PrefsBridge.readNoticeReadMarks(context)
        if (raw.isBlank()) return emptyMap()
        return try {
            AegisEndpoint.json.decodeFromString(READ_MARKS_SERIALIZER, raw).associateBy { it.id }
        } catch (error: SerializationException) {
            Log.w(TAG, "notice read marks unreadable", error)
            emptyMap()
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "notice read marks unreadable", error)
            emptyMap()
        }
    }

    private fun readMutedIds(context: Context): Set<Long> =
        PrefsBridge.readNoticeMutedIds(context)
            .split(ID_SEPARATOR)
            .mapNotNullTo(mutableSetOf()) { it.trim().toLongOrNull() }

    private const val ID_SEPARATOR = ","
    private const val TAG = "Farside"
}
