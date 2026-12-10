package hook.HyperBackscreen.rearmusic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RearMusicLayoutTest {
    /** 等宽：每个字符 10。 */
    private val measure: (String) -> Float = { it.length * 10f }

    @Test fun wrapsTokensIntoRowsWithoutCountingTrailingSpaces() {
        val layout = LyricRowLayout.of(listOf("ab ", "cd ", "ef"), 50f, measure)
        // "ab cd" 可见宽度 50，正好放下；"ef" 换到第二行。
        assertArrayEquals(intArrayOf(0, 0, 1), layout.row)
        assertArrayEquals(floatArrayOf(0f, 30f, 0f), layout.x, 0f)
        assertArrayEquals(floatArrayOf(50f, 20f), layout.rowWidths, 0f)
    }

    @Test fun oversizedTokenTakesItsOwnRow() {
        val layout = LyricRowLayout.of(listOf("a ", "abcdefghij", "b"), 50f, measure)
        assertArrayEquals(intArrayOf(0, 1, 2), layout.row)
        assertEquals(3, layout.rowCount)
    }

    @Test fun emptyTokensProduceOneEmptyRow() {
        val layout = LyricRowLayout.of(emptyList(), 50f, measure)
        assertEquals(1, layout.rowCount)
        assertEquals(0f, layout.rowWidths[0], 0f)
    }

    @Test fun springSettlesOnTargetWithoutDiverging() {
        val spring = Spring()
        spring.snapTo(0f)
        spring.animateTo(100f)
        var maxValue = 0f
        repeat(120) {
            spring.step(1f / 60f)
            maxValue = maxOf(maxValue, spring.value)
        }
        assertTrue(spring.isSettled)
        assertEquals(100f, spring.value, 0f)
        // 略有回弹但不超过 10%。
        assertTrue(maxValue < 110f)
    }

    @Test fun springSurvivesLongFrameGap() {
        val spring = Spring()
        spring.animateTo(50f)
        spring.step(5f)
        assertTrue(spring.value.isFinite())
    }

    @Test fun geometryKeepsContentClearOfTheCamera() {
        val p2 = RearMusicGeometry.of(976f, 596f)!!
        assertEquals((976f - 696f) / 976f, RearMusicGeometry.leftRatio(976f, 596f), 0.0001f)
        assertTrue(p2.contentLeft >= 280f)
        assertTrue(p2.contentRight <= 976f)
        assertEquals((904f - 625f) / 904f, RearMusicGeometry.leftRatio(904f, 572f), 0.0001f)
        assertNull(RearMusicGeometry.of(0f, 596f))
    }

    @Test fun progressBarKeepsClearOfTheRoundedCorner() {
        // 实机背屏：右下角圆角半径 101，圆心 (875, 495)。
        val g = RearMusicGeometry.of(976f, 596f, RearMusicGeometry.Corner(875f, 495f, 101f))!!
        val top = g.progressTop
        val bottom = top + g.progressHeight
        val arcX = 875f + kotlin.math.sqrt(101f * 101f - (bottom - 495f) * (bottom - 495f))
        val right = g.progressRight(top)
        assertTrue(right <= g.contentRight)
        assertEquals(arcX - RearMusicGeometry.CORNER_CLEARANCE * g.unit, right, 0.01f)
        // 横带在圆角之上时只受内容区限制。
        assertEquals(g.contentRight, g.progressRight(300f), 0f)
    }

    @Test fun progressBarFallsBackToFixedInsetWithoutCornerInfo() {
        val g = RearMusicGeometry.of(976f, 596f)!!
        assertEquals(976f - RearMusicGeometry.FALLBACK_CORNER_INSET, g.progressRight(g.progressTop), 0.01f)
    }

    @Test fun aodInfoBlockIsCenteredAndFits() {
        val g = RearMusicGeometry.of(976f, 596f)!!
        val top = g.aodCoverTop
        val bottom = g.aodArtistBaseline + g.aodArtistSize * 0.3f
        assertTrue(top > 0f)
        assertTrue(bottom < g.height)
        // 上下留白大致相等。
        assertTrue(kotlin.math.abs(top - (g.height - bottom)) < g.aodArtistSize)
        assertTrue(g.aodTitleBaseline > top + g.aodCoverSize)
    }

    @Test fun coverProgressTouchAreaCoversTheBarButNotTheButtonsOrCover() {
        val g = RearMusicGeometry.of(976f, 596f, RearMusicGeometry.Corner(875f, 495f, 101f))!!
        val center = g.coverProgressTop + g.progressHeight / 2f
        val mid = (g.contentLeft + g.progressRight(g.coverProgressTop)) / 2f
        assertTrue(g.hitsCoverProgress(mid, center))
        assertTrue(g.hitsCoverProgress(mid, center + 25f))
        assertTrue(!g.hitsCoverProgress(mid, g.buttonCenterY - g.buttonSize / 2f))
        assertTrue(!g.hitsCoverProgress(mid, g.coverTop + g.coverSize))
        assertTrue(!g.hitsCoverProgress(g.contentLeft - 100f, center))
    }

    @Test fun scrubFractionFollowsTheBarAndClamps() {
        val g = RearMusicGeometry.of(976f, 596f)!!
        val right = g.progressRight(g.coverProgressTop)
        assertEquals(0f, g.coverScrubFraction(g.contentLeft - 50f), 0f)
        assertEquals(1f, g.coverScrubFraction(right + 50f), 0f)
        assertEquals(0.5f, g.coverScrubFraction((g.contentLeft + right) / 2f), 0.0001f)
    }

    @Test fun lyricScrollerFollowsTheFingerAndResistsPastTheEnds() {
        val scroller = LyricScroller()
        scroller.setBounds(0f, 1000f)
        scroller.snapTo(500f)
        scroller.startDrag()
        scroller.dragBy(200f)
        assertEquals(700f, scroller.value, 0f)
        scroller.dragBy(500f)
        // 越过末尾 200：只走 200 × 阻尼系数。
        assertEquals(1000f + 200f * LyricScroller.OVERSCROLL_RATIO, scroller.value, 0.01f)
        scroller.release(0f)
        repeat(240) { scroller.step(1f / 60f) }
        assertTrue(scroller.isSettled)
        assertEquals(1000f, scroller.value, 0f)
    }

    @Test fun lyricScrollerFlingDecaysAndStopsInsideBounds() {
        val scroller = LyricScroller()
        scroller.setBounds(0f, 10_000f)
        scroller.snapTo(1000f)
        scroller.startDrag()
        scroller.release(2000f)
        assertTrue(scroller.flinging)
        repeat(300) { scroller.step(1f / 60f) }
        assertTrue(scroller.isSettled)
        // 总滑行距离不超过 v / 摩擦系数。
        val travelled = scroller.value - 1000f
        assertTrue(travelled > 0f && travelled <= 2000f / LyricScroller.FRICTION + 0.5f)
    }

    @Test fun lyricScrollerFlingPastTheEndSpringsBack() {
        val scroller = LyricScroller()
        scroller.setBounds(0f, 500f)
        scroller.snapTo(450f)
        scroller.startDrag()
        scroller.release(5000f)
        repeat(300) { scroller.step(1f / 60f) }
        assertTrue(scroller.isSettled)
        assertEquals(500f, scroller.value, 0f)
    }

    @Test fun slowReleaseDoesNotFling() {
        val scroller = LyricScroller()
        scroller.setBounds(0f, 1000f)
        scroller.snapTo(300f)
        scroller.startDrag()
        scroller.release(LyricScroller.MIN_FLING_VELOCITY / 2f)
        assertTrue(!scroller.flinging)
        assertTrue(scroller.isSettled)
        assertEquals(300f, scroller.value, 0f)
    }

    @Test fun geometryScalesWithHeight() {
        val full = RearMusicGeometry.of(976f, 596f)!!
        val half = RearMusicGeometry.of(488f, 298f)!!
        assertEquals(full.lyricFontSize / 2f, half.lyricFontSize, 0.001f)
        assertTrue(full.lyricTop < full.lyricBottom)
        assertTrue(full.buttonCenterX(0) < full.buttonCenterX(1))
        assertTrue(full.buttonCenterX(2) < full.contentRight)
    }
}
