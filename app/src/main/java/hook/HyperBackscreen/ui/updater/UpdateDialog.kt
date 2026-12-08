package hook.HyperBackscreen.ui.updater

import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.DialogButtonRow
import hook.HyperBackscreen.ui.theme.currentAppColors
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hook.HyperBackscreen.R
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 检测到新版本时的弹窗：这次跨越的每个版本的更新说明 + 「取消」「下载」。
 * 强制更新（[UpdateInfo.force]）没有「取消」，点弹窗外面也关不掉。
 */
@Composable
fun UpdateDialog(
    update: UpdateInfo?,
    downloadFailed: Boolean = false,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val force = update?.force == true
    AppDialog(
        show = update != null,
        title = stringResource(R.string.update_available_title),
        onDismissRequest = if (force) null else onDismiss
    ) {
        update?.let { info ->
            val codeBackground = currentAppColors.codeBackground
            val linkColor = MiuixTheme.colorScheme.primary
            val body = remember(info, codeBackground, linkColor) { updateBody(info, codeBackground, linkColor) }
            Text(
                text = body,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.body1
            )
        }
        if (force) {
            Text(
                text = stringResource(R.string.update_force_hint),
                modifier = Modifier.padding(top = 8.dp),
                color = MiuixTheme.colorScheme.primary,
                style = MiuixTheme.textStyles.body2,
            )
        }
        if (downloadFailed) {
            Text(
                text = stringResource(R.string.activity_open_failed),
                modifier = Modifier.padding(top = 8.dp),
                color = MiuixTheme.colorScheme.error,
            )
        }
        DialogButtonRow(
            modifier = Modifier.padding(top = 12.dp),
            secondaryText = if (force) null else stringResource(R.string.update_cancel),
            onSecondary = onDismiss,
            primaryText = stringResource(if (downloadFailed) R.string.common_retry else R.string.update_download),
            onPrimary = onDownload
        )
    }
}

/** 每个跨越的版本：版本号（与标题）加粗，下面是它的更新说明。 */
private fun updateBody(info: UpdateInfo, codeBackground: Color, linkColor: Color): AnnotatedString =
    buildAnnotatedString {
        val sections = info.changelog.ifEmpty { listOf(info.notes) }
        sections.forEachIndexed { index, notes ->
            if (index > 0) append("\n\n")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp)) {
                append("v")
                append(notes.versionName)
                if (index == 0 && info.title.isNotBlank()) {
                    append("  ")
                    append(info.title)
                }
            }
            append("\n\n")
            append(releaseNotesText(notes, codeBackground, linkColor))
        }
    }

/**
 * 一个版本的更新说明：有 Markdown 原文时按它排版；只有 HTML（富文本编辑器写的）时交给
 * Compose 的 HTML 转换；都没有就显示摘要。
 */
internal fun releaseNotesText(notes: ReleaseNotes, codeBackground: Color, linkColor: Color): AnnotatedString = when {
    notes.markdown.isNotBlank() -> updateNotes(notes.markdown, codeBackground)
    notes.html.isNotBlank() -> AnnotatedString.fromHtml(
        htmlString = notes.html,
        linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor)),
    )
    else -> AnnotatedString(notes.summary)
}

private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val BULLET = Regex("^[-*]\\s+(.*)$")
private val ORDERED = Regex("^(\\d+)[.)]\\s+(.*)$")
private val HORIZONTAL_RULE = Regex("^\\s*(-{3,}|\\*{3,}|_{3,})\\s*$")
private val QUOTE = Regex("^>\\s?(.*)$")
private val TABLE_ROW = Regex("^\\|(.+)\\|$")
private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val INLINE = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|(?<!\\*)\\*([^*]+)\\*(?!\\*)")

/** 列表项的悬挂缩进：折行后与文字对齐，不让第二行顶到圆点下面。 */
private fun listParagraphStyle() = ParagraphStyle(
    textIndent = TextIndent(firstLine = 0.sp, restLine = 24.sp),
    lineHeight = 21.sp
)

/** 空行只做段落分隔，压到半行高，否则标题上下会空出一大片。 */
private val SpacerLine = ParagraphStyle(lineHeight = 8.sp)

/** 逐行转换 Markdown：标题、列表、引用、分隔线、表格与行内样式。 */
internal fun updateNotes(markdown: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    var first = true
    var lastWasBlank = false
    markdown.lineSequence().forEach { raw ->
        val line = LINK.replace(raw.trim(), "$1")
        val blank = line.isEmpty()
        // 连续空行按 Markdown 语义只算一个段落分隔，不然空行会叠出一大片。
        if (blank && lastWasBlank) return@forEach
        if (!first) append('\n')
        first = false
        lastWasBlank = blank
        when {
            blank -> withStyle(SpacerLine) { append(" ") }
            HORIZONTAL_RULE.matches(line) -> withStyle(ParagraphStyle(lineHeight = 20.sp)) {
                append("────────────────────")
            }
            else -> {
                val heading = HEADING.find(line)
                val bullet = BULLET.matchEntire(line)
                val ordered = ORDERED.matchEntire(line)
                val quote = QUOTE.matchEntire(line)
                when {
                    heading != null -> withStyle(ParagraphStyle(lineHeight = 26.sp)) {
                        withStyle(headingStyle(heading.groupValues[1].length)) {
                            appendInline(heading.groupValues[2], codeBackground)
                        }
                    }
                    bullet != null -> withStyle(listParagraphStyle()) {
                        append("•  ")
                        appendInline(bullet.groupValues[1], codeBackground)
                    }
                    ordered != null -> withStyle(listParagraphStyle()) {
                        append(ordered.groupValues[1])
                        append(".  ")
                        appendInline(ordered.groupValues[2], codeBackground)
                    }
                    quote != null -> withStyle(listParagraphStyle()) {
                        append("│ ")
                        appendInline(quote.groupValues[1], codeBackground)
                    }
                    TABLE_ROW.matches(line) -> withStyle(listParagraphStyle()) {
                        appendInline(line.trim('|').replace("|", "   "), codeBackground)
                    }
                    else -> withStyle(ParagraphStyle(lineHeight = 21.sp)) { appendInline(line, codeBackground) }
                }
            }
        }
    }
}

private fun headingStyle(level: Int) = SpanStyle(
    fontWeight = FontWeight.Bold,
    fontSize = when (level) {
        1 -> 19.sp
        2 -> 17.sp
        else -> 17.sp
    }
)

/** 行内样式：**加粗**、`代码`、*斜体*；其余原样。 */
private fun AnnotatedString.Builder.appendInline(text: String, codeBackground: Color) {
    var cursor = 0
    for (match in INLINE.findAll(text)) {
        if (match.range.first > cursor) append(text.substring(cursor, match.range.first))
        val bold = match.groupValues[1]
        val code = match.groupValues[2]
        val italic = match.groupValues[3]
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            code.isNotEmpty() -> withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    // 底色来自 AppColors（onSurface 派生），深浅色和 Monet 下都协调。
                    background = codeBackground
                )
            ) { append(code) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}
