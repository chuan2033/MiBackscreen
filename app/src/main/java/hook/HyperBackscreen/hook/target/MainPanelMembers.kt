package hook.HyperBackscreen.hook.target

import java.lang.reflect.Field
import java.lang.reflect.Method

/** MainPanel 各方法里的固定日志字符串，整个常量精确匹配。 */
internal object MainPanelAnchors {
    const val RESUME = "onResume"
    const val PAUSE = "onPause"
    const val DESTROY = "on destroy"
    const val AOD_CHANGED = "onAodStateChanged inAod = "
    const val SAVE_SELECTION = "Save user select, new index = "
    const val SWITCH_WALLPAPER = "onSubScreenWidgetChanged, new widgets size = "
    const val ENTER_EDIT = "setEdit: isEdit = true"
    const val UPDATE_STATE = "updateState: newState = "

    val all = listOf(RESUME, PAUSE, DESTROY, AOD_CHANGED, SAVE_SELECTION, SWITCH_WALLPAPER, ENTER_EDIT, UPDATE_STATE)
}

/**
 * 背屏中心 `MainPanel`（类名不混淆）里被混淆的方法与字段，按日志字符串与读写关系定位。
 *
 * 判据在 17 Pro Max `426091816`、`426110614` 与 18 Pro Max `426092316` 上逐条核对过：
 * 生命周期与保存方法各有固定日志；退出编辑请求没有字符串，但息屏切换方法会调用它；
 * 字段按「哪个方法读或写它」认出。
 */
internal class MainPanelMembers(
    val resume: Method,
    val pause: Method,
    val destroy: Method,
    /** 息屏切换 (boolean)void，参数是 inAod。 */
    val aodChanged: Method,
    /** 请求退出编辑 (boolean)void，参数为 true 表示取消。 */
    val requestExitEdit: Method,
    /** 保存用户选中的壁纸下标。 */
    val saveSelection: Method,
    /** 切换到指定下标的壁纸 (int, List)void。 */
    val switchWallpaper: Method,
    /** 是否在编辑模式。 */
    val editing: Field,
    /** 面板状态，0 为空闲。 */
    val state: Field,
    /** 壁纸列表。 */
    val widgets: Field,
    /** 编辑模式里正在预览的下标。 */
    val previewIndex: Field,
    /** 已保存的选中下标。 */
    val selectedIndex: Field,
) {
    companion object {
        @Volatile
        private var cached: MainPanelMembers? = null

        @Volatile
        private var cachedFor: Class<*>? = null

        @JvmStatic
        @Synchronized
        fun resolve(classLoader: ClassLoader, panelClass: Class<*>): MainPanelMembers? {
            if (cachedFor === panelClass) return cached
            cached = runCatching { build(classLoader, panelClass) }.getOrNull()
            cachedFor = panelClass
            return cached
        }

        private fun build(classLoader: ClassLoader, panel: Class<*>): MainPanelMembers? {
            fun byString(text: String) = TargetResolver.resolveMethodUsingString(classLoader, panel, text)

            val resume = byString(MainPanelAnchors.RESUME)?.takeIf { it.parameterCount == 0 } ?: return null
            val pause = byString(MainPanelAnchors.PAUSE)?.takeIf { it.parameterCount == 0 } ?: return null
            val destroy = byString(MainPanelAnchors.DESTROY)?.takeIf { it.parameterCount == 0 } ?: return null
            val aodChanged = byString(MainPanelAnchors.AOD_CHANGED)
                ?.takeIf { it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) }
                ?: return null
            val requestExitEdit = TargetResolver.invokedMethods(classLoader, aodChanged, panel)
                .filter { it != aodChanged && it.returnType == Void.TYPE }
                .singleOrNull { it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) }
                ?: return null
            val saveSelection = byString(MainPanelAnchors.SAVE_SELECTION) ?: return null
            val switchWallpaper = byString(MainPanelAnchors.SWITCH_WALLPAPER)
                ?.takeIf { it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, List::class.java)) }
                ?: return null
            val enterEdit = byString(MainPanelAnchors.ENTER_EDIT) ?: return null
            val updateState = byString(MainPanelAnchors.UPDATE_STATE) ?: return null

            val int = Int::class.javaPrimitiveType!!
            val editing = TargetResolver.resolveWrittenField(
                classLoader, enterEdit, Boolean::class.javaPrimitiveType!!
            ) ?: return null
            val previewIndex = TargetResolver.resolveReadField(classLoader, enterEdit, int) ?: return null
            val selectedIndex = TargetResolver.resolveReadField(classLoader, saveSelection, int) ?: return null
            val state = TargetResolver.resolveWrittenField(classLoader, updateState, int) ?: return null
            val widgets = TargetMembers.uniqueFieldOfType(panel, List::class.java)
                ?.apply { isAccessible = true } ?: return null
            if (previewIndex == selectedIndex) return null
            listOf(resume, pause, destroy, aodChanged, requestExitEdit, saveSelection, switchWallpaper)
                .forEach { it.isAccessible = true }
            return MainPanelMembers(
                resume, pause, destroy, aodChanged, requestExitEdit, saveSelection, switchWallpaper,
                editing, state, widgets, previewIndex, selectedIndex,
            )
        }

        private val WIDGET_ID = Regex("""^Widget\{mId=(-?\d+)""")

        /** 壁纸条目里保存的数据对象：toString 以 `Widget{mId=` 开头的那个字段，按条目类缓存。 */
        private val beanFields = java.util.concurrent.ConcurrentHashMap<Class<*>, Field>()

        /** 壁纸条目的 id：取条目里数据对象 `toString()` 的 `mId`。 */
        @JvmStatic
        fun widgetId(widget: Any?): Int? {
            if (widget == null) return null
            val type = widget.javaClass
            beanFields[type]?.let { field -> return parseWidgetId(runCatching { field.get(widget) }.getOrNull()) }
            for (field in type.declaredFields) {
                if (field.type.isPrimitive || field.type == String::class.java) continue
                field.isAccessible = true
                val value = runCatching { field.get(widget) }.getOrNull() ?: continue
                val id = parseWidgetId(value) ?: continue
                beanFields[type] = field
                return id
            }
            return null
        }

        private fun parseWidgetId(bean: Any?): Int? {
            val text = runCatching { bean?.toString() }.getOrNull() ?: return null
            return WIDGET_ID.find(text)?.groupValues?.get(1)?.toIntOrNull()
        }
    }
}
