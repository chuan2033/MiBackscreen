package hook.HyperBackscreen.ui.aegis

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.DialogButtonRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 启动时的公告弹窗：多条时左右翻页。
 *
 * [allowed] 为假时先不弹（更新弹窗、背屏兼容提示正在显示），一次只出一个提示。
 * 点「知道了」读完全部才记已读；「稍后再看」与点弹窗外面只记「今天弹过」。
 */
@Composable
internal fun NoticeLaunchDialog(
    notices: List<AegisNotice>,
    allowed: Boolean,
    mutedIds: Set<Long>,
    onSetMuted: (id: Long, muted: Boolean) -> Unit,
    onDismiss: (markRead: Boolean) -> Unit,
) {
    // 退场有动画，而 notices 在按下按钮时就清空了：留住最后一份非空列表，卡片淡出时不会先变成空壳。
    var rendered by remember { mutableStateOf(notices) }
    LaunchedEffect(notices) {
        if (notices.isNotEmpty()) rendered = notices
    }
    if (rendered.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { rendered.size })
    val scope = rememberCoroutineScope()
    val page = pagerState.currentPage.coerceIn(0, rendered.lastIndex)
    val current = rendered[page]
    val isLast = page == rendered.lastIndex

    AppDialog(
        show = allowed && notices.isNotEmpty(),
        title = stringResource(R.string.notice_dialog_title),
        summary = if (rendered.size > 1) {
            stringResource(R.string.notice_dialog_count, page + 1, rendered.size)
        } else {
            null
        },
        onDismissRequest = { onDismiss(false) },
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp),
            pageSpacing = 16.dp,
            verticalAlignment = Alignment.Top,
        ) { index ->
            NoticePage(rendered[index])
        }

        // 紧急公告不给静音：这一档存在的意义就是保证它一定会被看到。
        val mutable = current.levelTier != NoticeLevel.CRITICAL
        if (mutable || rendered.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (mutable) {
                    val muted = current.id in mutedIds
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Checkbox) { onSetMuted(current.id, !muted) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            state = ToggleableState(muted),
                            onClick = null,
                        )
                        Text(
                            text = stringResource(R.string.notice_dialog_mute),
                            modifier = Modifier.padding(start = 8.dp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (rendered.size > 1) {
                    PagerDots(count = rendered.size, selected = page)
                }
            }
        }

        DialogButtonRow(
            modifier = Modifier.padding(top = 12.dp),
            secondaryText = stringResource(R.string.notice_dialog_later),
            onSecondary = { onDismiss(false) },
            primaryText = stringResource(if (isLast) R.string.notice_dialog_done else R.string.notice_dialog_next),
            onPrimary = {
                if (isLast) {
                    onDismiss(true)
                } else {
                    scope.launch { pagerState.animateScrollToPage(page + 1) }
                }
            },
        )
    }
}

/** 一页：标题、分类与日期、正文（服务端净化过的 HTML，链接可点）。 */
@Composable
private fun NoticePage(notice: AegisNotice) {
    val linkColor = MiuixTheme.colorScheme.primary
    val body = remember(notice.content, notice.summary, linkColor) {
        if (notice.content.isNotBlank()) {
            AnnotatedString.fromHtml(
                htmlString = notice.content,
                linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor)),
            )
        } else {
            AnnotatedString(notice.summary)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        if (notice.title.isNotBlank()) {
            Text(
                text = notice.title,
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(6.dp))
        }
        NoticeMeta(notice)
        Spacer(Modifier.height(10.dp))
        Text(
            text = body,
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.body1,
        )
    }
}

/** 紧要程度标签（普通的不显示）+ 分类 + 发布日期。 */
@Composable
private fun NoticeMeta(notice: AegisNotice) {
    val levelLabel = when (notice.levelTier) {
        NoticeLevel.CRITICAL -> stringResource(R.string.notice_level_critical)
        NoticeLevel.IMPORTANT -> stringResource(R.string.notice_level_important)
        NoticeLevel.NORMAL -> null
    }
    val typeLabel = noticeTypeLabel(notice.type)
    val date = parseNoticeTime(notice.displayTime)?.let {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (levelLabel != null) {
            val accent = if (notice.levelTier == NoticeLevel.CRITICAL) {
                MiuixTheme.colorScheme.error
            } else {
                MiuixTheme.colorScheme.primary
            }
            Text(
                text = levelLabel,
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                color = accent,
                fontSize = 11.sp,
            )
        }
        Text(
            text = listOfNotNull(typeLabel, date).joinToString(" · "),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
        )
    }
}

@Composable
private fun noticeTypeLabel(type: String): String? = when (type.trim().lowercase()) {
    "notice" -> stringResource(R.string.notice_type_notice)
    "activity" -> stringResource(R.string.notice_type_activity)
    "maintenance" -> stringResource(R.string.notice_type_maintenance)
    "update" -> stringResource(R.string.notice_type_update)
    "security" -> stringResource(R.string.notice_type_security)
    "" -> null
    else -> type.trim()
}

/** 页码点：当前那一颗拉长，小尺寸下比单纯换色更容易认出来。 */
@Composable
private fun PagerDots(count: Int, selected: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val active = index == selected
            val width by animateDpAsState(targetValue = if (active) 18.dp else 6.dp, label = "noticeDotWidth")
            val color by animateColorAsState(
                targetValue = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondary,
                label = "noticeDotColor",
            )
            Box(
                modifier = Modifier
                    .width(width)
                    .height(6.dp)
                    .background(color = color, shape = CircleShape),
            )
        }
    }
}
