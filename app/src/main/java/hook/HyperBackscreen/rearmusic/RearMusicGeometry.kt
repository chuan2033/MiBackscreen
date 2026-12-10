package hook.HyperBackscreen.rearmusic

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Farside 音乐卡片的版面。纯计算，不依赖 Android，单元测试直接覆盖。
 *
 * 背屏左侧是镜头，宿主音乐卡片模板按两种屏幕留出左侧空白：popsicle（976×596，可用宽 696）与
 * Q200（904×572，可用宽 625），按宽高比选更接近的一种。这里沿用同样的规则，内容只排在右侧可用区域里，
 * 背景铺满整张卡片。所有尺寸按卡片高度等比缩放，设计稿高度 [DESIGN_HEIGHT]。
 */
internal class RearMusicGeometry private constructor(
    val width: Float,
    val height: Float,
    /** 背屏右下角的物理圆角（卡片坐标）；拿不到时为 null，按 [FALLBACK_CORNER_INSET] 收进。 */
    private val bottomRightCorner: Corner?,
) {
    /** 圆角的圆心与半径。 */
    data class Corner(val centerX: Float, val centerY: Float, val radius: Float)
    /** 设计稿 1 像素对应的实际像素。 */
    val unit: Float = height / DESIGN_HEIGHT

    /** 内容区（避开镜头）左右边界。 */
    val contentLeft: Float = width * leftRatio(width, height) + 16f * unit
    val contentRight: Float = width - 40f * unit
    val contentWidth: Float get() = contentRight - contentLeft

    // ---- 歌词模式 ----
    val headerTop: Float = 44f * unit
    val headerCoverSize: Float = 84f * unit
    val headerCoverRadius: Float = 14f * unit
    val headerTextLeft: Float get() = contentLeft + headerCoverSize + 20f * unit
    val headerTitleSize: Float = 30f * unit
    val headerArtistSize: Float = 23f * unit
    val lyricTop: Float get() = headerTop + headerCoverSize + 30f * unit
    val lyricBottom: Float = height - 52f * unit
    val lyricFontSize: Float = 50f * unit
    val lyricLineGap: Float = 22f * unit
    val translationFontSize: Float = 26f * unit
    /** 当前句的上沿放在歌词区里的这个位置（比例），上面留一句已唱过的。 */
    val lyricFocusRatio: Float = 0.28f
    val progressHeight: Float = 5f * unit
    val progressTop: Float = height - 40f * unit

    /**
     * 从 [top] 到 [top] + [progressHeight] 这一条横带的右端：不超过内容区，并且离右下角圆角的弧线至少
     * [CORNER_CLEARANCE]（按设计稿缩放）。横带不在圆角范围内时就是内容区右边界。
     */
    fun progressRight(top: Float): Float {
        val clearance = CORNER_CLEARANCE * unit
        val corner = bottomRightCorner ?: return min(contentRight, width - FALLBACK_CORNER_INSET * unit)
        val bottom = top + progressHeight
        if (bottom <= corner.centerY) return min(contentRight, corner.centerX + corner.radius - clearance)
        val dy = bottom - corner.centerY
        if (dy >= corner.radius) return min(contentRight, corner.centerX - clearance)
        val arcX = corner.centerX + sqrt(corner.radius * corner.radius - dy * dy)
        return min(contentRight, arcX - clearance)
    }

    // ---- 封面模式 ----
    val coverSize: Float = 240f * unit
    val coverTop: Float = 48f * unit
    val coverRadius: Float = 30f * unit
    val coverTextLeft: Float get() = contentLeft + coverSize + 36f * unit
    val coverTitleSize: Float = 42f * unit
    val coverArtistSize: Float = 29f * unit
    /** 进度条在封面下方、紧挨按钮区，下面一行是已播放 / 剩余时长。 */
    val coverProgressTop: Float = coverTop + coverSize + 52f * unit
    val timeLabelSize: Float = 22f * unit
    val timeLabelBaseline: Float get() = coverProgressTop + progressHeight + 32f * unit

    /** 拖动进度条时进度条加粗到这个高度。 */
    val scrubProgressHeight: Float = 12f * unit

    /** ([x], [y]) 是否按在封面模式的进度条上：上下各放宽 [PROGRESS_TOUCH_SLOP]，左右各放宽一半。 */
    fun hitsCoverProgress(x: Float, y: Float): Boolean {
        val slop = PROGRESS_TOUCH_SLOP * unit
        val center = coverProgressTop + progressHeight / 2f
        if (abs(y - center) > slop) return false
        return x >= contentLeft - slop / 2f && x <= progressRight(coverProgressTop) + slop / 2f
    }

    /** 手指在 [x] 时对应的进度（0 到 1）。 */
    fun coverScrubFraction(x: Float): Float {
        val left = contentLeft
        val right = progressRight(coverProgressTop)
        if (right <= left) return 0f
        return ((x - left) / (right - left)).coerceIn(0f, 1f)
    }
    /** 按钮的触控区边长；图标按它的一半左右绘制。 */
    val buttonSize: Float = 128f * unit
    val buttonCenterY: Float = height - 116f * unit

    /** 三个按钮（上一首、播放暂停、下一首）的中心 x，在内容区里均分。 */
    fun buttonCenterX(index: Int): Float {
        val spacing = contentWidth / 3f
        return contentLeft + spacing * (index + 0.5f)
    }

    // ---- 息屏 ----
    val aodLyricFontSize: Float = 44f * unit
    val aodCoverSize: Float = 176f * unit
    val aodTitleSize: Float = 40f * unit
    val aodArtistSize: Float = 30f * unit
    /** 息屏封面与歌名之间的距离。 */
    val aodCoverGap: Float = 30f * unit

    /** 息屏的封面、歌名、歌手作为一组在卡片里垂直居中：返回封面上沿。 */
    val aodCoverTop: Float
        get() {
            val block = aodCoverSize + aodCoverGap + aodTitleSize * 1.25f + aodArtistSize * 1.35f
            return (height - block) / 2f
        }
    val aodTitleBaseline: Float get() = aodCoverTop + aodCoverSize + aodCoverGap + aodTitleSize
    val aodArtistBaseline: Float get() = aodTitleBaseline + aodArtistSize * 1.45f

    companion object {
        const val DESIGN_HEIGHT = 596f

        private const val P2_WIDTH = 976f
        private const val P2_HEIGHT = 596f
        private const val P2_AVAILABLE = 696f
        private const val Q200_WIDTH = 904f
        private const val Q200_HEIGHT = 572f
        private const val Q200_AVAILABLE = 625f

        /** 进度条右端离圆角弧线的最小距离（设计稿像素）。 */
        const val CORNER_CLEARANCE = 24f

        /** 拿不到圆角信息时进度条右端离卡片右边的距离（设计稿像素，按 101 像素圆角估算）。 */
        const val FALLBACK_CORNER_INSET = 64f

        /** 进度条触控区在进度条上下各放宽的距离（设计稿像素）。 */
        const val PROGRESS_TOUCH_SLOP = 30f

        fun of(width: Float, height: Float, bottomRightCorner: Corner? = null): RearMusicGeometry? {
            if (width <= 0f || height <= 0f) return null
            return RearMusicGeometry(width, height, bottomRightCorner?.takeIf { it.radius > 0f })
        }

        /** 左侧镜头留白占卡片宽度的比例，与宿主音乐卡片模板的 isQ200 判断一致。 */
        fun leftRatio(width: Float, height: Float): Float {
            val ratio = width / height
            val q200 = abs(ratio - Q200_WIDTH / Q200_HEIGHT) < abs(ratio - P2_WIDTH / P2_HEIGHT)
            return if (q200) (Q200_WIDTH - Q200_AVAILABLE) / Q200_WIDTH else (P2_WIDTH - P2_AVAILABLE) / P2_WIDTH
        }
    }
}
