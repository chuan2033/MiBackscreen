package hook.HyperBackscreen.ui.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RearDisplayIdParserTest {
    private val displayDump = """
        |    mBaseDisplayInfo=DisplayInfo{"内置屏幕", displayId 0, displayGroupId 0, FLAG_SECURE, FLAG_SUPPORTS_PROTECTED_BUFFERS, FLAG_TRUSTED, real 1220 x 2656, largest app 2656 x 2656, smallest app 1220 x 1220, appVsyncOff 1000000, presDeadline 2666666, mode 1, defaultMode 1, modes [{id=1, width=1220, height=2656, fps=120.0}], hdrCapabilities null, rotation 0, state ON, type INTERNAL, uniqueId "local:4630946457447247251", app 1220 x 2656, density 520}
        |    mOverrideDisplayInfo=DisplayInfo{"内置屏幕", displayId 0, displayGroupId 0, type INTERNAL, uniqueId "local:4630946457447247251", app 1220 x 2547}
        |    mBaseDisplayInfo=DisplayInfo{"内置屏幕", displayId 1, displayGroupId 1, FLAG_TRUSTED, real 976 x 596, rotation 0, state OFF, type INTERNAL, uniqueId "local:4630946457447247252", app 976 x 596, density 320}
        |    mBaseDisplayInfo=DisplayInfo{"Overlay #1", displayId 2, displayGroupId 0, type OVERLAY, uniqueId "overlay:1", app 720 x 480}
        """.trimMargin()

    private val surfaceFlingerDump = """
        |Display 4630946457447247251 (HWC display 0): port=147 pnpId=QCM displayName="primary"
        |Display 4630946457447247252 (HWC display 1): port=148 pnpId=QCM displayName="secondary"
        """.trimMargin()

    @Test fun logicalDisplayOneMapsToItsLocalUniqueId() {
        val ids = RearDisplayIdParser.resolve(displayDump, null)
        assertEquals(RearDisplayIds(1, "4630946457447247252"), ids)
    }

    @Test fun mappingIgnoresNonLocalDisplaysAndDisplayGroupIds() {
        val mapping = RearDisplayIdParser.parseLogicalMapping(displayDump)
        assertEquals(mapOf(0 to "4630946457447247251", 1 to "4630946457447247252"), mapping)
    }

    @Test fun fallsBackToSurfaceFlingerExcludingPrimary() {
        val onlyPrimary = displayDump.lines().filter { "displayId 0" in it }.joinToString("\n")
        assertEquals(
            RearDisplayIds(1, "4630946457447247252"),
            RearDisplayIdParser.resolve(onlyPrimary, surfaceFlingerDump),
        )
    }

    @Test fun surfaceFlingerOnlyFallbackDropsHwcZero() {
        assertEquals(
            RearDisplayIds(1, "4630946457447247252"),
            RearDisplayIdParser.resolve("", surfaceFlingerDump),
        )
    }

    @Test fun ambiguousOrMissingOutputFails() {
        assertNull(RearDisplayIdParser.resolve("", null))
        assertNull(RearDisplayIdParser.resolve("garbage", "nothing here"))
        val threeDisplays = surfaceFlingerDump +
            "\nDisplay 4630946457447247253 (HWC display 2): port=149 displayName=\"x\""
        assertNull(RearDisplayIdParser.resolve("", threeDisplays))
    }

    @Test fun recordScriptUsesBothIdsAndSignalChecksProcessName() {
        val output = File("clip-2.mp4")
        val script = RearRecordScripts.record(RearDisplayIds(1, "4630946457447247252"), output, 120)
        assertTrue(script.contains("screenrecord --display-id 4630946457447247252 --time-limit 120 '${output.absolutePath}'"))
        assertTrue(script.contains("input -d 1 keyevent KEYCODE_WAKEUP"))
        assertTrue(script.contains("echo $$\n"))
        val signal = RearRecordScripts.signal(1234, "INT")
        assertTrue(signal.contains("/proc/1234/comm"))
        assertTrue(signal.contains("kill -INT 1234"))
        assertFalse(signal.contains("-9"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun recordScriptRejectsNonNumericPhysicalId() {
        RearRecordScripts.record(RearDisplayIds(1, "1; rm -rf /"), File("clip.mp4"), 180)
    }

    @Test fun durationFormatting() {
        assertEquals("00:00", formatDuration(0))
        assertEquals("01:05", formatDuration(65))
        assertEquals("03:00", formatDuration(180))
    }

    @Test fun resumedTimerCountsOnlyRecordedSegments() {
        val first = RearRecorderState.Recording(segmentStartMs = 1000, previousMs = 0)
        val pausedAt = first.elapsedAt(5500)
        val resumed = RearRecorderState.Recording(segmentStartMs = 30000, previousMs = pausedAt)
        assertEquals(4500L, resumed.elapsedAt(30000))
        assertEquals(6250L, resumed.elapsedAt(31750))
        assertEquals(6250L, 31750 - resumed.startedAtElapsed)
    }

    @Test fun resumedTimerHonorsTotalLimit() {
        val last = RearRecorderState.Recording(segmentStartMs = 500000, previousMs = 179750)
        assertEquals(179750L, last.elapsedAt(499999))
        assertEquals(179999L, last.elapsedAt(500249))
        assertEquals(180000L, last.elapsedAt(500250))
        assertEquals(180000L, last.elapsedAt(510000))
    }
}
