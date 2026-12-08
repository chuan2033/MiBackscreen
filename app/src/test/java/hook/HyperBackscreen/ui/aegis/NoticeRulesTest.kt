package hook.HyperBackscreen.ui.aegis

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeRulesTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    private fun notice(
        id: Long,
        level: String = "normal",
        pinned: Boolean = false,
        status: String = "published",
        publishedAt: String = "2026-12-01T00:00:00Z",
        updatedAt: String = "2026-12-01T00:00:00Z",
        startTime: String? = null,
        endTime: String? = null,
        title: String = "标题$id",
    ) = AegisNotice(
        id = id,
        title = title,
        content = "<p>正文$id</p>",
        level = level,
        status = status,
        pinned = pinned,
        publishedAt = publishedAt,
        updatedAt = updatedAt,
        startTime = startTime,
        endTime = endTime,
    )

    @Test
    fun decodesServerPayloadAndSkipsBrokenItems() {
        val payload = json.parseToJsonElement(
            """
            [
              {"id":1,"title":"维护通知","content":"<p>今晚维护</p>","summary":"今晚维护","type":"maintenance",
               "level":"critical","status":"published","pinned":true,"publishedAt":"2026-12-08T02:00:00Z",
               "viewCount":3,"createdAt":"2026-12-08T01:00:00Z","updatedAt":"2026-12-08T02:00:00Z","extra":1},
              {"id":"not-a-number"}
            ]
            """.trimIndent(),
        )
        val notices = decodeNotices(json, payload)
        assertEquals(1, notices.size)
        assertEquals(NoticeLevel.CRITICAL, notices[0].levelTier)
        assertEquals("2026-12-08T02:00:00Z", notices[0].revision)
    }

    @Test
    fun nullPayloadIsEmptyAndUnreadablePayloadFails() {
        assertTrue(decodeNotices(json, JsonNull).isEmpty())
        assertThrows { decodeNotices(json, JsonObject(emptyMap())) }
        assertThrows { decodeNotices(json, json.parseToJsonElement("""[{"id":"x"}]""")) }
    }

    @Test
    fun presentableOrdersPinnedThenLevelThenTimeAndDropsHidden() {
        val list = listOf(
            notice(1, publishedAt = "2026-12-01T00:00:00Z"),
            notice(2, publishedAt = "2026-12-05T00:00:00Z"),
            notice(3, level = "critical"),
            notice(4, pinned = true),
            notice(5, status = "archived"),
            notice(6, title = "").copy(content = ""),
        ).presentable()
        assertEquals(listOf(4L, 3L, 2L, 1L), list.map { it.id })
    }

    @Test
    fun activeAtRespectsWindowAndKeepsUnparsableTimes() {
        val now = parseNoticeTime("2026-12-08T00:00:00Z")!!
        val list = listOf(
            notice(1, startTime = "2026-12-09T00:00:00Z"),
            notice(2, endTime = "2026-12-07T00:00:00Z"),
            notice(3, startTime = "2026-12-01T00:00:00+08:00", endTime = "2026-12-31T00:00:00Z"),
            notice(4, startTime = "明天"),
        ).activeAt(now)
        assertEquals(listOf(3L, 4L), list.map { it.id })
    }

    @Test
    fun parsesRfc3339Variants() {
        assertEquals(0L, parseNoticeTime("1970-01-01T00:00:00Z"))
        assertEquals(0L, parseNoticeTime("1970-01-01T08:00:00+08:00"))
        assertEquals(500L, parseNoticeTime("1970-01-01T00:00:00.5Z"))
        assertNull(parseNoticeTime(""))
        assertNull(parseNoticeTime("2026-12-08"))
    }

    @Test
    fun dialogShowsUnreadAndRevisedNotices() {
        val now = 10L * DAY
        val read = notice(1)
        val revised = notice(2, updatedAt = "2026-12-02T00:00:00Z")
        val fresh = notice(3)
        val local = NoticeLocalState(
            marks = mapOf(
                1L to NoticeReadMark(1, read.revision, 0),
                2L to NoticeReadMark(2, "2026-12-01T00:00:00Z", 0),
            ),
        )
        val shown = launchDialogNotices(listOf(read, revised, fresh), local, now)
        assertEquals(listOf(2L, 3L), shown.map { it.id })
    }

    @Test
    fun mutedNoticesStayQuietExceptCritical() {
        val local = NoticeLocalState(mutedIds = setOf(1L, 2L))
        val shown = launchDialogNotices(listOf(notice(1), notice(2, level = "critical")), local, 10L * DAY)
        assertEquals(listOf(2L), shown.map { it.id })
    }

    @Test
    fun withinADayOnlyCriticalNoticesAreShown() {
        val now = 10L * DAY
        val notices = listOf(notice(1), notice(2, level = "critical"), notice(3, level = "important"))
        val recent = NoticeLocalState(lastDialogAt = now - DAY + 1)
        assertEquals(listOf(2L), launchDialogNotices(notices, recent, now).map { it.id })
        val dayAgo = NoticeLocalState(lastDialogAt = now - DAY)
        assertEquals(listOf(1L, 2L, 3L), launchDialogNotices(notices, dayAgo, now).map { it.id })
    }

    @Test
    fun dialogIsCappedAtFiveNotices() {
        val notices = (1L..8L).map { notice(it) }
        assertEquals(MAX_DIALOG_NOTICES, launchDialogNotices(notices, NoticeLocalState(), DAY).size)
    }

    @Test
    fun readMarksKeepNewestAndReplaceSameId() {
        val existing = (1L..MAX_READ_MARKS.toLong()).associateWith { NoticeReadMark(it, "r", it) }
        val merged = mergeReadMarks(existing, listOf(NoticeReadMark(1, "r2", 10_000), NoticeReadMark(999, "r", 10_001)))
        assertEquals(MAX_READ_MARKS, merged.size)
        assertEquals("r2", merged.first { it.id == 1L }.revision)
        assertNotNull(merged.firstOrNull { it.id == 999L })
        assertTrue(merged.none { it.id == 2L })
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (expected: NoticePayloadException) {
            return
        }
        throw AssertionError("expected NoticePayloadException")
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
