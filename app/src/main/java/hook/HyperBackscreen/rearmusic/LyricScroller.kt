package hook.HyperBackscreen.rearmusic

import kotlin.math.abs
import kotlin.math.exp

/**
 * 歌词区的滚动：自动跟随当前句时走弹簧；用户手指拖动时直接跟手，超出首尾按阻尼缩短；
 * 松手后按速度惯性滑行、速度指数衰减，滑出首尾或停下后越界部分由弹簧拉回。
 *
 * 数值是「歌词文档坐标里对准焦点的位置」，越大越往后。纯计算，单元测试直接覆盖。
 */
internal class LyricScroller {
    private val spring = Spring()
    /** 可以停留的范围：第一句到最后一句。 */
    private var min = 0f
    private var max = 0f
    /** 拖动中手指对应的位置（未加阻尼）。 */
    private var raw = 0f
    /** 惯性滑行速度（每秒），0 表示没有在滑行。 */
    private var velocity = 0f

    var dragging = false
        private set

    val value: Float get() = spring.value
    val target: Float get() = spring.target
    val flinging: Boolean get() = velocity != 0f
    val isSettled: Boolean get() = !dragging && velocity == 0f && spring.isSettled

    fun setBounds(start: Float, end: Float) {
        min = start
        max = maxOf(start, end)
    }

    /** 直接跳到 [position]（首次布局、切歌）。 */
    fun snapTo(position: Float) {
        velocity = 0f
        spring.snapTo(position)
    }

    /** 弹簧滚到 [position]（自动跟随当前句）。会打断惯性滑行。 */
    fun animateTo(position: Float) {
        velocity = 0f
        spring.animateTo(position)
    }

    fun startDrag() {
        dragging = true
        velocity = 0f
        raw = unband(spring.value)
        spring.snapTo(spring.value)
    }

    /** 手指移动 [delta]（向上为正，内容往后滚）。 */
    fun dragBy(delta: Float) {
        if (!dragging) return
        raw += delta
        spring.snapTo(band(raw))
    }

    /** 松手，[releaseVelocity] 为内容滚动速度（每秒，向后为正）。 */
    fun release(releaseVelocity: Float) {
        if (!dragging) return
        dragging = false
        val current = spring.value
        if (current < min || current > max) {
            spring.animateTo(current.coerceIn(min, max))
        } else if (abs(releaseVelocity) >= MIN_FLING_VELOCITY) {
            velocity = releaseVelocity.coerceIn(-MAX_FLING_VELOCITY, MAX_FLING_VELOCITY)
        }
    }

    fun step(seconds: Float) {
        if (dragging) return
        if (velocity == 0f) {
            spring.step(seconds)
            return
        }
        val dt = seconds.coerceIn(0f, MAX_FRAME_SECONDS)
        val decay = exp(-FRICTION * dt)
        // 指数衰减速度在 dt 内走过的距离。
        val next = spring.value + velocity * (1f - decay) / FRICTION
        velocity *= decay
        spring.snapTo(next)
        if (next < min || next > max) {
            velocity = 0f
            spring.animateTo(next.coerceIn(min, max))
        } else if (abs(velocity) < STOP_VELOCITY) {
            velocity = 0f
        }
    }

    /** 拖过首尾时只走手指位移的一部分。 */
    private fun band(position: Float): Float = when {
        position < min -> min - (min - position) * OVERSCROLL_RATIO
        position > max -> max + (position - max) * OVERSCROLL_RATIO
        else -> position
    }

    private fun unband(position: Float): Float = when {
        position < min -> min - (min - position) / OVERSCROLL_RATIO
        position > max -> max + (position - max) / OVERSCROLL_RATIO
        else -> position
    }

    companion object {
        const val OVERSCROLL_RATIO = 0.35f
        /** 惯性滑行的摩擦系数（每秒）：速度每秒衰减到 e^-FRICTION。 */
        const val FRICTION = 4.2f
        const val MIN_FLING_VELOCITY = 160f
        const val MAX_FLING_VELOCITY = 6_000f
        const val STOP_VELOCITY = 18f
        private const val MAX_FRAME_SECONDS = 0.25f
    }
}
