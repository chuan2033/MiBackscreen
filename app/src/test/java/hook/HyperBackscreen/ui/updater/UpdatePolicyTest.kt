package hook.HyperBackscreen.ui.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {

    @Test
    fun updateTypeFallsBackToOptional() {
        assertEquals(UpdateType.FORCE, UpdateType.of(" Force "))
        assertEquals(UpdateType.RECOMMENDED, UpdateType.of("recommended"))
        assertEquals(UpdateType.OPTIONAL, UpdateType.of(""))
        assertEquals(UpdateType.OPTIONAL, UpdateType.of("urgent"))
    }

    @Test
    fun resumesOnlyPartialFiles() {
        assertEquals(0L, UpdatePolicy.resumeOffset(0L, 1000L))
        assertEquals(400L, UpdatePolicy.resumeOffset(400L, 1000L))
        assertEquals(0L, UpdatePolicy.resumeOffset(1000L, 1000L))
        assertEquals(0L, UpdatePolicy.resumeOffset(1200L, 1000L))
        assertEquals(400L, UpdatePolicy.resumeOffset(400L, 0L))
    }

    @Test
    fun checksumComparisonIgnoresCaseAndAcceptsMissingValue() {
        assertTrue(UpdatePolicy.sha256Matches("ABCDEF", "abcdef"))
        assertTrue(UpdatePolicy.sha256Matches("", "abcdef"))
        assertFalse(UpdatePolicy.sha256Matches("abcdef", "abcdee"))
    }

    @Test
    fun fractionNeedsKnownTotal() {
        assertNull(UpdatePolicy.fraction(100L, 0L))
        assertEquals(0.25f, UpdatePolicy.fraction(250L, 1000L)!!, 0.0001f)
        assertEquals(1f, UpdatePolicy.fraction(1200L, 1000L)!!, 0.0001f)
    }

    @Test
    fun releaseAgeUsesRelativeTimeWithinAWeek() {
        val now = 1_000_000_000_000L
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        assertEquals(ReleaseAge.JustNow, UpdatePolicy.releaseAge(now - 30_000L, now))
        assertEquals(ReleaseAge.Minutes(17), UpdatePolicy.releaseAge(now - 17 * minute, now))
        assertEquals(ReleaseAge.Hours(3), UpdatePolicy.releaseAge(now - 3 * hour - minute, now))
        assertEquals(ReleaseAge.Days(6), UpdatePolicy.releaseAge(now - 6 * day, now))
        assertEquals(ReleaseAge.OnDate(now - 7 * day), UpdatePolicy.releaseAge(now - 7 * day, now))
        assertEquals(ReleaseAge.OnDate(now + hour), UpdatePolicy.releaseAge(now + hour, now))
    }

    @Test
    fun versionMetaSkipsTitlesThatAlreadyNameTheVersion() {
        assertTrue(UpdatePolicy.showVersionMeta("1.4.1", "秋季更新"))
        assertFalse(UpdatePolicy.showVersionMeta("1.4.1", "Farside 1.4.1"))
        assertFalse(UpdatePolicy.showVersionMeta("1.4.1", ""))
        assertFalse(UpdatePolicy.showVersionMeta("", "秋季更新"))
    }
}
