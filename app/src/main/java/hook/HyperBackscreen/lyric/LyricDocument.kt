package hook.HyperBackscreen.lyric

/**
 * 一首歌的完整歌词（带逐字时间、翻译、音译），供 Farside 音乐卡片逐字绘制。
 * 纯逻辑，不依赖 Android，单元测试直接覆盖。时间单位都是毫秒，取播放进度的同一时钟。
 */

/** 一个字（或一个拉丁单词，含尾随空格）。[end] 一定大于 [start]。 */
internal data class LyricWord(val text: String, val start: Long, val end: Long) {
    /** [position] 时这个字唱到了多少：0 没开始，1 唱完。 */
    fun fill(position: Long): Float = when {
        position <= start -> 0f
        position >= end -> 1f
        else -> (position - start).toFloat() / (end - start).toFloat()
    }

    val duration: Long get() = end - start
}

internal data class LyricLine(
    val text: String,
    val start: Long,
    val end: Long,
    val words: List<LyricWord>,
    val translation: String?,
    val phonetic: String?,
    /** 发布方给了逐字时间；false 时 [words] 按整行时长均分得到。 */
    val wordTimed: Boolean,
)

/** 发布方原样给出的一句，[words] 可能为空、可能是相对时间。 */
internal data class RawLyricLine(
    val text: String?,
    val start: Long,
    val end: Long,
    val words: List<LyricWord>? = null,
    val translation: String? = null,
    val phonetic: String? = null,
)

/** 两句之间（或第一句之前）足够长的空档。 */
internal data class LyricInterlude(val start: Long, val end: Long, val nextIndex: Int) {
    fun progress(position: Long): Float =
        ((position - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
}

internal class LyricDocument private constructor(
    val lines: List<LyricLine>,
    /** 歌词所属的歌名；和卡片正在播的歌名都已知且不同时不用（防止上一首残留）。 */
    val title: String?,
) {
    val hasWordTiming: Boolean get() = lines.any { it.wordTimed }
    val hasTranslation: Boolean get() = lines.any { !it.translation.isNullOrBlank() }

    /** [position] 时正在唱的那一句；还没到第一句返回 -1。 */
    fun indexAt(position: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].start <= position) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    /** [position] 落在足够长的空档里时返回这段空档，否则 null。 */
    fun interludeAt(position: Long): LyricInterlude? {
        if (lines.isEmpty()) return null
        val index = indexAt(position)
        if (index < 0) {
            val first = lines.first()
            return if (first.start >= INTERLUDE_MIN_MS) LyricInterlude(0L, first.start, 0) else null
        }
        val next = lines.getOrNull(index + 1) ?: return null
        val gapStart = lines[index].end
        if (position < gapStart) return null
        return if (next.start - gapStart >= INTERLUDE_MIN_MS) LyricInterlude(gapStart, next.start, index + 1) else null
    }

    private val texts: Set<String> by lazy {
        lines.mapTo(HashSet()) { it.text.trim() }
    }

    /** 歌词里有没有这一句（去掉首尾空白比较）。 */
    fun containsLine(text: String): Boolean = text.trim() in texts

    companion object {
        /** 空档至少这么长才显示间奏动画。 */
        const val INTERLUDE_MIN_MS = 5_000L

        /** 最后一句没有结束时间时按这么长算。 */
        const val LAST_LINE_FALLBACK_MS = 5_000L

        /** 有效的句子少于一句、时间全部相同时返回 null。 */
        fun of(raw: List<RawLyricLine>?, title: String?): LyricDocument? {
            if (raw.isNullOrEmpty()) return null
            val sorted = raw.asSequence()
                .filter { it.start >= 0 }
                .mapNotNull { line -> line.text?.let { normalizeText(it) }?.let { line to it } }
                .sortedBy { it.first.start }
                .toList()
            if (sorted.isEmpty()) return null
            if (sorted.size > 1 && sorted.first().first.start == sorted.last().first.start) return null
            val lines = sorted.mapIndexed { index, (line, text) ->
                val nextStart = sorted.getOrNull(index + 1)?.first?.start
                val end = resolveEnd(line.start, line.end, nextStart)
                val timed = LyricWordTiming.normalize(line.words, line.start, end, text)
                LyricLine(
                    text = text,
                    start = line.start,
                    end = end,
                    words = timed ?: LyricWordTiming.synthesize(text, line.start, end),
                    translation = line.translation?.let { normalizeText(it) },
                    phonetic = line.phonetic?.let { normalizeText(it) },
                    wordTimed = timed != null,
                )
            }
            return LyricDocument(lines, title?.trim()?.takeIf { it.isNotEmpty() })
        }

        private fun resolveEnd(start: Long, end: Long, nextStart: Long?): Long = when {
            end > start -> end
            nextStart != null && nextStart > start -> nextStart
            else -> start + LAST_LINE_FALLBACK_MS
        }

        /** 统一换行符后取第一行（有的发布方把翻译拼在第二行），去掉首尾空白，空串当没有。 */
        fun normalizeText(raw: String): String? {
            val first = raw.replace("\r\n", "\n").replace('\r', '\n')
                .split('\n')
                .firstOrNull { it.isNotBlank() }
                ?: return null
            return first.trim().takeIf { it.isNotEmpty() }
        }
    }
}

internal object LyricWordTiming {
    /** 相对时间判定的容差：第一个字比句子开始早这么多以上才当作相对时间。 */
    private const val RELATIVE_TOLERANCE_MS = 50L

    /**
     * 发布方给的逐字时间整理成绝对时间、按开始时间排序、补齐结束时间。不可用（为空、拼起来和整句对不上）返回 null。
     * 有的发布方给的是相对句子开始的时间：第一个字明显早于句子开始、整体平移后又落在句子范围里时按相对时间处理。
     */
    fun normalize(words: List<LyricWord>?, lineStart: Long, lineEnd: Long, lineText: String): List<LyricWord>? {
        val usable = words?.filter { it.text.isNotEmpty() && it.start >= 0 } ?: return null
        if (usable.isEmpty()) return null
        val joined = usable.joinToString("") { it.text }
        if (joined.trim() != lineText.trim()) return null
        val relative = lineStart > 0 &&
            usable.first().start < lineStart - RELATIVE_TOLERANCE_MS &&
            usable.last().start + lineStart <= lineEnd + RELATIVE_TOLERANCE_MS
        val shift = if (relative) lineStart else 0L
        val sorted = usable.map { it.copy(start = it.start + shift, end = if (it.end > 0) it.end + shift else 0L) }
            .sortedBy { it.start }
        return sorted.mapIndexed { index, word ->
            val next = sorted.getOrNull(index + 1)?.start ?: lineEnd
            val end = when {
                word.end > word.start -> word.end
                next > word.start -> next
                else -> word.start + 1
            }
            word.copy(end = end)
        }
    }

    /**
     * 只有整句时间时按字符权重均分：中日韩文字每个字一份；拉丁单词按字母数的一半算（单词读得比汉字快），
     * 至少一份。开头 [LEAD_IN_RATIO] 和结尾留一点空白，看起来更像在唱。
     */
    fun synthesize(text: String, start: Long, end: Long): List<LyricWord> {
        val tokens = split(text)
        if (tokens.isEmpty()) return emptyList()
        val total = (end - start).coerceAtLeast(tokens.size.toLong())
        val singStart = start + (total * LEAD_IN_RATIO).toLong()
        val singEnd = end - (total * TAIL_RATIO).toLong()
        val span = (singEnd - singStart).coerceAtLeast(tokens.size.toLong())
        val weights = tokens.map(::weight)
        val sum = weights.sum()
        var cursor = singStart.toDouble()
        return tokens.mapIndexed { index, token ->
            val length = span * weights[index] / sum
            val wordStart = cursor.toLong()
            cursor += length
            val wordEnd = if (index == tokens.lastIndex) singStart + span else cursor.toLong()
            LyricWord(token, wordStart, wordEnd.coerceAtLeast(wordStart + 1))
        }
    }

    private const val LEAD_IN_RATIO = 0.02
    private const val TAIL_RATIO = 0.12

    private fun weight(token: String): Double {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return 0.2
        if (trimmed.codePoints().anyMatch(::isCjk)) return trimmed.codePointCount(0, trimmed.length).toDouble()
        val letters = trimmed.count { it.isLetterOrDigit() }
        return (letters / 2.0).coerceAtLeast(1.0)
    }

    /**
     * 切成逐字绘制的单位：中日韩文字一个字一份；拉丁等其它文字按空格切成单词，空格留在前一个单词末尾；
     * 标点跟在前一份后面（不单独占一份时间）。拼回去和原文完全一致。
     */
    fun split(text: String): List<String> {
        val tokens = ArrayList<StringBuilder>()
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val chars = String(Character.toChars(codePoint))
            index += chars.length
            val last = tokens.lastOrNull()
            when {
                isCjk(codePoint) -> tokens.add(StringBuilder(chars))
                Character.isWhitespace(codePoint) || isPunctuation(codePoint) ->
                    if (last != null) last.append(chars) else tokens.add(StringBuilder(chars))
                last != null && !endsWithBreak(last) && !isCjk(last.codePointAt(0)) -> last.append(chars)
                else -> tokens.add(StringBuilder(chars))
            }
        }
        return tokens.map { it.toString() }
    }

    private fun endsWithBreak(token: StringBuilder): Boolean {
        val codePoint = token.codePointBefore(token.length)
        return Character.isWhitespace(codePoint)
    }

    private fun isPunctuation(codePoint: Int): Boolean = when (Character.getType(codePoint)) {
        Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.DASH_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(),
        Character.OTHER_PUNCTUATION.toInt() -> true
        else -> false
    }

    fun isCjk(codePoint: Int): Boolean {
        val block = Character.UnicodeBlock.of(codePoint) ?: return false
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS ||
            block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
            block == Character.UnicodeBlock.HANGUL_JAMO ||
            block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
    }
}
