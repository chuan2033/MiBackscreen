package hook.HyperBackscreen.common

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * 判断系统是否已原生提供 18 Pro 系列背屏功能。
 *
 * 17 Pro Max 从 OS4.0.10.0 内测起自带这些功能，系统背屏模板里多了「智能伙伴」（`ai-mate`）分类；
 * 更早的 17 Pro Max 系统模板没有这个分类，仍然需要模块解锁。
 */
object NativeRearFeatures {
    private const val AI_MATE_TYPE = "ai-mate"
    private const val TEMPLATE_FILE = "rearScreen.json"

    // 系统模板只随系统更新变化，每个进程检测一次即可。
    @Volatile
    private var cached: Boolean? = null

    @JvmStatic
    fun isNative(): Boolean = cached ?: detect().also { cached = it }

    private fun detect(): Boolean = listOf(
        Constants.THEME_REAR_TEMPLATE_NORMAL_PRODUCT_DIR,
        Constants.THEME_REAR_TEMPLATE_NORMAL_SYSTEM_DIR,
    ).any { dir ->
        // 读不到模板时按旧系统处理，解锁照常生效。
        val text = runCatching { File(dir, TEMPLATE_FILE).takeIf { it.isFile }?.readText() }.getOrNull()
        text != null && templateHasAiMate(text)
    }

    /** 模板顶层 `products` 里有 `type` 为 `ai-mate` 的分类时返回 true。 */
    @JvmStatic
    fun templateHasAiMate(json: String): Boolean {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return false
        val products = root["products"] as? JsonArray ?: return false
        return products.any { product ->
            val type = (product as? JsonObject)?.get("type") as? JsonPrimitive
            type?.isString == true && type.content == AI_MATE_TYPE
        }
    }
}
