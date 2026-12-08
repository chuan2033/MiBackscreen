package hook.HyperBackscreen.ui.aegis

import android.content.Context
import android.util.Log
import dev.aegis.sdk.AegisClient
import dev.aegis.sdk.AegisDevice
import dev.aegis.sdk.AegisException
import hook.HyperBackscreen.BuildConfig
import hook.HyperBackscreen.bridge.PrefsBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * 模块 App 访问 Aegis 的唯一入口：公告、检查更新、版本历史都经过这里。
 *
 * 只写死 baseUrl 与 appKey（构建时从 aegis.properties 注入），安全等级、接口目录等由 `/config` 下发。
 * 应用停在 standard 档，没有 appSecret。没有 aegis.properties 的构建 [isConfigured] 为假，相关功能整体关闭。
 */
internal object AegisEndpoint {

    val isConfigured: Boolean
        get() = BuildConfig.AEGIS_BASE_URL.isNotEmpty() && BuildConfig.AEGIS_APP_KEY.isNotEmpty()

    /** 服务端随时会加字段，省略字段与显式 null 都按默认值处理。 */
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Volatile
    private var client: AegisClient? = null

    private fun client(context: Context): AegisClient = client ?: synchronized(this) {
        client ?: AegisClient.builder(BuildConfig.AEGIS_BASE_URL, BuildConfig.AEGIS_APP_KEY)
            .device {
                AegisDevice.android(
                    id = PrefsBridge.readAegisDeviceId(context),
                    appVersion = BuildConfig.VERSION_NAME,
                )
            }
            .build()
            .also { client = it }
    }

    /** 灰度分桶与内测名单用的设备标识，与请求头 `X-Device-Id` 是同一个值。 */
    fun deviceId(context: Context): String = PrefsBridge.readAegisDeviceId(context.applicationContext)

    /**
     * 一次调用。SDK 的方法都是阻塞的，这里切到 IO 线程。
     *
     * 先拉一次 `/config`（SDK 内部缓存，只有第一次出网）：传输层按它决定安全等级并校准时钟，
     * 没拉过时第一个请求会按 standard 发出，控制台把等级调高后就会被网关拒绝。
     */
    suspend fun <T> call(context: Context, block: (AegisClient) -> T): T = withContext(Dispatchers.IO) {
        check(isConfigured) { "Aegis is not configured: aegis.properties is missing" }
        val sdk = client(context.applicationContext)
        try {
            sdk.config()
            block(sdk)
        } catch (error: AegisException) {
            Log.w(TAG, "Aegis call failed: kind=${error.kind} code=${error.code} hint=${error.hint}", error)
            throw error
        }
    }

    private const val TAG = "Farside"
}
