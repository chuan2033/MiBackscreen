package hook.HyperBackscreen.hook.target

import hook.HyperBackscreen.common.Constants
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 主题商店「我的背屏」列表管理器（`RearListDataManager`，类名不混淆）的单例与读写方法。
 *
 * - 单例：`Companion` 类型的静态字段 + Companion 里唯一返回管理器的无参方法。
 * - 已应用列表：无参返回 List 的方法里，唯一调用了「带 `getRearListFromDB invalidMtzList : `
 *   日志的过滤方法」的那个（数据库列表过滤掉无效 MTZ 后返回）。
 * - 写回：接收一个列表条目、返回 long 的方法。宿主有两个（INSERT OR REPLACE 与 upsert），
 *   按主键 (resId, applyId) 写回同一行，效果相同，取其一即可。
 *
 * 判据在主题商店 11560、18 Pro Max ROM 版与 11.6.2.2 上核对过。
 */
internal object ThemeRearList {
    private const val DB_LIST_FILTER_LOG = "getRearListFromDB invalidMtzList : "

    private class Targets(
        val instanceField: java.lang.reflect.Field,
        val instanceGetter: Method,
        val dbList: Method,
        val persist: Method?,
    )

    @Volatile
    private var cached: Targets? = null

    @Volatile
    private var cachedLoader: ClassLoader? = null

    @Synchronized
    private fun targets(classLoader: ClassLoader): Targets? {
        if (cachedLoader === classLoader) return cached
        cached = runCatching { build(classLoader) }.getOrNull()
        cachedLoader = classLoader
        return cached
    }

    private fun build(classLoader: ClassLoader): Targets? {
        val manager = Class.forName(Constants.THEME_REAR_DATA_MANAGER_CLASS, false, classLoader)
        val companion = Class.forName("${manager.name}\$Companion", false, classLoader)
        val item = Class.forName(Constants.THEME_REAR_LIST_ITEM_CLASS, false, classLoader)
        val instanceField = TargetMembers.uniqueStaticFieldOfType(manager, companion) ?: return null
        val instanceGetter = TargetMembers.uniqueMethod(companion, manager) ?: return null
        val filter = TargetResolver.resolveMethodUsingString(classLoader, manager, DB_LIST_FILTER_LOG) ?: return null
        val dbList = manager.declaredMethods
            .filter { !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == List::class.java }
            .singleOrNull { candidate -> filter in TargetResolver.invokedMethods(classLoader, candidate, manager) }
            ?: return null
        val persist = manager.declaredMethods
            .filter {
                !Modifier.isStatic(it.modifiers) && it.returnType == Long::class.javaPrimitiveType
                    && it.parameterTypes.contentEquals(arrayOf(item))
            }
            .minByOrNull { it.name }
        listOfNotNull(instanceField, instanceGetter, dbList, persist).forEach { it.isAccessible = true }
        instanceField.isAccessible = true
        return Targets(instanceField, instanceGetter, dbList, persist)
    }

    /** 列表管理器单例；定位失败或宿主还没初始化时返回 null。 */
    @JvmStatic
    fun manager(classLoader: ClassLoader): Any? {
        val targets = targets(classLoader) ?: return null
        return runCatching {
            val companion = targets.instanceField.get(null) ?: return null
            targets.instanceGetter.invoke(companion)
        }.getOrNull()
    }

    /** 已应用的背屏列表（数据库里的条目）。 */
    @JvmStatic
    fun appliedItems(classLoader: ClassLoader, manager: Any?): List<*>? {
        if (manager == null) return null
        val targets = targets(classLoader) ?: return null
        return runCatching { targets.dbList.invoke(manager) as? List<*> }.getOrNull()
    }

    /** 把改过的条目按主键写回数据库；成功返回 true。 */
    @JvmStatic
    @Throws(Throwable::class)
    fun persist(classLoader: ClassLoader, manager: Any, item: Any): Boolean {
        val method = targets(classLoader)?.persist ?: return false
        method.invoke(manager, item)
        return true
    }
}
