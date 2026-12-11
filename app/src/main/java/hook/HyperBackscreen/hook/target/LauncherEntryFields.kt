package hook.HyperBackscreen.hook.target

import android.os.Bundle
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 背屏应用卡条目（LauncherAppInfo）里模块要读写的字段。
 *
 * 字段名会被混淆，这里不写名字：在宿主进程里造一个空条目，给每个字段填上互不相同的标记值，
 * 交给宿主自己的 `toString()` 与「条目转跨进程数据」方法，再按输出里的标签和 Bundle 键名
 * 认出每个字段（[LauncherEntryMapping]）。
 */
internal class LauncherEntryFields(
    val mtzPath: Field,
    val resId: Field,
    val bindApp: Field,
    val icon: Field,
    val previewLight: Field,
    val previewDark: Field,
    val game: Field,
    val cardType: Field,
    val preset: Field,
) {
    companion object {
        @Volatile
        private var cached: LauncherEntryFields? = null

        @Volatile
        private var cachedFor: Class<*>? = null

        /** 定位条目类与列表管理器后探测字段；任何一步失败返回 null。 */
        @JvmStatic
        fun forHost(classLoader: ClassLoader): LauncherEntryFields? {
            val entryClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.LAUNCHER_ENTRY) ?: return null
            val listManager = TargetResolver.resolveClass(classLoader, SubScreenTargets.APP_LIST_MANAGER) ?: return null
            val exporter = SubScreenMembers.entryExporter(listManager, entryClass) ?: return null
            return resolve(entryClass, exporter)
        }

        /**
         * 探测一次并按条目类缓存。[exporter] 是列表管理器里「条目转跨进程数据」的静态方法
         * （[SubScreenMembers.entryExporter]）。探测失败返回 null。
         */
        @JvmStatic
        @Synchronized
        fun resolve(entryClass: Class<*>, exporter: Method): LauncherEntryFields? {
            if (cachedFor === entryClass) return cached
            val result = runCatching { probe(entryClass, exporter) }.getOrNull()
            cached = result
            cachedFor = entryClass
            return result
        }

        private fun probe(entryClass: Class<*>, exporter: Method): LauncherEntryFields? {
            val constructor = entryClass.getDeclaredConstructor().apply { isAccessible = true }
            val fields = entryClass.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) }
                .onEach { it.isAccessible = true }
            val strings = fields.filter { it.type == String::class.java }
            val ints = fields.filter { it.type == Int::class.javaPrimitiveType }
            val booleans = fields.filter { it.type == Boolean::class.javaPrimitiveType }

            fun fresh(): Any = constructor.newInstance().also { entry ->
                strings.forEachIndexed { index, field -> field.set(entry, LauncherEntryMapping.stringMarker(index)) }
                ints.forEachIndexed { index, field -> field.setInt(entry, LauncherEntryMapping.intMarker(index)) }
            }

            fun observe(entry: Any) = LauncherEntryMapping.Observation(
                text = entry.toString(),
                exported = exportedValues(exporter.invoke(null, entry)),
            )

            val base = observe(fresh())
            val booleanProbes = booleans.map { field ->
                val entry = fresh()
                field.setBoolean(entry, true)
                observe(entry)
            }
            val mapping = LauncherEntryMapping.resolve(
                stringCount = strings.size,
                intCount = ints.size,
                base = base,
                booleanProbes = booleanProbes,
            ) ?: return null
            return LauncherEntryFields(
                mtzPath = strings[mapping.mtzPath],
                resId = strings[mapping.resId],
                bindApp = strings[mapping.bindApp],
                icon = strings[mapping.icon],
                previewLight = strings[mapping.previewLight],
                previewDark = strings[mapping.previewDark],
                game = booleans[mapping.game],
                cardType = ints[mapping.cardType],
                preset = booleans[mapping.preset],
            )
        }

        /** 跨进程数据对象里所有 Bundle 字段的键值，合并成一张表。 */
        private fun exportedValues(exported: Any?): Map<String, Any?> {
            if (exported == null) return emptyMap()
            val values = HashMap<String, Any?>()
            var type: Class<*>? = exported.javaClass
            while (type != null && type != Any::class.java) {
                for (field in type.declaredFields) {
                    if (Modifier.isStatic(field.modifiers) || field.type != Bundle::class.java) continue
                    field.isAccessible = true
                    val bundle = field.get(exported) as? Bundle ?: continue
                    for (key in bundle.keySet()) {
                        @Suppress("DEPRECATION")
                        values[key] = bundle.get(key)
                    }
                }
                type = type.superclass
            }
            return values
        }
    }
}

/**
 * 条目字段识别的纯逻辑：输入是标记值探测的结果，输出是各字段在同类型字段列表里的下标。
 *
 * 键名和标签来自宿主：`appInfo.json` 与跨进程 Bundle 用同一套键名
 * （`resId`、`bindApp`、`appIconPath`、`previewLightPath`、`previewDarkPath`、`appCardType`、
 * `isGame`、`isPreset`），MAML 路径只出现在 `toString()` 的 `mMamlPath='` 后面。
 */
internal object LauncherEntryMapping {
    private const val INT_MARKER_BASE = 734_100

    class Observation(val text: String, val exported: Map<String, Any?>)

    class Result(
        val mtzPath: Int,
        val resId: Int,
        val bindApp: Int,
        val icon: Int,
        val previewLight: Int,
        val previewDark: Int,
        val game: Int,
        val cardType: Int,
        val preset: Int,
    )

    @JvmStatic
    fun stringMarker(index: Int): String = "\u0001farside-field-$index\u0001"

    @JvmStatic
    fun intMarker(index: Int): Int = INT_MARKER_BASE + index

    /** [booleanProbes] 按 boolean 字段顺序，每次只把一个字段置为 true。 */
    @JvmStatic
    fun resolve(
        stringCount: Int,
        intCount: Int,
        base: Observation,
        booleanProbes: List<Observation>,
    ): Result? {
        fun stringField(value: Any?): Int? {
            val text = value as? String ?: return null
            return (0 until stringCount).firstOrNull { stringMarker(it) == text }
        }

        fun stringByKey(key: String): Int? = stringField(base.exported[key])

        fun stringAfterLabel(label: String): Int? {
            val start = base.text.indexOf(label)
            if (start < 0) return null
            val rest = base.text.substring(start + label.length)
            return (0 until stringCount).firstOrNull { rest.startsWith(stringMarker(it)) }
        }

        fun intByKey(key: String): Int? {
            val value = base.exported[key] as? Int ?: return null
            return (0 until intCount).firstOrNull { intMarker(it) == value }
        }

        fun booleanByKey(key: String): Int? {
            if (base.exported[key] != false) return null
            val hits = booleanProbes.indices.filter { booleanProbes[it].exported[key] == true }
            return hits.singleOrNull()
        }

        val result = Result(
            mtzPath = stringAfterLabel("mMamlPath='") ?: return null,
            resId = stringByKey("resId") ?: return null,
            bindApp = stringByKey("bindApp") ?: return null,
            icon = stringByKey("appIconPath") ?: return null,
            previewLight = stringByKey("previewLightPath") ?: return null,
            previewDark = stringByKey("previewDarkPath") ?: return null,
            game = booleanByKey("isGame") ?: return null,
            cardType = intByKey("appCardType") ?: return null,
            preset = booleanByKey("isPreset") ?: return null,
        )
        val strings = listOf(
            result.mtzPath, result.resId, result.bindApp, result.icon, result.previewLight, result.previewDark,
        )
        if (strings.toSet().size != strings.size || result.game == result.preset) return null
        return result
    }
}
