package hook.HyperBackscreen.rearmusic

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.palette.graphics.Palette
import kotlin.math.max

/**
 * 卡片背景：极度缩小后再放大的封面（等效于大半径模糊，只算一次），上面叠一层按封面配色缓慢流动的
 * AGSL 网格渐变，最上面一层压暗保证白字可读。没有封面时只画流动渐变（默认配色）。
 *
 * 只在背屏中心主线程使用；[prepare] 里的取色由调用方放到后台线程。
 */
internal class RearMusicBackdrop {
    /**
     * 后台线程准备好的一套素材：缩小的封面、四个配色，以及给背屏电量环用的醒目色 [vivid]
     * （高亮度、饱和度适中，叠在任意壁纸上都看得清）。
     */
    class Assets(val blurred: Bitmap?, val colors: IntArray, val vivid: Int)

    private val shader = RuntimeShader(FLOW_SHADER)
    private val shaderPaint = Paint().apply { this.shader = this@RearMusicBackdrop.shader }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val scrimPaint = Paint()
    private val matrix = Matrix()

    private var current: Assets = DEFAULT_ASSETS
    /** 切歌时旧素材淡出：0 = 只有旧的，1 = 只有新的。 */
    private var previous: Assets? = null
    private var crossfade = 1f

    val isTransitioning: Boolean get() = previous != null

    /** 进度条用的强调色：封面的鲜艳色提亮，压在深色背景上仍然醒目。 */
    val accentColor: Int
        get() {
            val hsv = FloatArray(3)
            Color.colorToHSV(current.colors[0], hsv)
            hsv[1] = hsv[1].coerceIn(0.25f, 0.6f)
            hsv[2] = 1f
            return Color.HSVToColor(hsv)
        }

    fun setAssets(assets: Assets?, animate: Boolean) {
        val next = assets ?: DEFAULT_ASSETS
        if (next === current) return
        previous = if (animate) current else null
        crossfade = if (animate) 0f else 1f
        current = next
    }

    /** 推进切歌淡入淡出。 */
    fun step(seconds: Float) {
        if (previous == null) return
        crossfade = (crossfade + seconds / CROSSFADE_SECONDS).coerceAtMost(1f)
        if (crossfade >= 1f) previous = null
    }

    /** [opacity] 是整层背景的不透明度（进息屏时淡出到下面的黑底）。 */
    fun draw(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, opacity: Float = 1f) {
        if (opacity <= 0f) return
        val full = (opacity * 255).toInt()
        val old = previous
        if (old != null) {
            drawLayer(canvas, old, width, height, timeSeconds, full)
            drawLayer(canvas, current, width, height, timeSeconds, (crossfade * full).toInt())
        } else {
            drawLayer(canvas, current, width, height, timeSeconds, full)
        }
        scrimPaint.color = Color.argb((SCRIM_ALPHA * opacity).toInt(), 0, 0, 0)
        canvas.drawRect(0f, 0f, width, height, scrimPaint)
    }

    private fun drawLayer(canvas: Canvas, assets: Assets, width: Float, height: Float, time: Float, alpha: Int) {
        val blurred = assets.blurred
        if (blurred != null && !blurred.isRecycled) {
            // 居中裁切铺满。
            val scale = max(width / blurred.width, height / blurred.height)
            matrix.reset()
            matrix.postScale(scale, scale)
            matrix.postTranslate((width - blurred.width * scale) / 2f, (height - blurred.height * scale) / 2f)
            bitmapPaint.alpha = alpha
            canvas.drawBitmap(blurred, matrix, bitmapPaint)
        }
        val colors = assets.colors
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("time", time)
        for (index in 0 until 4) {
            val color = colors[index % colors.size]
            shader.setFloatUniform(
                "c$index",
                Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f,
            )
        }
        // 有封面时渐变半透明叠在封面上，没有封面时完全不透明。
        val layerAlpha = if (blurred != null) FLOW_ALPHA_OVER_ART else 255
        shaderPaint.alpha = alpha * layerAlpha / 255
        canvas.drawRect(0f, 0f, width, height, shaderPaint)
    }

    companion object {
        private const val CROSSFADE_SECONDS = 0.8f
        private const val SCRIM_ALPHA = 70
        private const val FLOW_ALPHA_OVER_ART = 150
        /** 封面缩到这个边长再放大，效果接近半径为卡片高度 1/6 的模糊。 */
        private const val BLUR_EDGE = 24

        private val DEFAULT_ASSETS = Assets(
            blurred = null,
            colors = intArrayOf(0xFF2B3A55.toInt(), 0xFF4A2F55.toInt(), 0xFF1F4B4B.toInt(), 0xFF3A2A3A.toInt()),
            vivid = Color.WHITE,
        )

        /** 后台线程调用：缩小封面、取色。封面为空返回 null（用默认配色）。 */
        fun prepare(artwork: Bitmap?): Assets? {
            if (artwork == null || artwork.isRecycled || artwork.width <= 0 || artwork.height <= 0) return null
            val source = if (artwork.config == Bitmap.Config.HARDWARE) artwork.copy(Bitmap.Config.ARGB_8888, false) else artwork
            source ?: return null
            // 分两次缩小，避免一次缩太多出现锯齿和闪点。
            val middle = Bitmap.createScaledBitmap(source, 96, 96, true)
            val small = Bitmap.createScaledBitmap(middle, BLUR_EDGE, BLUR_EDGE, true)
            val palette = Palette.from(middle).maximumColorCount(16).generate()
            if (middle !== source) middle.recycle()
            if (source !== artwork) source.recycle()
            val fallback = palette.getDominantColor(0xFF2B3A55.toInt())
            val picks = listOf(
                palette.getVibrantColor(fallback),
                palette.getDarkVibrantColor(fallback),
                palette.getMutedColor(fallback),
                palette.getDarkMutedColor(fallback),
            ).map(::tame)
            val vividSource = palette.vibrantSwatch?.rgb ?: palette.lightVibrantSwatch?.rgb ?: fallback
            return Assets(small, picks.toIntArray(), vivid(vividSource))
        }

        /**
         * 电量环用的颜色：亮度拉满、饱和度收进适中区间，细线条在壁纸上也醒目。封面本身接近黑白时不硬造色相，
         * 给接近白色的浅灰。
         */
        private fun vivid(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            if (hsv[1] < GRAY_SATURATION) return Color.HSVToColor(floatArrayOf(hsv[0], 0f, 0.94f))
            hsv[1] = hsv[1].coerceIn(0.4f, 0.8f)
            hsv[2] = hsv[2].coerceAtLeast(0.95f)
            return Color.HSVToColor(hsv)
        }

        /** 饱和度低于它按黑白封面处理。 */
        private const val GRAY_SATURATION = 0.12f

        /** 太亮的颜色压暗、太灰的保持原样：背景上要放白字。 */
        private fun tame(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[2] = hsv[2].coerceIn(0.18f, 0.72f)
            hsv[1] = (hsv[1] * 1.1f).coerceAtMost(0.85f)
            return Color.HSVToColor(hsv)
        }

        /**
         * 四个色团在画面里缓慢漂移，按距离加权混色。time 以秒计，周期约一分钟，不会有明显的循环感。
         */
        private const val FLOW_SHADER = """
uniform float2 size;
uniform float time;
uniform float3 c0;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

float weight(float2 uv, float2 center) {
    float2 d = uv - center;
    return 1.0 / (0.035 + dot(d, d) * 3.2);
}

half4 main(float2 coord) {
    float aspect = size.x / size.y;
    float2 uv = coord / size;
    uv.x *= aspect;
    float t = time * 0.11;
    float2 p0 = float2(aspect * (0.22 + 0.18 * sin(t * 1.30)), 0.28 + 0.22 * cos(t * 1.10));
    float2 p1 = float2(aspect * (0.78 + 0.16 * cos(t * 0.90)), 0.26 + 0.24 * sin(t * 1.70));
    float2 p2 = float2(aspect * (0.30 + 0.22 * cos(t * 1.50)), 0.78 + 0.18 * sin(t * 0.80));
    float2 p3 = float2(aspect * (0.74 + 0.20 * sin(t * 1.20)), 0.74 + 0.20 * cos(t * 1.40));
    float w0 = weight(uv, p0);
    float w1 = weight(uv, p1);
    float w2 = weight(uv, p2);
    float w3 = weight(uv, p3);
    float3 color = (c0 * w0 + c1 * w1 + c2 * w2 + c3 * w3) / (w0 + w1 + w2 + w3);
    return half4(half3(color), 1.0);
}
"""
    }
}
