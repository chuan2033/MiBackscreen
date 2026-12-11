package hook.HyperBackscreen.hook.target

import android.view.MotionEvent
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.function.Consumer

/**
 * 背屏中心混淆类里的成员，按签名与字段类型定位，不写混淆名。
 *
 * 每个方法都要求在所属类里唯一，命中多个或没有命中都返回 null，调用方跳过安装。
 */
internal object SubScreenMembers {

    /** 长按手势类的三个入口。 */
    class LongPress(val gate: Method, val touch: Method, val run: Method)

    /** 应用卡列表管理器的成员。 */
    class AppList(
        /** 取列表：()ArrayList，返回内部列表的副本。 */
        val getter: Method,
        /** 把列表分发给上滑面板：(Consumer)void。 */
        val dispatch: Method,
        /** 保存：(ArrayList, String, 条目)void。 */
        val save: Method,
        /** 单例：类型为自身的静态字段。 */
        val instance: Field,
        /** 内部列表：ArrayList 实例字段。 */
        val items: Field,
        /** 监听器集合：HashSet 实例字段。 */
        val listeners: Field,
    )

    @JvmStatic
    fun isLongPressGesture(candidate: Class<*>): Boolean = longPress(candidate) != null

    @JvmStatic
    fun longPress(owner: Class<*>): LongPress? {
        val gate = TargetMembers.uniqueMethod(owner, Boolean::class.javaPrimitiveType, MotionEvent::class.java)
        val touch = TargetMembers.uniqueMethod(owner, Void.TYPE, MotionEvent::class.java)
        val run = TargetMembers.uniqueMethod(owner, Void.TYPE)
        if (gate == null || touch == null || run == null) return null
        return LongPress(accessible(gate), accessible(touch), accessible(run))
    }

    @JvmStatic
    fun appList(owner: Class<*>, entryClass: Class<*>): AppList? {
        val getter = TargetMembers.uniqueMethod(owner, ArrayList::class.java) ?: return null
        val dispatch = TargetMembers.uniqueMethod(owner, Void.TYPE, Consumer::class.java) ?: return null
        val save = TargetMembers.uniqueMethod(
            owner, Void.TYPE, ArrayList::class.java, String::class.java, entryClass
        ) ?: return null
        val instance = TargetMembers.uniqueStaticFieldOfType(owner, owner) ?: return null
        val items = TargetMembers.uniqueFieldOfType(owner, ArrayList::class.java) ?: return null
        val listeners = TargetMembers.uniqueFieldOfType(owner, HashSet::class.java) ?: return null
        return AppList(
            accessible(getter), accessible(dispatch), accessible(save),
            accessible(instance), accessible(items), accessible(listeners),
        )
    }

    /** 列表监听器的回调：(ArrayList, String, 条目)void。 */
    @JvmStatic
    fun appListCallback(listenerClass: Class<*>, entryClass: Class<*>): Method? =
        TargetMembers.uniqueMethod(
            listenerClass, Void.TYPE, ArrayList::class.java, String::class.java, entryClass
        )?.let(::accessible)

    /** 卡片点击处理里持有的条目：类型为条目类的实例字段。 */
    @JvmStatic
    fun holderEntry(holderClass: Class<*>, entryClass: Class<*>): Field? =
        TargetMembers.uniqueFieldOfType(holderClass, entryClass)?.let(::accessible)

    /** 条目的名称写入方法：唯一的 (String)void。 */
    @JvmStatic
    fun entryNameSetter(entryClass: Class<*>): Method? =
        TargetMembers.uniqueMethod(entryClass, Void.TYPE, String::class.java)?.let(::accessible)

    /** 引导设置里「某个引导是否隐藏」：唯一的 (String)boolean。 */
    @JvmStatic
    fun guideHidden(guideClass: Class<*>): Method? =
        TargetMembers.uniqueMethod(guideClass, Boolean::class.javaPrimitiveType, String::class.java)
            ?.let(::accessible)

    /** 条目转成跨进程数据的静态方法：列表管理器里唯一只收一个条目、返回非 void 的静态方法。 */
    @JvmStatic
    fun entryExporter(listManagerClass: Class<*>, entryClass: Class<*>): Method? {
        var found: Method? = null
        for (method in listManagerClass.declaredMethods) {
            if (method.isBridge || method.isSynthetic) continue
            if (!Modifier.isStatic(method.modifiers)) continue
            if (method.returnType == Void.TYPE || method.returnType == entryClass) continue
            val types = method.parameterTypes
            if (types.size != 1 || types[0] != entryClass) continue
            if (found != null) return null
            found = method
        }
        return found?.let(::accessible)
    }

    private fun accessible(method: Method): Method = method.apply { isAccessible = true }

    private fun accessible(field: Field): Field = field.apply { isAccessible = true }
}
