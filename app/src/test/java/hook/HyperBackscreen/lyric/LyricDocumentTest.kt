package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricDocumentTest {
    @Test fun splitsCjkPerCharacterAndKeepsPunctuationWithPreviousToken() {
        assertEquals(listOf("你", "好，", "世", "界"), LyricWordTiming.split("你好，世界"))
    }

    @Test fun splitsLatinByWordsKeepingTrailingSpaces() {
        assertEquals(listOf("Hello ", "world!"), LyricWordTiming.split("Hello world!"))
    }

    @Test fun splitsMixedScriptsAtScriptBoundaries() {
        assertEquals(listOf("我", "爱", "you"), LyricWordTiming.split("我爱you"))
        assertEquals(listOf("你，", "hello"), LyricWordTiming.split("你，hello"))
    }

    @Test fun splitRoundTripsOriginalText() {
        val text = "  Don't stop 别停下 — me now!  "
        assertEquals(text, LyricWordTiming.split(text).joinToString(""))
    }

    @Test fun synthesizedWordsCoverTheSungPartInOrder() {
        val words = LyricWordTiming.synthesize("一二三四", 1_000, 5_000)
        assertEquals(4, words.size)
        assertTrue(words.first().start >= 1_000)
        assertTrue(words.last().end <= 5_000)
        words.zipWithNext().forEach { (a, b) -> assertTrue(a.end <= b.start + 1) }
        // 每个汉字一份，时长相同。
        val durations = words.map { it.duration }
        assertTrue(durations.max() - durations.min() <= 2)
    }

    @Test fun latinWordsGetWeightByLength() {
        val words = LyricWordTiming.synthesize("a extraordinary", 0, 10_000)
        assertTrue(words[1].duration > words[0].duration * 3)
    }

    @Test fun keepsPublisherWordTimingWhenItMatchesTheLine() {
        val document = LyricDocument.of(
            listOf(
                RawLyricLine(
                    "你好", 1_000, 3_000,
                    words = listOf(LyricWord("你", 1_000, 1_800), LyricWord("好", 1_800, 2_900)),
                ),
            ),
            null,
        )!!
        val line = document.lines.single()
        assertTrue(line.wordTimed)
        assertEquals(LyricWord("好", 1_800, 2_900), line.words[1])
    }

    @Test fun shiftsRelativeWordTiming() {
        val document = LyricDocument.of(
            listOf(
                RawLyricLine(
                    "你好", 10_000, 12_000,
                    words = listOf(LyricWord("你", 0, 900), LyricWord("好", 900, 1_800)),
                ),
            ),
            null,
        )!!
        assertEquals(10_000L, document.lines.single().words[0].start)
        assertEquals(11_800L, document.lines.single().words[1].end)
    }

    @Test fun fallsBackToSynthesizedWordsWhenPublisherWordsDoNotSpellTheLine() {
        val document = LyricDocument.of(
            listOf(RawLyricLine("你好", 0, 2_000, words = listOf(LyricWord("别的", 0, 2_000)))),
            null,
        )!!
        assertFalse(document.lines.single().wordTimed)
        assertEquals(listOf("你", "好"), document.lines.single().words.map { it.text })
    }

    @Test fun fillsMissingWordEndFromNextWord() {
        val words = LyricWordTiming.normalize(
            listOf(LyricWord("a ", 0, 0), LyricWord("b", 500, 0)), 0, 1_000, "a b",
        )!!
        assertEquals(500L, words[0].end)
        assertEquals(1_000L, words[1].end)
    }

    @Test fun resolvesLineEndFromNextLineAndLastLineFallback() {
        val document = LyricDocument.of(
            listOf(RawLyricLine("一", 0, 0), RawLyricLine("二", 2_000, -1)),
            null,
        )!!
        assertEquals(2_000L, document.lines[0].end)
        assertEquals(2_000L + LyricDocument.LAST_LINE_FALLBACK_MS, document.lines[1].end)
    }

    @Test fun dropsBlankLinesAndTakesFirstTextLine() {
        val document = LyricDocument.of(
            listOf(RawLyricLine("  ", 0, 1_000), RawLyricLine("原文\n译文", 1_000, 2_000)),
            null,
        )!!
        assertEquals(listOf("原文"), document.lines.map { it.text })
    }

    @Test fun returnsNullForEmptyInput() {
        assertNull(LyricDocument.of(emptyList(), null))
        assertNull(LyricDocument.of(listOf(RawLyricLine(null, 0, 1)), null))
    }

    @Test fun detectsInterludesLongerThanThreshold() {
        val document = LyricDocument.of(
            listOf(
                RawLyricLine("前奏后第一句", 8_000, 10_000),
                RawLyricLine("紧接着", 10_000, 12_000),
                RawLyricLine("间奏后", 20_000, 22_000),
            ),
            null,
        )!!
        val intro = document.interludeAt(3_000)
        assertNotNull(intro)
        assertEquals(0, intro!!.nextIndex)
        assertNull(document.interludeAt(11_000))
        val gap = document.interludeAt(15_000)!!
        assertEquals(12_000L, gap.start)
        assertEquals(20_000L, gap.end)
        assertEquals(2, gap.nextIndex)
        assertEquals(0.375f, gap.progress(15_000), 0.001f)
    }

    @Test fun wordFillIsClampedAndLinear() {
        val word = LyricWord("字", 1_000, 2_000)
        assertEquals(0f, word.fill(500), 0f)
        assertEquals(0.5f, word.fill(1_500), 0.0001f)
        assertEquals(1f, word.fill(3_000), 0f)
    }

    @Test fun belongsToCardMatchesPublisherOrTitle() {
        val pushed = LyricLineUpdate(LyricSession("com.a", "1"), "x")
        assertTrue(RearLyricPolicy.belongsToCard(pushed, "com.a", null))
        assertFalse(RearLyricPolicy.belongsToCard(pushed, "com.b", null))
        val pulled = LyricLineUpdate(LyricSession(null, null), "x", title = "歌名")
        assertTrue(RearLyricPolicy.belongsToCard(pulled, "com.b", " 歌名 "))
        assertFalse(RearLyricPolicy.belongsToCard(pulled, "com.b", "别的歌"))
    }
}
