package hook.HyperBackscreen.rearmusic

/**
 * 背屏中心进程里「正在播放的歌曲封面」取出的强调色，由 [RearMusicCardHost] 按背屏自带音乐卡片的播放状态
 * 更新，背屏电量环订阅它。没有在播放、或者封面取不出颜色时为 null。只在背屏中心主线程读写。
 */
internal object RearMusicAccent {
    fun interface Listener {
        fun onAccentChanged(color: Int?)
    }

    private val listeners = LinkedHashSet<Listener>()

    var color: Int? = null
        private set

    fun addListener(listener: Listener) {
        listeners += listener
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    fun publish(next: Int?) {
        if (next == color) return
        color = next
        listeners.toList().forEach { listener ->
            runCatching { listener.onAccentChanged(next) }
        }
    }
}
