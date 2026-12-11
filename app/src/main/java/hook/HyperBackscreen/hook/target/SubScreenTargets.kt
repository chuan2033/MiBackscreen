package hook.HyperBackscreen.hook.target

/**
 * 一个宿主类的定位规格。
 *
 * [strings] 是判据：类里必须出现这些字符串常量，混淆器不会改字符串，宿主重新分配类名时判据仍然成立。
 * [packages] 收窄搜索范围，只能写宿主里不混淆的真实包名。R8 会随版本整体挪动混淆包名（背屏中心
 * `426110614` 把 `e2` 挪成 `f2`），混淆包名不能当搜索范围。
 * 没有按名字兜底：DexKit 不可用或判据失配时定位失败，调用方跳过安装。
 */
internal class ClassTarget(
    val id: String,
    val packages: List<String>,
    val strings: List<String>,
    /**
     * true 时 [strings] 按整个常量精确相等匹配（默认是子串匹配）。像 "music" 这种短词
     * 用子串匹配会命中一大片类，必须精确匹配。
     */
    val exactStrings: Boolean = false,
    /**
     * 可选的结构校验：类加载出来后再按方法形状确认一次。字符串命中多个时用它挑出唯一一个；
     * 缓存 / 兜底名字加载出来的类同样要过这一关，不满足视为失配。
     */
    val shape: ((Class<*>) -> Boolean)? = null,
)

/**
 * 背屏中心（com.xiaomi.subscreencenter）里的混淆类与混淆方法。
 *
 * 全部按字符串、签名等特征定位，不写混淆名。判据来自 `dexdump -d`，在 17 Pro Max
 * `426091816`、`426110614` 与 18 Pro Max `426092316` 三个版本的完整 dex 上逐条验证过唯一性
 * （`HostDexAnalysisTest`）。
 */
internal object SubScreenTargets {
    /** 应用卡列表管理器（单例）：保存、取列表、分发给上滑面板。 */
    @JvmField
    val APP_LIST_MANAGER = ClassTarget(
        id = "app_list_manager",
        packages = emptyList(),
        strings = listOf("saveAppInfoList: appInfoList is empty"),
    )

    /** 应用卡列表监听器：(ArrayList, String, 条目) 回调。 */
    @JvmField
    val APP_LIST_LISTENER = ClassTarget(
        id = "app_list_listener",
        packages = emptyList(),
        strings = listOf("onDataUpdate: return"),
    )

    /** 背屏应用卡列表里每张卡的点击处理（View.OnClickListener）。 */
    @JvmField
    val LAUNCHER_HOLDER = ClassTarget(
        id = "launcher_holder",
        packages = emptyList(),
        strings = listOf("onBindViewHolder: enter unlocked = "),
    )

    /** 应用卡条目（LauncherAppInfo），字段对应见 [LauncherEntryFields]。 */
    @JvmField
    val LAUNCHER_ENTRY = ClassTarget(
        id = "launcher_entry",
        packages = emptyList(),
        strings = listOf("LauncherAppInfo{mAppName='"),
    )

    /** 设备配置：背屏应用小部件等功能开关。 */
    @JvmField
    val DEVICE_CONFIG = ClassTarget(
        id = "device_config",
        packages = emptyList(),
        strings = listOf("MIUI_FLAG_DISABLE_SUBSCREEN_DOUBLE_TAP"),
    )

    /** 引导页是否已看过的设置。 */
    @JvmField
    val GUIDE_SETTINGS = ClassTarget(
        id = "guide_settings",
        packages = emptyList(),
        strings = listOf("off_screen_guide"),
    )

    /** 上滑面板手势（LauncherPanelGestureImpl）。 */
    @JvmField
    val LAUNCHER_GESTURE = ClassTarget(
        id = "launcher_gesture",
        packages = emptyList(),
        strings = listOf("interceptScrollEvent: notOnTop = "),
    )

    /** 长按进入编辑模式的手势：(MotionEvent)boolean 门控、(MotionEvent)void 触摸、run() 触发。 */
    @JvmField
    val LONG_PRESS = ClassTarget(
        id = "long_press_gesture",
        packages = emptyList(),
        strings = listOf("Widgets is empty, not enter editing mode!!!"),
        shape = SubScreenMembers::isLongPressGesture,
    )

    @JvmField
    val SERVICE_BINDER = ClassTarget(
        id = "service_binder",
        packages = emptyList(),
        strings = listOf("com.xiaomi.subscreencenter.service.ISubScreen"),
    )

    /**
     * 背屏音乐控件判定类：静态 c(String)boolean 判断包名是否音乐应用（"unified.music" 恒为真，
     * 其余查云控 Map 里类型是否为 "music"），静态 b()HashSet 收集白名单交给 MAML 音乐控件。
     * 短词 "music" 必须精确匹配，再按方法形状确认。
     */
    @JvmField
    val MUSIC_WHITELIST = ClassTarget(
        id = "music_whitelist",
        packages = emptyList(),
        strings = listOf("unified.music", "music"),
        exactStrings = true,
        shape = MusicWhitelistShape::matches,
    )

    val all: List<ClassTarget> = listOf(
        APP_LIST_MANAGER,
        APP_LIST_LISTENER,
        LAUNCHER_HOLDER,
        LAUNCHER_ENTRY,
        DEVICE_CONFIG,
        GUIDE_SETTINGS,
        LAUNCHER_GESTURE,
        LONG_PRESS,
        SERVICE_BINDER,
        MUSIC_WHITELIST,
    )

    /**
     * 设备配置里「背屏应用小部件可用」的判定：类里无参 boolean 方法中唯一用到常数 4 的
     * （读两个静态开关，版本号不低于 4 且已启用才返回 true）。
     */
    @JvmStatic
    fun deviceConfigAppWidget(owner: String): MethodTarget = MethodTarget(
        id = "device_config_app_widget",
        ownerClass = owner,
        returnType = "boolean",
        parameterTypes = emptyList(),
        usingNumbers = listOf(4),
    )

    /** 上滑面板手势的预检：唯一用到 "precheck: app widget disabled" 的 (MotionEvent)boolean。 */
    @JvmStatic
    fun launcherGesturePrecheck(owner: String): MethodTarget = MethodTarget(
        id = "launcher_gesture_precheck",
        ownerClass = owner,
        returnType = "boolean",
        parameterTypes = listOf("android.view.MotionEvent"),
        bodyStrings = listOf("precheck: app widget disabled"),
    )
}
