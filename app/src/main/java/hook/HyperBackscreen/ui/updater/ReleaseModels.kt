package hook.HyperBackscreen.ui.updater

import kotlinx.serialization.Serializable

/**
 * Aegis 发布中心的响应结构（`/releases/check`、`/releases`），字段名与服务端一致。
 * 全部字段都有默认值：服务端加字段、省略可空字段都不影响解析。
 */
@Serializable
internal data class ReleaseAsset(
    val id: Long = 0L,
    val abi: String = "",
    val label: String = "",
    val downloadUrl: String = "",
    val fileSize: Long = 0L,
    val sha256: String = "",
)

@Serializable
internal data class ReleaseView(
    val id: Long = 0L,
    val version: String = "",
    val versionCode: Long = 0L,
    val title: String = "",
    /** 净化后的 HTML，任何格式的更新说明都有这一份。 */
    val notes: String = "",
    /** `markdown` 或 `html`。 */
    val notesFormat: String = "",
    /** `notesFormat=markdown` 时的原文，否则为空。 */
    val notesMarkdown: String = "",
    /** 纯文本摘要，≤160 字。 */
    val summary: String = "",
    val updateType: String = "",
    val assets: List<ReleaseAsset> = emptyList(),
    val publishedAt: String = "",
)

/** `changelog` 里的一项：检测时跨越的每个版本。 */
@Serializable
internal data class ReleaseChangelog(
    val version: String = "",
    val versionCode: Long = 0L,
    val title: String = "",
    val summary: String = "",
    val notes: String = "",
    val notesFormat: String = "",
    val notesMarkdown: String = "",
    val updateType: String = "",
    val publishedAt: String = "",
)

@Serializable
internal data class ReleaseCheck(
    val hasUpdate: Boolean = false,
    val currentVersionCode: Long = 0L,
    /** 跨越的全部版本里最重的一档：`optional` / `recommended` / `force`。 */
    val updateType: String = "",
    val forceReason: String = "",
    val release: ReleaseView? = null,
    /** 服务端按 ABI 偏好选好的安装包。 */
    val asset: ReleaseAsset? = null,
    val changelog: List<ReleaseChangelog> = emptyList(),
    /** 建议的下次检测间隔（秒）。 */
    val nextCheckAfter: Long = 0L,
)

@Serializable
internal data class ReleasePage(
    val items: List<ReleaseView> = emptyList(),
    val page: Int = 1,
    val limit: Int = 0,
    val total: Int = 0,
    val totalPages: Int = 0,
)
