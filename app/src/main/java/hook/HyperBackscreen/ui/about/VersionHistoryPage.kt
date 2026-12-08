package hook.HyperBackscreen.ui.about

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import hook.HyperBackscreen.BuildConfig
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.updater.UpdateChecker
import hook.HyperBackscreen.ui.aegis.parseNoticeTime
import hook.HyperBackscreen.ui.updater.UpdateInfo
import hook.HyperBackscreen.ui.updater.releaseNotesText
import hook.HyperBackscreen.ui.theme.currentAppColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 「版本历史」二级页：按发布时间倒序列出每个正式版的更新说明。 */
@Composable
internal fun VersionHistoryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var releases by remember { mutableStateOf<List<UpdateInfo>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    // 递增一次就重新加载；「重试」跳过半天缓存直接请求。
    var reloadRequest by remember { mutableIntStateOf(0) }
    val loadingDescription = stringResource(R.string.about_version_history_loading)
    LaunchedEffect(reloadRequest) {
        loading = true
        val result = UpdateChecker.history(context, force = reloadRequest > 0)
        releases = result.releases
        failed = result.failed
        loading = false
    }


    DetailPageScaffold(
        title = stringResource(R.string.about_version_history),
        onBack = onBack,
    ) {
        when {
            loading -> items(4) {
                ReleaseSkeletonCard(
                    // 只在第一张骨架卡上挂描述，读屏念一次「正在加载」，不重复四遍。
                    modifier = if (it == 0) {
                        Modifier.semantics {
                            contentDescription = loadingDescription
                            liveRegion = LiveRegionMode.Polite
                        }
                    } else {
                        Modifier.clearAndSetSemantics {}
                    }
                )
                Spacer(Modifier.height(6.dp))
            }
            failed -> item {
                StatusCard(
                    text = stringResource(R.string.about_version_history_failed),
                    onRetry = { reloadRequest++ }
                )
            }
            releases.isEmpty() -> item {
                StatusCard(
                    text = stringResource(R.string.about_version_history_empty),
                    onRetry = { reloadRequest++ }
                )
            }
            else -> items(releases.size) { index ->
                ReleaseCard(releases[index])
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/** 空状态 / 失败提示：和其它页面的提示一样放在卡片里；失败时下方给一个重试。 */
@Composable
private fun StatusCard(text: String, onRetry: (() -> Unit)? = null) {
    CardBlock(pressFeedbackType = PressFeedbackType.None) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2
        )
        if (onRetry != null) {
            TextButton(
                text = stringResource(R.string.common_retry),
                onClick = onRetry,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun ReleaseCard(info: UpdateInfo) {
    var expanded by remember { mutableStateOf(false) }
    val expandedState = stringResource(R.string.common_expanded)
    val collapsedState = stringResource(R.string.common_collapsed)
    CardBlock(pressFeedbackType = PressFeedbackType.None) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 整张卡可点：读屏会念出「按钮，已收起，双击展开」，而不只是一段没有角色的文字。
                .clickable(
                    onClickLabel = stringResource(
                        if (expanded) R.string.about_version_history_collapse
                        else R.string.about_version_history_expand
                    ),
                    role = Role.Button
                ) { expanded = !expanded }
                .semantics {
                    stateDescription = if (expanded) expandedState else collapsedState
                }
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "v" + info.versionName,
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.title4
                )
                // 标出当前安装的版本，翻历史时能知道自己落后了几个版本。
                if (info.versionCode == BuildConfig.VERSION_CODE.toLong()) {
                    Text(
                        text = stringResource(R.string.about_version_history_current),
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 11.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatReleaseDate(info.publishedAt),
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    style = MiuixTheme.textStyles.body2
                )
            }
            Spacer(Modifier.height(8.dp))
            // 同一个 Text 只换内容和行数，高度由 animateContentSize 平滑过渡，
            // 不再是两个 AnimatedVisibility 一出一进导致卡片高度先缩后涨。
            // 有 Markdown 原文时跳过小标题取前两条正文；服务端的 summary 会把「修复」「新增」这类
            // 小标题拼进正文开头，只在只有 HTML 说明时用它。
            val preview = remember(info) {
                AnnotatedString(
                    if (info.notes.markdown.isNotBlank()) notesPreview(info.notes.markdown) else info.notes.summary
                )
            }
            val codeBackground = currentAppColors.codeBackground
            val linkColor = MiuixTheme.colorScheme.primary
            val full = remember(info, codeBackground, linkColor) {
                releaseNotesText(info.notes, codeBackground, linkColor)
            }
            // 摘要与全文交叉淡入淡出，高度同时平滑过渡：新文字随卡片长高逐渐显出来，
            // 不再是先整段换成全文、再把被裁掉的部分撑开。
            AnimatedContent(
                targetState = expanded,
                modifier = Modifier.fillMaxWidth(),
                transitionSpec = {
                    (fadeIn(tween(ExpandFadeInMillis, delayMillis = ExpandFadeOutMillis / 2)) togetherWith
                        fadeOut(tween(ExpandFadeOutMillis))) using
                        SizeTransform(clip = true) { _, _ ->
                            tween(ExpandSizeMillis, easing = FastOutSlowInEasing)
                        }
                },
                label = "releaseNotesExpand"
            ) { showFull ->
                Text(
                    text = if (showFull) full else preview,
                    modifier = Modifier.fillMaxWidth(),
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (showFull) 0.85f else 0.7f),
                    style = MiuixTheme.textStyles.body2,
                    maxLines = if (showFull) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.about_version_history_collapse
                        else R.string.about_version_history_expand
                    ),
                    color = MiuixTheme.colorScheme.primary,
                    style = MiuixTheme.textStyles.body2
                )
            }
        }
    }
}

/** 默认预览：取更新说明的前两条非空行，去掉列表符号与行内标记。 */
private fun notesPreview(markdown: String): String {
    val lines = markdown.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            line.removePrefix("- ").removePrefix("* ").removePrefix("•  ")
                .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
                .replace(Regex("`([^`]+)`"), "$1")
                .replace(Regex("\\*([^*]+)\\*"), "$1")
        }
        .take(2)
        .toList()
    return lines.joinToString("\n").ifEmpty { markdown.trim().take(60) }
}

/** 加载占位卡片：四条流光灰条，布局对齐真实的版本卡片。 */
@Composable
private fun ReleaseSkeletonCard(modifier: Modifier = Modifier) {
    CardBlock(modifier = modifier, pressFeedbackType = PressFeedbackType.None) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShimmerBar(widthFraction = 0.45f, height = 16.dp)
            ShimmerBar(widthFraction = 0.3f, height = 11.dp)
            ShimmerBar(widthFraction = 0.92f, height = 13.dp)
            ShimmerBar(widthFraction = 0.62f, height = 13.dp)
        }
    }
}

@Composable
private fun ShimmerBar(widthFraction: Float, height: Dp) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(
                Brush.linearGradient(
                    colors = shimmerColors,
                    start = Offset(progress * 600f, 0f),
                    end = Offset(progress * 600f + 300f, 0f)
                )
            )
    )
}

private val shimmerColors: List<Color>
    @Composable get() {
        val colors = currentAppColors
        return listOf(colors.shimmerBase, colors.shimmerHighlight, colors.shimmerBase)
    }

/** 发布时间（RFC 3339）按本机时区显示成日期；解析不了时取前 10 个字符。 */
private fun formatReleaseDate(iso: String): String {
    if (iso.isEmpty()) return ""
    val millis = parseNoticeTime(iso) ?: return iso.take(10)
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
}

/** 版本卡片展开 / 收起：高度过渡与文字淡出、淡入的时长。 */
private const val ExpandSizeMillis = 280
private const val ExpandFadeOutMillis = 120
private const val ExpandFadeInMillis = 220
