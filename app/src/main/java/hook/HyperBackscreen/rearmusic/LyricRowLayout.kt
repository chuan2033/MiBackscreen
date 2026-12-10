package hook.HyperBackscreen.rearmusic

/**
 * 把一句歌词的逐字单位排成若干行。纯计算：宽度由调用方的 [measure] 给出，单元测试用等宽字体模拟。
 *
 * 单个单位比整行还宽时（很长的拉丁单词）单独占一行，不再拆开；行尾的空格不计入这一行的宽度。
 */
internal class LyricRowLayout private constructor(
    /** 每个单位的左边 x（相对行首）。 */
    val x: FloatArray,
    /** 每个单位所在的行号。 */
    val row: IntArray,
    /** 每个单位的宽度（含尾随空格）。 */
    val width: FloatArray,
    /** 每行可见内容的宽度（不含行尾空格）。 */
    val rowWidths: FloatArray,
) {
    val rowCount: Int get() = rowWidths.size

    companion object {
        fun of(tokens: List<String>, maxWidth: Float, measure: (String) -> Float): LyricRowLayout {
            val count = tokens.size
            val x = FloatArray(count)
            val row = IntArray(count)
            val width = FloatArray(count)
            val rowWidths = ArrayList<Float>()
            var cursor = 0f
            var current = 0
            var visible = 0f
            for (index in 0 until count) {
                val token = tokens[index]
                val full = measure(token)
                val trimmed = token.trimEnd()
                val inked = if (trimmed.length == token.length) full else measure(trimmed)
                if (cursor > 0f && cursor + inked > maxWidth) {
                    rowWidths.add(visible)
                    current++
                    cursor = 0f
                    visible = 0f
                }
                x[index] = cursor
                row[index] = current
                width[index] = full
                visible = cursor + inked
                cursor += full
            }
            rowWidths.add(visible)
            return LyricRowLayout(x, row, width, rowWidths.toFloatArray())
        }
    }
}
