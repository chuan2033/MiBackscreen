package hook.HyperBackscreen.rearmusic

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 一维弹簧，用于歌词换句时的滚动和缩放。按帧步进，时间步长过大时拆成小步，避免掉帧后数值发散。
 * [dampingRatio] 小于 1 时会略微回弹。
 */
internal class Spring(
    private val stiffness: Float = 220f,
    private val dampingRatio: Float = 0.82f,
) {
    var value: Float = 0f
        private set
    var target: Float = 0f
        private set
    private var velocity = 0f

    val isSettled: Boolean get() = abs(target - value) < SETTLE_DISTANCE && abs(velocity) < SETTLE_VELOCITY

    /** 直接跳到 [position]，不做动画（首次布局、切歌）。 */
    fun snapTo(position: Float) {
        value = position
        target = position
        velocity = 0f
    }

    fun animateTo(position: Float) {
        target = position
    }

    /** 前进 [seconds] 秒。 */
    fun step(seconds: Float) {
        var remaining = seconds.coerceIn(0f, MAX_FRAME_SECONDS)
        val damping = 2f * dampingRatio * sqrt(stiffness)
        while (remaining > 0f) {
            val dt = minOf(remaining, MAX_STEP_SECONDS)
            val force = -stiffness * (value - target) - damping * velocity
            velocity += force * dt
            value += velocity * dt
            remaining -= dt
        }
        if (isSettled) {
            value = target
            velocity = 0f
        }
    }

    private companion object {
        const val MAX_STEP_SECONDS = 1f / 240f
        const val MAX_FRAME_SECONDS = 0.25f
        const val SETTLE_DISTANCE = 0.25f
        const val SETTLE_VELOCITY = 2f
    }
}
