package hook.HyperBackscreen.rearmusic

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import hook.HyperBackscreen.lyric.LyricDocument
import hook.HyperBackscreen.lyric.LyricLine
import hook.HyperBackscreen.lyric.LyricWord
import hook.HyperBackscreen.lyric.LyricWordTiming
import hook.HyperBackscreen.lyric.ProgressAnchor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Farside 音乐卡片的画面，放在宿主音乐卡片的 MamlView 里、盖住 MAML 的绘制层。
 * 只在背屏中心主线程使用；数据由 [RearMusicCardHost] 推进来，按钮动作经 [onControl] 交还宿主卡片。
 *
 * 进出息屏有过渡：曲线与宿主音乐卡片模板一致（临界阻尼，进入 0.72 秒、退出 0.5 秒）。息屏时要显示的元素
 * （当前这句歌词，或封面与歌名歌手）从亮屏位置移动、缩放到息屏位置，其余元素与背景淡出到黑底。
 */
@SuppressLint("ViewConstructor")
internal class RearMusicCardView(
    context: Context,
    private val onControl: (String) -> Unit,
    /** 跳到指定位置（毫秒），经宿主卡片的 MediaController 发给播放器。 */
    private val onSeek: (Long) -> Unit,
    /** 绘制、逐帧回调或触摸出错：宿主侧摘下这张卡片、恢复原卡片。 */
    private val onFailure: (RearMusicCardView, Throwable) -> Unit,
) : View(context) {

    /** 卡片此刻的播放信息（来自宿主 MusicControl 元素）。 */
    data class Track(
        val title: String?,
        val artist: String?,
        val packageName: String?,
        val playing: Boolean,
        val duration: Long,
        val anchor: ProgressAnchor?,
        val artwork: Bitmap?,
        /** 播放器支持跳转（PlaybackState 带 ACTION_SEEK_TO）。 */
        val seekable: Boolean,
    )

    /** 当前可以显示的歌词：完整歌词（逐字），或者只有推送来的当前这一句。 */
    data class Lyrics(
        val document: LyricDocument?,
        val singleLine: String?,
        val anchor: ProgressAnchor?,
    )

    private enum class Mode { COVER, LYRIC }

    /** 封面与歌名歌手的一套摆放：亮屏封面模式、歌词模式顶部、息屏三处共用，过渡时逐项插值。 */
    private class InfoPlacement(
        val cover: RectF,
        val coverRadius: Float,
        val coverAlpha: Float,
        val titleSize: Float,
        val titleX: Float,
        val titleBaseline: Float,
        val titleAlpha: Float,
        val artistSize: Float,
        val artistX: Float,
        val artistBaseline: Float,
        val artistAlpha: Float,
        val textWidth: Float,
    )

    /** 一句歌词排好的版面（按亮屏字号换行），亮屏和息屏共用同一种换行，过渡时逐字插值。 */
    private class LinePlacement(
        val tokens: List<String>,
        val words: List<LyricWord>?,
        val layout: LyricRowLayout,
    )

    // ---- 外部状态 ----
    private var track: Track? = null
    private var lyrics: Lyrics? = null
    private var aod = false
    private var showLyricInAod = false
    private var active = false

    // ---- 绘制资源 ----
    private val backdrop = RearMusicBackdrop()
    private var geometry: RearMusicGeometry? = null
    private val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        color = Color.WHITE
    }
    private val translationPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        color = Color.WHITE
    }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        color = Color.WHITE
    }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        color = Color.WHITE
    }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        color = Color.WHITE
        // 等宽数字：走秒时文字不左右跳。
        fontFeatureSettings = "tnum"
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val artMatrix = Matrix()
    private val rect = RectF()
    private val lerpRect = RectF()
    private val iconPath = Path()

    // ---- 歌词排版缓存 ----
    private var laidOutDocument: LyricDocument? = null
    private var laidOutWidth = 0f
    private var blocks: List<LineBlock> = emptyList()
    private val scroll = LyricScroller()
    private var scrollReady = false
    private var focusIndex = -1
    /** 本帧歌词模式里当前句的位置（上沿），息屏过渡从这里出发；没有当前句为 null。 */
    private var drawnCurrent: LineBlock? = null
    private var drawnCurrentTop = 0f

    // ---- 模式与动画 ----
    private var userCover = false
    private var modeProgress = 0f // 0 = 封面模式，1 = 歌词模式
    private var lastFrameNanos = 0L
    private var lastDrawUptime = 0L
    private var flowTime = 0f
    private var looping = false

    /** 息屏程度：0 亮屏，1 息屏。按临界阻尼曲线从 [aodFrom] 走向 [aodTo]。 */
    private var aodProgress = 0f
    private var aodFrom = 0f
    private var aodTo = 0f
    private var aodElapsed = 0f
    private var aodOmega = 0f
    private var aodFrames = 0

    // ---- 拖动进度条 ----
    private var scrubbing = false
    private var scrubFraction = 0f
    /** 进度条加粗程度：0 正常，1 拖动中。 */
    private var scrubAmount = 0f
    /** 刚跳转过的位置：播放器回传新进度之前按它显示，[seekAnchorUntil] 之后作废。 */
    private var seekAnchor: ProgressAnchor? = null
    private var seekAnchorUntil = 0L

    // ---- 手动浏览歌词 ----
    /** 用户滚到了别处：不再自动跟随当前句，所有句子去掉模糊，停手 [BROWSE_HOLD_MS] 后回到当前句。 */
    private var browsing = false
    /** 浏览程度：0 自动跟随，1 浏览中，用于模糊与透明度过渡。 */
    private var browseAmount = 0f
    private var lyricDragging = false
    private var velocityTracker: VelocityTracker? = null
    private var lastTouchY = 0f
    private val endBrowse = Runnable { stopBrowsing() }

    private val revertToLyrics = Runnable {
        userCover = false
        updateLoop()
        invalidate()
    }
    private val aodRefresh = Runnable { invalidate(); scheduleAodRefresh() }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!looping || failed) return
            val seconds = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1e9f
            lastFrameNanos = frameTimeNanos
            try {
                advance(seconds)
            } catch (error: Throwable) {
                fail(error)
                return
            }
            if (looping) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** 出过一次错就不再绘制，等宿主侧摘下。 */
    private var failed = false

    private fun fail(error: Throwable) {
        if (failed) return
        failed = true
        stopLoop()
        post { onFailure(this, error) }
    }

    // ---- 输入 ----
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        // 盖在 MamlView 的绘制层上，触摸先到这里；不交给下面已经隐藏的 MAML 按钮。
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // ================= 外部接口 =================

    fun setTrack(next: Track) {
        val previous = track
        track = next
        // 播放器回传的状态和预期一致：以真实状态为准。
        if (optimisticPlaying == next.playing) optimisticPlaying = null
        if (previous?.artwork !== next.artwork) {
            RearMusicCardHost.prepareBackdrop(this, next.artwork, animate = previous != null)
        }
        contentDescription = listOfNotNull(next.title, next.artist).joinToString(" - ")
        updateLoop()
        invalidate()
    }

    fun setLyrics(next: Lyrics?) {
        val documentChanged = lyrics?.document !== next?.document
        lyrics = next
        if (documentChanged) {
            scrollReady = false
            cancelLyricGesture()
            stopBrowsing(animate = false)
        }
        updateLoop()
        invalidate()
        if (aod) scheduleAodRefresh()
    }

    /**
     * 息屏状态变化。[animate] 为 true 时（宿主发来 enterAod / exitAod）播放过渡；挂载时、开关变化时直接到位。
     */
    fun setAod(inAod: Boolean, lyricInAod: Boolean, animate: Boolean) {
        val changed = aod != inAod
        if (!changed && showLyricInAod == lyricInAod) return
        aod = inAod
        showLyricInAod = lyricInAod
        if (changed && inAod) {
            // 进息屏时手上的操作全部作废：不跳转，歌词回到当前句。
            cancelScrub()
            cancelLyricGesture()
            stopBrowsing(animate = false)
        }
        if (changed) {
            val target = if (inAod) 1f else 0f
            if (animate && isAttachedToWindow && isShown) {
                aodFrom = aodProgress
                aodTo = target
                aodElapsed = 0f
                aodFrames = 0
                aodOmega = (2.0 * PI / (if (inAod) AOD_ENTER_RESPONSE else AOD_EXIT_RESPONSE)).toFloat()
            } else {
                aodProgress = target
                aodTo = target
            }
        }
        removeCallbacks(aodRefresh)
        if (aod) scheduleAodRefresh()
        updateLoop()
        invalidate()
    }

    fun setActive(isActive: Boolean) {
        if (active == isActive) return
        active = isActive
        updateLoop()
        invalidate()
    }

    /** 背景素材在后台线程准备好之后由宿主侧回调。 */
    fun applyBackdrop(artwork: Bitmap?, assets: RearMusicBackdrop.Assets?, animate: Boolean) {
        if (track?.artwork !== artwork) return
        backdrop.setAssets(assets, animate && isShown && !aod)
        updateLoop()
        invalidate()
    }

    // ================= 生命周期 =================

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        removeCallbacks(toggleMode)
        togglePending = false
        removeCallbacks(revertToLyrics)
        removeCallbacks(aodRefresh)
        removeCallbacks(seekToLine)
        removeCallbacks(lyricLongPress)
        seekLinePending = false
        cancelScrub()
        cancelLyricGesture()
        stopBrowsing(animate = false)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible && aodAnimating()) {
            // 看不见了就不必播完过渡。
            aodProgress = aodTo
        }
        updateLoop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry()
    }

    private fun rebuildGeometry() {
        val corner = bottomRightCorner()
        geometry = RearMusicGeometry.of(width.toFloat(), height.toFloat(), corner)
        if (hook.HyperBackscreen.BuildConfig.DEBUG && width > 0) {
            android.util.Log.i(
                hook.HyperBackscreen.common.Constants.LOG_TAG,
                "Rear music card geometry: ${width}x$height corner=$corner progressRight=${geometry?.let { it.progressRight(it.progressTop) }}",
            )
        }
        laidOutDocument = null
        scrollReady = false
    }

    /**
     * 背屏右下角的物理圆角。卡片显示时铺满背屏，所以圆角就在卡片自己的右下角；只取系统给的半径。
     * 不用屏幕坐标换算：卡片挂上时还在背屏桌面的滚动位置上，屏幕坐标是临时值。
     */
    private fun bottomRightCorner(): RearMusicGeometry.Corner? = runCatching {
        val corner = display?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT) ?: return null
        val radius = corner.radius.toFloat()
        RearMusicGeometry.Corner(centerX = width - radius, centerY = height - radius, radius = radius)
    }.getOrNull()

    private fun updateLoop() {
        val visible = isAttachedToWindow && isShown
        val awake = active && !aod &&
            (track?.playing == true || !scroll.isSettled || backdrop.isTransitioning || modeAnimating() ||
                feedbackAnimating() || gestureAnimating())
        val want = visible && (aodAnimating() || awake)
        if (want == looping) return
        if (want) {
            looping = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else {
            stopLoop()
        }
    }

    private fun stopLoop() {
        looping = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun modeAnimating(): Boolean {
        val target = if (currentMode() == Mode.LYRIC) 1f else 0f
        return abs(modeProgress - target) > 0.001f
    }

    private fun aodAnimating(): Boolean = abs(aodProgress - aodTo) > 0.0005f

    /** 拖动进度条、浏览歌词，或者它们的过渡还没走完。 */
    private fun gestureAnimating(): Boolean =
        scrubbing || scrubAmount > 0f || browsing || browseAmount > 0f || lyricDragging

    private fun advance(seconds: Float) {
        val transitioning = aodAnimating()
        if (transitioning) {
            aodElapsed += seconds
            aodFrames++
            val x = aodOmega * aodElapsed
            val eased = 1f - (1f + x) * exp(-x)
            aodProgress = aodFrom + (aodTo - aodFrom) * eased
            if (abs(aodTo - aodProgress) < AOD_SETTLE) {
                aodProgress = aodTo
                if (hook.HyperBackscreen.BuildConfig.DEBUG) {
                    android.util.Log.i(
                        hook.HyperBackscreen.common.Constants.LOG_TAG,
                        "Rear music card ${if (aodTo >= 1f) "enter" else "exit"} AOD transition: " +
                            "$aodFrames frames in ${(aodElapsed * 1000).toInt()} ms",
                    )
                }
            }
        }
        if (track?.playing == true && !aod) flowTime += seconds
        backdrop.step(seconds)
        scroll.step(seconds)
        val target = if (currentMode() == Mode.LYRIC) 1f else 0f
        val delta = seconds / MODE_SWITCH_SECONDS
        modeProgress = if (modeProgress < target) min(target, modeProgress + delta) else max(target, modeProgress - delta)
        scrubAmount = approach(scrubAmount, if (scrubbing) 1f else 0f, seconds / SCRUB_GROW_SECONDS)
        browseAmount = approach(browseAmount, if (browsing) 1f else 0f, seconds / BROWSE_FADE_SECONDS)
        // 封面模式没有逐字动画，背景流动 30 帧足够。
        val now = SystemClock.uptimeMillis()
        val lyricMode = modeProgress > 0f
        if (transitioning || lyricMode || modeAnimating() || !scroll.isSettled || feedbackAnimating() ||
            gestureAnimating() || now - lastDrawUptime >= COVER_FRAME_MS
        ) {
            invalidate()
        }
        updateLoop()
    }

    // ================= 状态推导 =================

    private fun currentMode(): Mode = if (!userCover && usableLyrics() != null) Mode.LYRIC else Mode.COVER

    /** 可以显示的歌词；歌词不属于当前这首歌时返回 null。 */
    private fun usableLyrics(): Lyrics? {
        val value = lyrics ?: return null
        val document = value.document
        if (document != null && document.lines.isNotEmpty()) {
            val mine = document.title
            val theirs = track?.title?.trim()?.takeIf { it.isNotEmpty() }
            if (mine != null && theirs != null && mine != theirs && !document.containsLine(theirs)) {
                return value.singleLine?.let { value.copy(document = null) }
            }
            return value
        }
        return if (value.singleLine.isNullOrBlank()) null else value
    }

    private fun position(): Long {
        val pending = seekAnchor?.takeIf { SystemClock.uptimeMillis() < seekAnchorUntil }
        val anchor = ProgressAnchor.freshest(ProgressAnchor.freshest(track?.anchor, lyrics?.anchor), pending) ?: return 0L
        return anchor.positionAt(SystemClock.elapsedRealtime()) + VISUAL_LEAD_MS
    }

    /** 进度条和时长标签显示的位置：拖动中显示手指所在位置。 */
    private fun displayPosition(duration: Long): Long =
        if (scrubbing) (scrubFraction * duration).toLong() else position().coerceIn(0L, duration)

    // ================= 绘制 =================

    override fun onDraw(canvas: Canvas) {
        if (failed) return
        val saveCount = canvas.save()
        try {
            drawContent(canvas)
        } catch (error: Throwable) {
            fail(error)
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun drawContent(canvas: Canvas) {
        val g = geometry ?: return
        lastDrawUptime = SystemClock.uptimeMillis()
        val p = aodProgress
        val aodLine = if (showLyricInAod) aodLinePlacement(g) else null
        if (p >= 1f) {
            canvas.drawColor(Color.BLACK)
            if (aodLine != null) drawLineAt(canvas, g, aodLine, null, 0f, 1f) else drawInfo(canvas, aodInfo(g))
            return
        }
        val fade = 1f - p
        if (p > 0f) canvas.drawColor(Color.BLACK)
        backdrop.draw(canvas, g.width, g.height, flowTime, fade)
        val lyricAlpha = easeInOut(modeProgress)
        val lyricDominant = modeProgress >= 0.5f
        val transition = p > 0f
        // 过渡中，息屏要显示的元素由下面的插值来画，这里跳过。
        val skipInfo = transition && aodLine == null
        val skipCurrent = transition && aodLine != null && lyricDominant
        drawnCurrent = null
        if (lyricAlpha < 1f) {
            drawCoverMode(canvas, g, 1f - lyricAlpha, fade, skipInfo = skipInfo && !lyricDominant)
        }
        if (lyricAlpha > 0f) {
            drawLyricMode(canvas, g, lyricAlpha, fade, skipHeader = skipInfo && lyricDominant, skipCurrent = skipCurrent)
        }
        if (transition) drawAodTransition(canvas, g, p, aodLine, lyricDominant)
    }

    /** 亮屏 → 息屏之间的中间画面：要保留的元素从亮屏位置插值到息屏位置。 */
    private fun drawAodTransition(canvas: Canvas, g: RearMusicGeometry, p: Float, aodLine: LinePlacement?, lyricDominant: Boolean) {
        if (aodLine == null) {
            val from = if (lyricDominant) headerInfo(g) else coverInfo(g)
            drawInfo(canvas, lerpInfo(from, aodInfo(g), p))
            return
        }
        val source = drawnCurrent
        val singleLine = lyricDominant && usableLyrics()?.document == null
        if (source != null && source.tokens == aodLine.tokens) {
            // 当前句从歌词区移动、缩放到息屏位置，逐字填充渐渐变成整句同一亮度。
            drawLineAt(canvas, g, aodLine, source.line.words, drawnCurrentTop, p)
        } else if (singleLine) {
            // 只有当前这一句：从焦点位置移过去。
            drawLineAt(canvas, g, aodLine, null, focusY(g), p)
        } else {
            // 亮屏时没有显示这一句（封面模式、间奏）：在息屏位置淡入。
            drawLineAt(canvas, g, aodLine, null, 0f, 1f, alpha = p)
        }
    }

    // ---- 封面与歌名歌手 ----

    private fun coverInfo(g: RearMusicGeometry): InfoPlacement {
        val centerY = g.coverTop + g.coverSize / 2f
        return InfoPlacement(
            cover = RectF(g.contentLeft, g.coverTop, g.contentLeft + g.coverSize, g.coverTop + g.coverSize),
            coverRadius = g.coverRadius,
            coverAlpha = 1f,
            titleSize = g.coverTitleSize,
            titleX = g.coverTextLeft,
            titleBaseline = centerY - 8f * g.unit,
            titleAlpha = 1f,
            artistSize = g.coverArtistSize,
            artistX = g.coverTextLeft,
            artistBaseline = centerY + g.coverArtistSize + 8f * g.unit,
            artistAlpha = ARTIST_ALPHA,
            textWidth = g.contentRight - g.coverTextLeft,
        )
    }

    private fun headerInfo(g: RearMusicGeometry): InfoPlacement {
        val mid = g.headerTop + g.headerCoverSize / 2f
        return InfoPlacement(
            cover = RectF(g.contentLeft, g.headerTop, g.contentLeft + g.headerCoverSize, g.headerTop + g.headerCoverSize),
            coverRadius = g.headerCoverRadius,
            coverAlpha = 1f,
            titleSize = g.headerTitleSize,
            titleX = g.headerTextLeft,
            titleBaseline = mid - 4f * g.unit,
            titleAlpha = 1f,
            artistSize = g.headerArtistSize,
            artistX = g.headerTextLeft,
            artistBaseline = mid + g.headerArtistSize + 2f * g.unit,
            artistAlpha = ARTIST_ALPHA,
            textWidth = g.contentRight - g.headerTextLeft,
        )
    }

    /** 息屏：半透明封面居中，下面歌名歌手居中，三者作为一组垂直居中。 */
    private fun aodInfo(g: RearMusicGeometry): InfoPlacement {
        val size = g.aodCoverSize
        val centerX = g.contentLeft + g.contentWidth / 2f
        val top = g.aodCoverTop
        return InfoPlacement(
            cover = RectF(centerX - size / 2f, top, centerX + size / 2f, top + size),
            coverRadius = size * 0.16f,
            coverAlpha = AOD_COVER_ALPHA,
            titleSize = g.aodTitleSize,
            titleX = centerX - ellipsizedWidth(track?.title, titlePaint, g.aodTitleSize, g.contentWidth) / 2f,
            titleBaseline = g.aodTitleBaseline,
            titleAlpha = AOD_TEXT_ALPHA,
            artistSize = g.aodArtistSize,
            artistX = centerX - ellipsizedWidth(track?.artist, artistPaint, g.aodArtistSize, g.contentWidth) / 2f,
            artistBaseline = g.aodArtistBaseline,
            artistAlpha = AOD_TEXT_ALPHA * 0.6f,
            textWidth = g.contentWidth,
        )
    }

    private fun lerpInfo(a: InfoPlacement, b: InfoPlacement, t: Float): InfoPlacement = InfoPlacement(
        cover = RectF(
            lerp(a.cover.left, b.cover.left, t), lerp(a.cover.top, b.cover.top, t),
            lerp(a.cover.right, b.cover.right, t), lerp(a.cover.bottom, b.cover.bottom, t),
        ),
        coverRadius = lerp(a.coverRadius, b.coverRadius, t),
        coverAlpha = lerp(a.coverAlpha, b.coverAlpha, t),
        titleSize = lerp(a.titleSize, b.titleSize, t),
        titleX = lerp(a.titleX, b.titleX, t),
        titleBaseline = lerp(a.titleBaseline, b.titleBaseline, t),
        titleAlpha = lerp(a.titleAlpha, b.titleAlpha, t),
        artistSize = lerp(a.artistSize, b.artistSize, t),
        artistX = lerp(a.artistX, b.artistX, t),
        artistBaseline = lerp(a.artistBaseline, b.artistBaseline, t),
        artistAlpha = lerp(a.artistAlpha, b.artistAlpha, t),
        textWidth = lerp(a.textWidth, b.textWidth, t),
    )

    private fun drawInfo(canvas: Canvas, info: InfoPlacement, alpha: Float = 1f) {
        val current = track ?: return
        drawArtwork(canvas, info.cover, info.coverRadius, info.coverAlpha * alpha)
        titlePaint.textSize = info.titleSize
        artistPaint.textSize = info.artistSize
        drawEllipsized(canvas, current.title, titlePaint, info.titleX, info.titleBaseline, info.textWidth, info.titleAlpha * alpha)
        drawEllipsized(canvas, current.artist, artistPaint, info.artistX, info.artistBaseline, info.textWidth, info.artistAlpha * alpha)
    }

    private fun ellipsizedWidth(text: String?, paint: TextPaint, size: Float, width: Float): Float {
        if (text.isNullOrBlank()) return 0f
        paint.textSize = size
        val shown = TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END)
        return paint.measureText(shown, 0, shown.length)
    }

    // ---- 封面模式 ----

    /** [alpha] 是封面 / 歌词两种模式之间的切换，[fade] 是进息屏时的淡出。 */
    private fun drawCoverMode(canvas: Canvas, g: RearMusicGeometry, alpha: Float, fade: Float, skipInfo: Boolean) {
        if (!skipInfo) drawInfo(canvas, coverInfo(g), alpha * fade)
        drawProgress(canvas, g, g.coverProgressTop, alpha * fade, grow = easeOut(scrubAmount))
        drawTimeLabels(canvas, g, alpha * fade)
        drawButtons(canvas, g, alpha * fade)
    }

    /** 进度条下方：左边已播放时长，右边剩余时长。 */
    private fun drawTimeLabels(canvas: Canvas, g: RearMusicGeometry, alpha: Float) {
        if (alpha <= 0f) return
        val current = track ?: return
        if (current.duration <= 0L) return
        val elapsed = displayPosition(current.duration)
        timePaint.textSize = g.timeLabelSize
        // 拖动时时长标签提亮，方便看清要跳到哪里。
        timePaint.alpha = (alpha * lerp(TIME_LABEL_ALPHA, 1f, scrubAmount) * 255).toInt()
        canvas.drawText(formatTime(elapsed), g.contentLeft, g.timeLabelBaseline, timePaint)
        val remaining = "-" + formatTime(current.duration - elapsed)
        val right = g.progressRight(g.coverProgressTop)
        canvas.drawText(remaining, right - timePaint.measureText(remaining), g.timeLabelBaseline, timePaint)
    }

    private fun formatTime(millis: Long): String {
        val seconds = millis / 1000L
        return "%d:%02d".format(seconds / 60L, seconds % 60L)
    }

    private fun drawButtons(canvas: Canvas, g: RearMusicGeometry, alpha: Float) {
        if (alpha <= 0f) return
        val size = g.buttonSize * PLAY_ICON_RATIO
        val cy = g.buttonCenterY
        val press = pressAmount()
        for (index in 0 until 3) {
            val cx = g.buttonCenterX(index)
            val pressed = if (index == pressedButton) press else 0f
            canvas.save()
            if (pressed > 0f) {
                // 按下：底部出现圆形高光，图标略微缩小。
                fillPaint.shader = null
                fillPaint.color = Color.WHITE
                fillPaint.alpha = (alpha * PRESS_HIGHLIGHT_ALPHA * pressed * 255).toInt()
                canvas.drawCircle(cx, cy, g.buttonSize * 0.46f, fillPaint)
                val shrink = 1f - PRESS_SHRINK * pressed
                canvas.scale(shrink, shrink, cx, cy)
            }
            fillPaint.shader = null
            fillPaint.color = Color.WHITE
            fillPaint.alpha = (alpha * 255).toInt()
            when (index) {
                0 -> drawSkip(canvas, cx, cy, size, forward = false)
                1 -> drawPlayPause(canvas, cx, cy, size, displayPlaying())
                else -> drawSkip(canvas, cx, cy, size, forward = true)
            }
            canvas.restore()
        }
    }

    private fun drawPlayPause(canvas: Canvas, cx: Float, cy: Float, size: Float, playing: Boolean) {
        if (playing) {
            val bar = size * 0.32f
            val gap = size * 0.36f
            rect.set(cx - gap / 2f - bar, cy - size / 2f, cx - gap / 2f, cy + size / 2f)
            canvas.drawRoundRect(rect, bar / 3f, bar / 3f, fillPaint)
            rect.set(cx + gap / 2f, cy - size / 2f, cx + gap / 2f + bar, cy + size / 2f)
            canvas.drawRoundRect(rect, bar / 3f, bar / 3f, fillPaint)
        } else {
            val x = cx + size * 0.08f
            iconPath.reset()
            iconPath.moveTo(x - size * 0.42f, cy - size / 2f)
            iconPath.lineTo(x + size * 0.52f, cy)
            iconPath.lineTo(x - size * 0.42f, cy + size / 2f)
            iconPath.close()
            canvas.drawPath(iconPath, fillPaint)
        }
    }

    // ---- 按钮反馈 ----

    /** 正在按下或刚松开的按钮（0 上一首、1 播放暂停、2 下一首），没有为 -1。 */
    private var pressedButton = -1
    private var pressHeld = false
    private var pressReleasedAt = 0L
    /** 点了播放 / 暂停后先按预期显示图标，播放器回传状态或超时后以真实状态为准。 */
    private var optimisticPlaying: Boolean? = null
    private var optimisticUntil = 0L

    /** 按下反馈的强度：按住时 1，松开后在 [PRESS_FADE_MS] 内淡到 0。 */
    private fun pressAmount(): Float {
        if (pressedButton < 0) return 0f
        if (pressHeld) return 1f
        val amount = 1f - (SystemClock.uptimeMillis() - pressReleasedAt).toFloat() / PRESS_FADE_MS
        if (amount <= 0f) pressedButton = -1
        return amount.coerceIn(0f, 1f)
    }

    private fun feedbackAnimating(): Boolean = pressedButton >= 0

    private fun displayPlaying(): Boolean {
        val optimistic = optimisticPlaying
        if (optimistic != null && SystemClock.uptimeMillis() < optimisticUntil) return optimistic
        return track?.playing == true
    }

    /** 封面模式下 ([x], [y]) 落在哪个按钮上；不在按钮上或不是封面模式返回 -1。 */
    private fun buttonAt(x: Float, y: Float): Int {
        val g = geometry ?: return -1
        if (aod || aodProgress > 0f) return -1
        if (currentMode() != Mode.COVER || modeProgress >= 0.5f) return -1
        val half = g.buttonSize / 2f
        if (abs(y - g.buttonCenterY) > half) return -1
        return (0 until 3).firstOrNull { abs(x - g.buttonCenterX(it)) <= half } ?: -1
    }

    /** 上一首 / 下一首：两个相连的三角形加一道竖条。 */
    private fun drawSkip(canvas: Canvas, cx: Float, cy: Float, size: Float, forward: Boolean) {
        val dir = if (forward) 1f else -1f
        val half = size * 0.38f
        iconPath.reset()
        for (offset in floatArrayOf(-half, 0f)) {
            val start = cx + dir * offset
            iconPath.moveTo(start, cy - half)
            iconPath.lineTo(start + dir * half, cy)
            iconPath.lineTo(start, cy + half)
            iconPath.close()
        }
        canvas.drawPath(iconPath, fillPaint)
        val barX = cx + dir * half
        rect.set(min(barX, barX + dir * size * 0.11f), cy - half, max(barX, barX + dir * size * 0.11f), cy + half)
        canvas.drawRoundRect(rect, size * 0.05f, size * 0.05f, fillPaint)
    }

    /** [top] 是正常粗细时的上沿；[grow] 为 1 时（拖动中）以中线为准加粗到 [RearMusicGeometry.scrubProgressHeight]。 */
    private fun drawProgress(canvas: Canvas, g: RearMusicGeometry, top: Float, alpha: Float, grow: Float = 0f) {
        if (alpha <= 0f) return
        val current = track ?: return
        if (current.duration <= 0L) return
        val fraction = (displayPosition(current.duration).toFloat() / current.duration).coerceIn(0f, 1f)
        val height = lerp(g.progressHeight, g.scrubProgressHeight, grow)
        val barTop = top + (g.progressHeight - height) / 2f
        val radius = height / 2f
        fillPaint.shader = null
        fillPaint.clearShadowLayer()
        fillPaint.color = Color.WHITE
        fillPaint.alpha = (alpha * lerp(56f, 80f, grow)).toInt()
        val left = g.contentLeft
        val right = g.progressRight(top)
        rect.set(left, barTop, right, barTop + height)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        val end = left + (right - left) * fraction
        // 进度太短画不出圆角条：不画，拖动中仍画末端圆点，手指能看到它在哪。
        if (end - left < height) {
            if (grow > 0f) drawProgressKnob(canvas, left + radius, barTop + radius, height, alpha * grow, backdrop.accentColor)
            return
        }
        rect.right = end
        // 已播放部分：封面强调色渐变到白色。
        val accent = backdrop.accentColor
        fillPaint.color = Color.WHITE
        fillPaint.alpha = (alpha * 235).toInt()
        fillPaint.shader = LinearGradient(left, 0f, end, 0f, accent, Color.WHITE, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        // 流光：一道高光从左往右扫过已播放部分，播放时才移动。
        val band = SHIMMER_BAND * g.unit
        val span = end - left + band * 2f
        val head = left - band + (flowTime / SHIMMER_PERIOD_SECONDS % 1f) * span
        fillPaint.shader = LinearGradient(
            head - band, 0f, head + band, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(200, 255, 255, 255), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP,
        )
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.restore()
        drawProgressKnob(canvas, end - radius, barTop + radius, height, alpha, accent)
    }

    /** 进度条末端的发光圆点。 */
    private fun drawProgressKnob(canvas: Canvas, cx: Float, cy: Float, height: Float, alpha: Float, accent: Int) {
        fillPaint.shader = null
        fillPaint.color = Color.WHITE
        fillPaint.alpha = (alpha * 255).toInt()
        fillPaint.setShadowLayer(height * 2.2f, 0f, 0f, Color.argb((alpha * 190).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent)))
        canvas.drawCircle(cx, cy, height * 0.9f, fillPaint)
        fillPaint.clearShadowLayer()
    }

    private fun drawArtwork(canvas: Canvas, bounds: RectF, radius: Float, alpha: Float) {
        if (alpha <= 0f) return
        val art = track?.artwork?.takeIf { !it.isRecycled }
        if (art == null) {
            fillPaint.shader = null
            fillPaint.color = Color.WHITE
            fillPaint.alpha = (alpha * 40).toInt()
            canvas.drawRoundRect(bounds, radius, radius, fillPaint)
            return
        }
        val shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = max(bounds.width() / art.width, bounds.height() / art.height)
        artMatrix.reset()
        artMatrix.postScale(scale, scale)
        artMatrix.postTranslate(
            bounds.left + (bounds.width() - art.width * scale) / 2f,
            bounds.top + (bounds.height() - art.height * scale) / 2f,
        )
        shader.setLocalMatrix(artMatrix)
        artPaint.shader = shader
        artPaint.alpha = (alpha * 255).toInt()
        canvas.drawRoundRect(bounds, radius, radius, artPaint)
        artPaint.shader = null
    }

    private fun drawEllipsized(
        canvas: Canvas, text: String?, paint: TextPaint, x: Float, baseline: Float, width: Float, alpha: Float,
    ) {
        if (text.isNullOrBlank() || width <= 0f || alpha <= 0f) return
        val shown = TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END)
        paint.alpha = (alpha * 255).toInt()
        canvas.drawText(shown, 0, shown.length, x, baseline, paint)
    }

    // ---- 歌词模式 ----

    private fun drawLyricMode(
        canvas: Canvas, g: RearMusicGeometry, alpha: Float, fade: Float, skipHeader: Boolean, skipCurrent: Boolean,
    ) {
        if (!skipHeader) drawInfo(canvas, headerInfo(g), alpha * fade)
        drawProgress(canvas, g, g.progressTop, alpha * fade * 0.8f)

        val value = usableLyrics() ?: return
        val document = value.document
        canvas.save()
        canvas.clipRect(0f, g.lyricTop - g.lyricFontSize * 0.4f, g.width, g.lyricBottom + g.lyricFontSize * 0.2f)
        if (document != null) {
            drawDocument(canvas, g, document, alpha, fade, skipCurrent)
        } else if (!skipCurrent) {
            val line = singleLinePlacement(g, value.singleLine.orEmpty())
            drawLineAt(canvas, g, line, null, focusY(g), 0f, alpha = alpha * fade)
        }
        canvas.restore()
    }

    private fun focusY(g: RearMusicGeometry): Float = g.lyricTop + (g.lyricBottom - g.lyricTop) * g.lyricFocusRatio

    private fun lyricLineHeight(g: RearMusicGeometry): Float = g.lyricFontSize * 1.22f

    private fun translationLineHeight(g: RearMusicGeometry): Float = g.translationFontSize * 1.3f

    /** 一句歌词排好的版面，以及它在整首歌词里的上沿位置（相对第一句）。 */
    private class LineBlock(
        val line: LyricLine,
        val tokens: List<String>,
        val layout: LyricRowLayout,
        val translationTokens: List<String>,
        val translationLayout: LyricRowLayout?,
        val top: Float,
        val height: Float,
    ) {
        var node: RenderNode? = null
        var nodeBlurLevel = -1
    }

    private fun ensureBlocks(g: RearMusicGeometry, document: LyricDocument) {
        if (laidOutDocument === document && laidOutWidth == g.contentWidth) return
        lyricPaint.textSize = g.lyricFontSize
        translationPaint.textSize = g.translationFontSize
        var top = 0f
        blocks = document.lines.map { line ->
            val tokens = line.words.map { it.text }
            val layout = LyricRowLayout.of(tokens, g.contentWidth) { lyricPaint.measureText(it) }
            val subtitle = line.translation ?: line.phonetic
            val translationTokens = subtitle?.let { LyricWordTiming.split(it) }.orEmpty()
            val translationLayout = if (translationTokens.isEmpty()) null else
                LyricRowLayout.of(translationTokens, g.contentWidth) { translationPaint.measureText(it) }
            var height = layout.rowCount * lyricLineHeight(g)
            if (translationLayout != null) height += TRANSLATION_GAP * g.unit + translationLayout.rowCount * translationLineHeight(g)
            LineBlock(line, tokens, layout, translationTokens, translationLayout, top, height).also {
                top += height + g.lyricLineGap
            }
        }
        laidOutDocument = document
        laidOutWidth = g.contentWidth
        scrollReady = false
    }

    private fun drawDocument(
        canvas: Canvas, g: RearMusicGeometry, document: LyricDocument, alpha: Float, fade: Float, skipCurrent: Boolean,
    ) {
        ensureBlocks(g, document)
        if (blocks.isEmpty()) return
        val position = position()
        val interlude = document.interludeAt(position)
        val index = document.indexAt(position)
        val slot = INTERLUDE_SLOT * g.unit
        // 滚动目标：当前句的上沿对准焦点；间奏时为圆点留出一格，下一句排在圆点下面。
        val target = when {
            interlude != null -> blocks[interlude.nextIndex].top - slot - g.lyricLineGap
            index >= 0 -> blocks[index].top
            else -> blocks[0].top - slot - g.lyricLineGap
        }
        // 手动浏览范围：间奏前的留白到最后一句。
        scroll.setBounds(blocks[0].top - slot - g.lyricLineGap, blocks.last().top)
        if (!scrollReady) {
            scroll.snapTo(target)
            scrollReady = true
        } else if (!browsing && scroll.target != target) {
            scroll.animateTo(target)
            updateLoop()
        }
        focusIndex = if (interlude != null) -1 else index
        val focus = focusY(g)
        val reference = if (interlude != null) interlude.nextIndex else max(index, 0)
        val hardware = canvas.isHardwareAccelerated
        val browse = easeInOut(browseAmount)
        for ((lineIndex, block) in blocks.withIndex()) {
            val top = focus + block.top - scroll.value
            if (top > g.lyricBottom + g.lyricFontSize || top + block.height < g.lyricTop - g.lyricFontSize * 2f) continue
            val distance = abs(lineIndex - reference) + if (interlude != null) 1 else 0
            val edgeFade = edgeFade(g, top, block.height)
            if (lineIndex == focusIndex) {
                drawnCurrent = block
                drawnCurrentTop = top
                if (!skipCurrent) drawCurrentLine(canvas, g, block, top, position, alpha * edgeFade * fade)
            } else {
                // 浏览时所有句子去掉模糊、同一亮度，方便找到想跳的那句。
                val lineAlpha = alpha * edgeFade * fade * lerp(idleAlpha(distance), BROWSE_ALPHA, browse)
                val blurLevel = (min(distance, MAX_BLUR_LEVEL) * (1f - browse) + 0.5f).toInt()
                if (hardware) drawIdleNode(canvas, g, block, top, blurLevel, lineAlpha)
                else drawIdleText(canvas, g, block, top, lineAlpha, 0f)
            }
        }
        if (interlude != null) drawInterlude(canvas, g, focus, interlude.progress(position), alpha * fade)
    }

    /** 靠近歌词区上下边缘时淡出。 */
    private fun edgeFade(g: RearMusicGeometry, top: Float, height: Float): Float {
        val fadeBand = g.lyricFontSize * 1.2f
        val topFade = ((top + height - g.lyricTop + fadeBand * 0.3f) / fadeBand).coerceIn(0f, 1f)
        val bottomFade = ((g.lyricBottom - top) / fadeBand).coerceIn(0f, 1f)
        return min(topFade, bottomFade)
    }

    private fun idleAlpha(distance: Int): Float = when (distance) {
        0, 1 -> 0.42f
        2 -> 0.30f
        else -> 0.22f
    }

    private fun drawCurrentLine(canvas: Canvas, g: RearMusicGeometry, block: LineBlock, top: Float, position: Long, alpha: Float) {
        if (alpha <= 0f) return
        val placement = LinePlacement(block.tokens, block.line.words, block.layout)
        drawLineAt(canvas, g, placement, block.line.words, top, 0f, alpha = alpha, position = position)
        drawTranslation(canvas, g, block, top, alpha * 0.72f)
    }

    /**
     * 画一句歌词。[t] = 0 时在歌词区（左对齐、亮屏字号，上沿 [top]，按 [words] 逐字填充），
     * [t] = 1 时在息屏位置（每行居中、息屏字号、整句同一亮度），中间逐字插值位置、字号与亮度。
     */
    private fun drawLineAt(
        canvas: Canvas,
        g: RearMusicGeometry,
        line: LinePlacement,
        words: List<LyricWord>?,
        top: Float,
        t: Float,
        alpha: Float = 1f,
        position: Long = position(),
    ) {
        if (alpha <= 0f) return
        val layout = line.layout
        val awakeSize = g.lyricFontSize
        val aodSize = g.aodLyricFontSize
        val scale = aodSize / awakeSize
        val awakeLineHeight = lyricLineHeight(g)
        val aodLineHeight = awakeLineHeight * scale
        val aodTop = (g.height - layout.rowCount * aodLineHeight) / 2f
        val size = lerp(awakeSize, aodSize, t)
        lyricPaint.textSize = awakeSize
        val awakeAscent = lyricPaint.fontMetrics.ascent
        val aodAscent = awakeAscent * scale
        lyricPaint.textSize = size
        lyricPaint.color = Color.WHITE
        val lift = LIFT * g.unit
        // 亮屏时未唱到的部分是暗色，息屏时整句同一亮度。
        val baseAlpha = lerp(DIM_ALPHA, AOD_TEXT_ALPHA, t)
        val fillWeight = 1f - t
        for ((index, token) in line.tokens.withIndex()) {
            val row = layout.row[index]
            val awakeX = g.contentLeft + layout.x[index]
            val rowLeftAod = g.contentLeft + (g.contentWidth - layout.rowWidths[row] * scale) / 2f
            val aodX = rowLeftAod + layout.x[index] * scale
            val word = words?.getOrNull(index)
            // 没有逐字时间（只有当前这一句）：整句按已唱完处理。
            val fill = word?.fill(position) ?: 1f
            val awakeBaseline = top - awakeAscent + row * awakeLineHeight - lift * easeOut(fill)
            val aodBaseline = aodTop - aodAscent + row * aodLineHeight
            val x = lerp(awakeX, aodX, t)
            val y = lerp(awakeBaseline, aodBaseline, t)
            val width = layout.width[index] * lerp(1f, scale, t)
            // 长音：唱的时候字略微放大并发光（只在亮屏）。
            val emphasis = if (word != null && word.duration >= LONG_WORD_MS && fill > 0f && fill < 1f) {
                sin(PI * fill).toFloat() * fillWeight
            } else 0f
            canvas.save()
            if (emphasis > 0f) {
                val grow = 1f + EMPHASIS_SCALE * emphasis
                canvas.scale(grow, grow, x + width / 2f, y - size * 0.35f)
            }
            lyricPaint.shader = null
            lyricPaint.clearShadowLayer()
            lyricPaint.alpha = (alpha * baseAlpha * 255).toInt()
            canvas.drawText(token, x, y, lyricPaint)
            val fillAlpha = alpha * fillWeight * (1f - baseAlpha)
            if (fill > 0f && fillAlpha > 0f) {
                lyricPaint.alpha = (fillAlpha * 255).toInt()
                if (fill < 1f) {
                    val edge = x + width * fill
                    val soft = size * 0.35f
                    lyricPaint.shader = LinearGradient(
                        edge - soft, 0f, edge + soft, 0f,
                        Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP,
                    )
                }
                if (emphasis > 0f) {
                    lyricPaint.setShadowLayer(size * 0.4f, 0f, 0f, Color.argb((emphasis * 150 * alpha).toInt(), 255, 255, 255))
                }
                canvas.drawText(token, x, y, lyricPaint)
                lyricPaint.shader = null
                lyricPaint.clearShadowLayer()
            }
            canvas.restore()
        }
    }

    private fun drawTranslation(canvas: Canvas, g: RearMusicGeometry, block: LineBlock, top: Float, alpha: Float) {
        val layout = block.translationLayout ?: return
        translationPaint.textSize = g.translationFontSize
        translationPaint.alpha = (alpha * 255).toInt()
        val start = top + block.layout.rowCount * lyricLineHeight(g) + TRANSLATION_GAP * g.unit
        val baseline = start - translationPaint.fontMetrics.ascent
        val lineHeight = translationLineHeight(g)
        for ((index, token) in block.translationTokens.withIndex()) {
            canvas.drawText(token, g.contentLeft + layout.x[index], baseline + layout.row[index] * lineHeight, translationPaint)
        }
    }

    /** 非当前句：录进 RenderNode，按 [level]（与当前句的距离）加模糊；只有模糊档位变化时才重新录制。 */
    private fun drawIdleNode(canvas: Canvas, g: RearMusicGeometry, block: LineBlock, top: Float, level: Int, alpha: Float) {
        if (alpha <= 0f) return
        val pad = BLUR_PAD * g.unit
        val node = block.node ?: RenderNode("FarsideLyric").also { block.node = it }
        if (block.nodeBlurLevel != level || !node.hasDisplayList()) {
            node.setPosition(0, 0, (g.contentWidth + pad * 2f).toInt(), (block.height + pad * 2f).toInt())
            val recording = node.beginRecording()
            try {
                recording.translate(pad, pad)
                drawIdleText(recording, g, block, 0f, 1f, -g.contentLeft)
            } finally {
                node.endRecording()
            }
            val radius = level * BLUR_STEP * g.unit
            node.setRenderEffect(if (radius > 0f) RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL) else null)
            block.nodeBlurLevel = level
        }
        node.alpha = alpha
        canvas.save()
        canvas.translate(g.contentLeft - pad, top - pad)
        canvas.drawRenderNode(node)
        canvas.restore()
    }

    private fun drawIdleText(canvas: Canvas, g: RearMusicGeometry, block: LineBlock, top: Float, alpha: Float, shiftX: Float) {
        if (alpha <= 0f) return
        lyricPaint.textSize = g.lyricFontSize
        lyricPaint.shader = null
        lyricPaint.clearShadowLayer()
        lyricPaint.color = Color.WHITE
        lyricPaint.alpha = (alpha * 255).toInt()
        val baseline = top - lyricPaint.fontMetrics.ascent
        val lineHeight = lyricLineHeight(g)
        val left = g.contentLeft + shiftX
        for ((index, token) in block.tokens.withIndex()) {
            canvas.drawText(token, left + block.layout.x[index], baseline + block.layout.row[index] * lineHeight, lyricPaint)
        }
        val layout = block.translationLayout ?: return
        translationPaint.textSize = g.translationFontSize
        translationPaint.alpha = (alpha * 0.8f * 255).toInt()
        val start = top + block.layout.rowCount * lineHeight + TRANSLATION_GAP * g.unit
        val translationBaseline = start - translationPaint.fontMetrics.ascent
        val translationHeight = translationLineHeight(g)
        for ((index, token) in block.translationTokens.withIndex()) {
            canvas.drawText(token, left + layout.x[index], translationBaseline + layout.row[index] * translationHeight, translationPaint)
        }
    }

    /** 间奏：三个依次亮起的圆点，同时缓慢呼吸，快结束时整体淡出。 */
    private fun drawInterlude(canvas: Canvas, g: RearMusicGeometry, focus: Float, progress: Float, alpha: Float) {
        if (alpha <= 0f) return
        val radius = 7f * g.unit
        val gap = 26f * g.unit
        val cy = focus + INTERLUDE_SLOT * g.unit / 2f
        val fadeOut = ((1f - progress) / 0.12f).coerceIn(0f, 1f)
        fillPaint.shader = null
        fillPaint.color = Color.WHITE
        for (dot in 0 until 3) {
            val lit = ((progress * 3f) - dot).coerceIn(0f, 1f)
            val breath = 0.85f + 0.15f * sin(flowTime * 3f + dot * 0.9f)
            fillPaint.alpha = (alpha * fadeOut * (0.3f + 0.7f * lit) * 255).toInt()
            canvas.drawCircle(g.contentLeft + radius + dot * gap, cy, radius * breath * (0.8f + 0.2f * lit), fillPaint)
        }
    }

    // ---- 息屏 ----

    /** 息屏要显示的那一句（和亮屏当前句同一种换行）；不显示歌词或此刻没有歌词时为 null。 */
    private fun aodLinePlacement(g: RearMusicGeometry): LinePlacement? {
        val value = usableLyrics() ?: return null
        if (track?.playing != true) return null
        val document = value.document ?: return value.singleLine?.let { singleLinePlacement(g, it) }
        if (document === laidOutDocument) {
            val block = blocks.getOrNull(document.indexAt(position())) ?: return null
            return LinePlacement(block.tokens, block.line.words, block.layout)
        }
        val line = document.lines.getOrNull(document.indexAt(position())) ?: return null
        return singleLinePlacement(g, line.text)
    }

    private fun singleLinePlacement(g: RearMusicGeometry, text: String): LinePlacement {
        lyricPaint.textSize = g.lyricFontSize
        val tokens = LyricWordTiming.split(text)
        return LinePlacement(tokens, null, LyricRowLayout.of(tokens, g.contentWidth) { lyricPaint.measureText(it) })
    }

    /** 息屏时不跑逐帧循环，在下一句开始时重画一次。 */
    private fun scheduleAodRefresh() {
        removeCallbacks(aodRefresh)
        if (!aod || !showLyricInAod) return
        val document = usableLyrics()?.document ?: return
        val anchor = ProgressAnchor.freshest(track?.anchor, lyrics?.anchor) ?: return
        if (!anchor.playing) return
        val position = position()
        val next = document.lines.getOrNull(document.indexAt(position) + 1) ?: return
        val rate = if (anchor.speed > 0f) anchor.speed else 1f
        val delay = ((next.start - position) / rate).toLong().coerceIn(16L, AOD_MAX_REFRESH_MS)
        postDelayed(aodRefresh, delay)
    }

    // ================= 触摸 =================

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (failed) return false
        try {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
            }
            velocityTracker?.addMovement(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> onTouchDown(event.x, event.y, event.eventTime)
                MotionEvent.ACTION_MOVE -> onTouchMove(event.x, event.y)
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(lyricLongPress)
                    when {
                        scrubbing -> finishScrub()
                        lyricDragging -> finishLyricDrag()
                        else -> {
                            releasePress()
                            val moved = abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop
                            if (!moved && event.eventTime - downTime < TAP_TIMEOUT_MS) onTap(event.x, event.y)
                        }
                    }
                    if (browsing && !lyricDragging) scheduleBrowseEnd()
                    recycleVelocityTracker()
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(lyricLongPress)
                    cancelScrub()
                    cancelLyricGesture()
                    releasePress()
                    if (browsing) scheduleBrowseEnd()
                }
            }
        } catch (error: Throwable) {
            fail(error)
        }
        return true
    }

    private fun onTouchDown(x: Float, y: Float, time: Long) {
        downX = x
        downY = y
        downTime = time
        lastTouchY = y
        lyricTouchClaimed = false
        removeCallbacks(lyricLongPress)
        if (browsing) {
            // 手指按住时继续浏览；按住正在滑行的歌词会让它停下。
            removeCallbacks(endBrowse)
            if (scroll.flinging) scroll.snapTo(scroll.value)
        }
        if (canBrowseLyrics()) {
            if (browsing) {
                // 正在浏览：这一下直接用于拖动歌词，不再切换卡片。
                claimLyricTouch()
            } else {
                // 平时上下滑是宿主切换卡片；在歌词上按住一会儿才进入拖动歌词。
                postDelayed(lyricLongPress, LYRIC_HOLD_MS)
            }
        }
        if (canScrub(x, y)) {
            startScrub(x)
            return
        }
        // 按下即给反馈，不等抬起。
        val button = buttonAt(x, y)
        if (button >= 0) {
            pressedButton = button
            pressHeld = true
            updateLoop()
            invalidate()
        }
    }

    private fun onTouchMove(x: Float, y: Float) {
        val g = geometry
        when {
            scrubbing -> {
                if (g != null) scrubFraction = g.coverScrubFraction(x)
                invalidate()
            }
            lyricDragging -> {
                scroll.dragBy(lastTouchY - y)
                invalidate()
            }
            else -> {
                val dx = abs(x - downX)
                val dy = abs(y - downY)
                if (dx > touchSlop || dy > touchSlop) {
                    releasePress()
                    // 按住期间手指移开了：不是长按。
                    removeCallbacks(lyricLongPress)
                }
                // 已接管（浏览中按下）：竖向拖动交给歌词。
                if (lyricTouchClaimed && dy > touchSlop && dy > dx && canBrowseLyrics()) startLyricDrag()
            }
        }
        lastTouchY = y
    }

    /**
     * 单击：封面模式的三个按钮立即响应（和原卡片一致）；点封面切换封面 / 歌词模式；浏览歌词时点某一句跳到那一句；
     * 其它位置不处理。切换和跳句要等一个双击间隔才生效，期间来了第二下就当作双击息屏，取消，不影响宿主的双击手势。
     */
    private fun onTap(x: Float, y: Float) {
        val g = geometry ?: return
        if (aod || aodProgress > 0f) return
        if (togglePending || seekLinePending) {
            removeCallbacks(toggleMode)
            removeCallbacks(seekToLine)
            togglePending = false
            seekLinePending = false
            return
        }
        val coverMode = currentMode() == Mode.COVER && modeProgress < 0.5f
        val button = buttonAt(x, y)
        if (button >= 0) {
            pressButton(button)
            return
        }
        val cover = if (coverMode) coverInfo(g).cover else headerInfo(g).cover
        val slop = COVER_TOUCH_SLOP * g.unit
        if (x >= cover.left - slop && x <= cover.right + slop && y >= cover.top - slop && y <= cover.bottom + slop) {
            if (coverMode && usableLyrics() == null) return
            togglePending = true
            postDelayed(toggleMode, ViewConfiguration.getDoubleTapTimeout().toLong())
            return
        }
        if (browsing && !coverMode && track?.seekable == true) {
            val line = lineAt(g, y) ?: return
            pendingLineStart = line.start
            seekLinePending = true
            postDelayed(seekToLine, ViewConfiguration.getDoubleTapTimeout().toLong())
        }
    }

    private var togglePending = false
    private var seekLinePending = false
    private var pendingLineStart = 0L

    private val seekToLine = Runnable {
        seekLinePending = false
        commitSeek(pendingLineStart)
        stopBrowsing()
    }

    /** 歌词区里 [y] 处那一句；不在任何一句上返回 null。 */
    private fun lineAt(g: RearMusicGeometry, y: Float): LyricLine? {
        if (y < g.lyricTop || y > g.lyricBottom) return null
        val focus = focusY(g)
        val half = g.lyricLineGap / 2f
        return blocks.firstOrNull { block ->
            val top = focus + block.top - scroll.value
            y >= top - half && y <= top + block.height + half
        }?.line
    }

    // ---- 拖动进度条 ----

    private fun canScrub(x: Float, y: Float): Boolean {
        val g = geometry ?: return false
        if (aod || aodProgress > 0f) return false
        if (currentMode() != Mode.COVER || modeProgress >= 0.5f) return false
        val current = track ?: return false
        if (!current.seekable || current.duration <= 0L) return false
        return g.hitsCoverProgress(x, y)
    }

    private fun startScrub(x: Float) {
        val g = geometry ?: return
        scrubbing = true
        scrubFraction = g.coverScrubFraction(x)
        // 宿主卡片列表是左右翻页，按在进度条上时不让它把横向拖动拿走；拖动中手指上下晃动
        // 也不能被宿主手势管理器认成切换卡片。
        parent?.requestDisallowInterceptTouchEvent(true)
        RearMusicCardHost.claimTouch()
        removeCallbacks(revertToLyrics)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        updateLoop()
        invalidate()
    }

    private fun finishScrub() {
        if (!scrubbing) return
        scrubbing = false
        val duration = track?.duration ?: 0L
        if (duration > 0L) {
            commitSeek((scrubFraction * duration).toLong().coerceIn(0L, duration))
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        if (userCover) postDelayed(revertToLyrics, COVER_REVERT_MS)
        updateLoop()
        invalidate()
    }

    private fun cancelScrub() {
        if (!scrubbing) return
        scrubbing = false
        if (userCover) postDelayed(revertToLyrics, COVER_REVERT_MS)
        updateLoop()
        invalidate()
    }

    /** 跳到 [target]：先按新位置显示（进度条、歌词立即跟上），再交给播放器。 */
    private fun commitSeek(target: Long) {
        val current = ProgressAnchor.freshest(track?.anchor, lyrics?.anchor)
        seekAnchor = ProgressAnchor(
            position = target,
            speed = current?.speed ?: 1f,
            elapsedAt = SystemClock.elapsedRealtime(),
            playing = track?.playing == true,
        )
        seekAnchorUntil = SystemClock.uptimeMillis() + SEEK_HOLD_MS
        onSeek(target)
        updateLoop()
        invalidate()
    }

    // ---- 手动浏览歌词 ----

    private fun canBrowseLyrics(): Boolean {
        val g = geometry ?: return false
        if (aod || aodProgress > 0f) return false
        if (currentMode() != Mode.LYRIC || modeProgress < 0.5f) return false
        if (usableLyrics()?.document == null || blocks.isEmpty()) return false
        // 从歌词区开始拖才算，顶部歌名区不算。
        return downY >= g.lyricTop - g.lyricFontSize * 0.5f
    }

    /** 这串触摸已经从宿主手势管理器那里接管过来。 */
    private var lyricTouchClaimed = false

    private fun claimLyricTouch() {
        lyricTouchClaimed = true
        RearMusicCardHost.claimTouch()
    }

    /** 在歌词上按住：接管这串触摸，进入拖动歌词，所有句子去掉模糊作为提示。 */
    private val lyricLongPress = Runnable {
        if (!canBrowseLyrics() || scrubbing || lyricDragging) return@Runnable
        claimLyricTouch()
        releasePress()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        startLyricDrag()
    }

    private fun startLyricDrag() {
        lyricDragging = true
        browsing = true
        removeCallbacks(endBrowse)
        removeCallbacks(toggleMode)
        removeCallbacks(seekToLine)
        togglePending = false
        seekLinePending = false
        parent?.requestDisallowInterceptTouchEvent(true)
        scroll.startDrag()
        updateLoop()
        invalidate()
    }

    private fun finishLyricDrag() {
        if (!lyricDragging) return
        lyricDragging = false
        val tracker = velocityTracker
        val velocity = if (tracker != null) {
            tracker.computeCurrentVelocity(1000)
            // 手指向上（速度为负）时歌词往后滚。
            -tracker.yVelocity
        } else 0f
        scroll.release(velocity)
        scheduleBrowseEnd()
        updateLoop()
    }

    private fun cancelLyricGesture() {
        if (lyricDragging) {
            lyricDragging = false
            scroll.release(0f)
        }
        recycleVelocityTracker()
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun scheduleBrowseEnd() {
        removeCallbacks(endBrowse)
        postDelayed(endBrowse, BROWSE_HOLD_MS)
    }

    /** 回到自动跟随当前句。[animate] 为 false 时直接跳回（进息屏、切歌）。 */
    private fun stopBrowsing(animate: Boolean = true) {
        removeCallbacks(endBrowse)
        if (!browsing && browseAmount == 0f) return
        browsing = false
        if (!animate) {
            browseAmount = 0f
            scrollReady = false
        }
        updateLoop()
        invalidate()
    }

    private val toggleMode = Runnable {
        togglePending = false
        removeCallbacks(revertToLyrics)
        if (currentMode() == Mode.LYRIC) {
            userCover = true
            postDelayed(revertToLyrics, COVER_REVERT_MS)
        } else {
            userCover = false
        }
        updateLoop()
        invalidate()
    }

    private fun releasePress() {
        if (!pressHeld) return
        pressHeld = false
        pressReleasedAt = SystemClock.uptimeMillis()
        updateLoop()
        invalidate()
    }

    private fun pressButton(index: Int) {
        val playing = displayPlaying()
        val name = when (index) {
            0 -> BUTTON_PREV
            1 -> if (playing) BUTTON_PAUSE else BUTTON_PLAY
            else -> BUTTON_NEXT
        }
        if (index == 1) {
            // 图标立即切换，不等播放器回传状态。
            optimisticPlaying = !playing
            optimisticUntil = SystemClock.uptimeMillis() + OPTIMISTIC_PLAY_MS
            postInvalidateDelayed(OPTIMISTIC_PLAY_MS)
            invalidate()
        }
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        onControl(name)
        // 停留在封面模式时，延长自动切回歌词的时间。
        removeCallbacks(revertToLyrics)
        if (userCover) postDelayed(revertToLyrics, COVER_REVERT_MS)
    }

    companion object {
        const val BUTTON_PREV = "music_prev"
        const val BUTTON_NEXT = "music_next"
        const val BUTTON_PLAY = "music_play"
        const val BUTTON_PAUSE = "music_pause"

        private const val VISUAL_LEAD_MS = 60L
        private const val MODE_SWITCH_SECONDS = 0.32f
        private const val COVER_FRAME_MS = 32L
        private const val COVER_REVERT_MS = 6_000L
        private const val TAP_TIMEOUT_MS = 400L
        /** 封面的点击范围向外扩这么多（设计稿像素），小封面也好点中。 */
        private const val COVER_TOUCH_SLOP = 16f
        /** 播放图标的高度占按钮触控区的比例；上一首 / 下一首的高度约为它的四分之三。 */
        private const val PLAY_ICON_RATIO = 0.5f
        private const val TIME_LABEL_ALPHA = 0.6f
        /** 流光高光的半宽（设计稿像素）与扫过一次的时间。 */
        private const val SHIMMER_BAND = 70f
        private const val SHIMMER_PERIOD_SECONDS = 2.6f
        /** 按钮按下反馈淡出的时间，以及点了播放 / 暂停后等待播放器回传状态的最长时间。 */
        private const val PRESS_FADE_MS = 240L
        private const val PRESS_HIGHLIGHT_ALPHA = 0.16f
        private const val PRESS_SHRINK = 0.1f
        private const val OPTIMISTIC_PLAY_MS = 2_000L
        private const val AOD_MAX_REFRESH_MS = 30_000L
        /** 进度条按下加粗、松开恢复的时间。 */
        private const val SCRUB_GROW_SECONDS = 0.18f
        /** 跳转后最多这么久按跳转位置显示，之后以播放器回传的进度为准。 */
        private const val SEEK_HOLD_MS = 3_000L
        /** 在歌词上按住这么久进入拖动歌词（比系统长按短，拖动不用等太久）。 */
        private const val LYRIC_HOLD_MS = 300L
        /** 停止滑动歌词这么久之后回到当前句。 */
        private const val BROWSE_HOLD_MS = 3_000L
        private const val BROWSE_FADE_SECONDS = 0.3f
        /** 浏览时非当前句的透明度。 */
        private const val BROWSE_ALPHA = 0.5f

        /** 宿主音乐卡片模板的进出息屏曲线：Folme `-2, 1, 0.72` 与 `-2, 1, 0.5`（临界阻尼，响应时间秒）。 */
        private const val AOD_ENTER_RESPONSE = 0.72
        private const val AOD_EXIT_RESPONSE = 0.5
        private const val AOD_SETTLE = 0.002f
        private const val AOD_TEXT_ALPHA = 0.86f
        private const val AOD_COVER_ALPHA = 0.4f
        private const val ARTIST_ALPHA = 0.65f

        private const val DIM_ALPHA = 0.34f
        private const val LIFT = 5f
        private const val LONG_WORD_MS = 1_000L
        private const val EMPHASIS_SCALE = 0.06f
        private const val TRANSLATION_GAP = 8f
        private const val INTERLUDE_SLOT = 44f
        private const val MAX_BLUR_LEVEL = 3
        private const val BLUR_STEP = 2.6f
        private const val BLUR_PAD = 16f

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        /** [value] 以每次最多 [step] 的幅度走向 [target]。 */
        private fun approach(value: Float, target: Float, step: Float): Float =
            if (value < target) min(target, value + step) else max(target, value - step)

        private fun easeOut(t: Float): Float {
            val inv = 1f - t.coerceIn(0f, 1f)
            return 1f - inv * inv * inv
        }

        private fun easeInOut(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }
    }
}
