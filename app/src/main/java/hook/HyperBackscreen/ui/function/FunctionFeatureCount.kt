package hook.HyperBackscreen.ui.function

/** Counts enabled switches reachable from Functions, not app selections or appearance options. */
internal fun countEnabledFunctions(
    disableLongPress: Boolean,
    removeWallpaperLimit: Boolean,
    removeAppCardLimit: Boolean,
    fixRearScreenApply: Boolean,
    disableRearScreenCover: Boolean,
    disableDoubleTapWake: Boolean,
    enable18ProFeatures: Boolean,
    enableBatteryRing: Boolean = false,
    autoWallpaperEnabled: Boolean = false,
    rearScreenOffTimeoutActive: Boolean = false,
    // 新增开关放在末尾：测试里有按位置传参的调用，插入中间会改变既有参数含义。
    faceEnrollmentCompat: Boolean = false,
    keepRearScreenOnInGame: Boolean = false,
    // 非校准机型不显示背屏电量显示开关，计数也要跟着排除。
    batteryRingSupported: Boolean = true,
    // 两份新名单：非空即视为启用。
    doubleTapSleepFilterActive: Boolean = false,
    musicWidgetWhitelistActive: Boolean = false,
    // 背屏视频壁纸三项与背屏实时歌词。
    rearMedia: RearMediaSwitches = RearMediaSwitches(),
): Int = listOf(
    disableLongPress,
    removeWallpaperLimit,
    removeAppCardLimit,
    fixRearScreenApply,
    disableRearScreenCover,
    disableDoubleTapWake,
    enable18ProFeatures,
    enableBatteryRing && batteryRingSupported,
    autoWallpaperEnabled,
    rearScreenOffTimeoutActive,
    faceEnrollmentCompat,
    keepRearScreenOnInGame,
    doubleTapSleepFilterActive,
    musicWidgetWhitelistActive,
    rearMedia.videoResume,
    rearMedia.videoUnlockLimits,
    rearMedia.videoKeepAudio,
    rearMedia.rearLyric,
    rearMedia.rearMusicCard,
).count { it }

/** 背屏视频壁纸三项与背屏实时歌词的开关值，一起在界面层级间传递。 */
internal data class RearMediaSwitches(
    val videoResume: Boolean = false,
    val videoUnlockLimits: Boolean = false,
    val videoKeepAudio: Boolean = false,
    val rearLyric: Boolean = false,
    /** 歌词的子选项，不单独计入开启数。 */
    val rearLyricInAod: Boolean = false,
    val rearMusicCard: Boolean = false,
)

/** [RearMediaSwitches] 里的单项，用于开关回调。 */
internal enum class RearMediaSwitch {
    VIDEO_RESUME,
    VIDEO_UNLOCK_LIMITS,
    VIDEO_KEEP_AUDIO,
    REAR_LYRIC,
    REAR_LYRIC_IN_AOD,
    REAR_MUSIC_CARD,
}
