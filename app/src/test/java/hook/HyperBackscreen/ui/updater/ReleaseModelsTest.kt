package hook.HyperBackscreen.ui.updater

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 发布中心响应的解析：样例取自 Aegis docs/releases.md。 */
class ReleaseModelsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Test
    fun decodesCheckWithUpdate() {
        val check = json.decodeFromString(
            ReleaseCheck.serializer(),
            """
            {
              "hasUpdate": true, "currentVersionCode": 1000901, "updateType": "force", "forceReason": "skipped",
              "release": {
                "id": 12, "version": "1.1.0", "versionCode": 1010099, "title": "秋季更新",
                "notes": "<h2>修复</h2><ul><li>…</li></ul>", "notesFormat": "markdown", "notesMarkdown": "## 修复\n- …",
                "summary": "…", "platform": "android", "minOsVersion": "", "updateType": "optional",
                "channel": {"id": 3, "code": "beta", "name": "Beta", "level": "beta"},
                "assets": [{"id": 40, "abi": "arm64-v8a", "label": "", "downloadUrl": "https://example.com/a.apk",
                            "fileSize": 52428800, "sha256": "abc", "position": 0, "downloadCount": 0}],
                "publishedAt": "2026-10-08T02:00:00Z"
              },
              "asset": {"id": 40, "abi": "arm64-v8a", "downloadUrl": "https://example.com/a.apk", "fileSize": 52428800, "sha256": "abc"},
              "changelog": [{"version": "1.1.0", "versionCode": 1010099, "title": "…", "summary": "…", "notes": "<p>…</p>",
                             "notesFormat": "html", "updateType": "optional", "publishedAt": "2026-10-08T02:00:00Z"}],
              "checkedAt": "2026-10-08T03:00:00Z",
              "nextCheckAfter": 3600
            }
            """.trimIndent(),
        )
        assertTrue(check.hasUpdate)
        assertEquals("force", check.updateType)
        assertEquals(1010099L, check.release?.versionCode)
        assertEquals("## 修复\n- …", check.release?.notesMarkdown)
        assertEquals(40L, check.asset?.id)
        assertEquals(1, check.changelog.size)
        assertEquals("", check.changelog[0].notesMarkdown)
        assertEquals(3600L, check.nextCheckAfter)
    }

    @Test
    fun decodesCheckWithoutUpdate() {
        val check = json.decodeFromString(
            ReleaseCheck.serializer(),
            """{"hasUpdate": false, "currentVersionCode": 19, "checkedAt": "2026-12-08T00:00:00Z", "nextCheckAfter": 3600}""",
        )
        assertFalse(check.hasUpdate)
        assertNull(check.release)
        assertNull(check.asset)
    }

    @Test
    fun decodesHistoryPage() {
        val page = json.decodeFromString(
            ReleasePage.serializer(),
            """{"items": [{"id": 1, "version": "1.3.2", "versionCode": 19, "notes": "<p>a</p>", "notesFormat": "html",
               "summary": "a", "assets": [], "publishedAt": "2026-12-01T00:00:00Z"}],
               "page": 1, "limit": 50, "total": 1, "totalPages": 1}""",
        )
        assertEquals(1, page.items.size)
        assertEquals(19L, page.items[0].versionCode)
        assertEquals(1, page.totalPages)
    }
}
