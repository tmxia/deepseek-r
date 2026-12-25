package io.github.tmxia.deepseekr.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject


@Immutable
@Serializable
data class DraftAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
    val localPath: String,
    val recentPhotoId: String? = null,
) {
    fun toFileAttachment(size: Long) =
        FileAttachment(id = id, name = name, size = size, isImage = isImage, mimeType = mimeType,
            localPath = localPath)
}

@Immutable
@Serializable
data class FileAttachment(
    val id: String,
    val serverId: String? = null,
    val name: String,
    val size: Long,
    val isImage: Boolean,
    val mimeType: String = "",
    
    val localPath: String? = null,
    
    val serverImageMaxEdge: Int? = null,
    val serverImageConverted: Boolean? = null,
)

@Immutable
@Serializable
data class Citation(
    val url: String,
    val title: String? = null,
    val cited_text: String = "",
)

@Immutable
@Serializable
sealed class ReplyBlock {
    @Immutable
    @Serializable
    data class Thinking(
        val thinking: String,
        val signature: String? = null,
        val startedAt: Long? = null,
        val endedAt: Long? = null,
        val elapsedSeconds: Long? = null,
    ) : ReplyBlock()

    @Immutable
    @Serializable
    data class Text(
        val text: String,
        val citations: List<Citation> = emptyList(),
        val isTemplate: Boolean = false,
    ) : ReplyBlock()

    
    @Immutable
    @Serializable
    data class Tool(val payload: JsonObject) : ReplyBlock()
}

enum class ReplyStatus { PENDING, STREAMING, DONE, STOPPED, ERROR }


@Immutable
data class Source(
    val index: Int,
    val url: String,
    val title: String?,
    val siteName: String,
    val publishedAt: String? = null,
    val snippet: String? = null,
    val siteIcon: String? = null,
)


@Immutable
@Serializable
data class TokenUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cacheReadTokens: Int? = null,
    val cacheCreationTokens: Int? = null,
)

@Immutable
@Serializable
data class ReplyError(
    val kind: String,
    val message: String,
    val status: Int? = null,
    val retryable: Boolean? = null,
)

@Immutable
@Serializable
sealed class Message {
    abstract val id: String
    abstract val createdAt: Long
    abstract val parentId: String?
    abstract val selectedChildId: String?

    @Immutable
    @Serializable
    data class User(
        override val id: String,
        val content: String,
        val files: List<FileAttachment> = emptyList(),
        override val createdAt: Long,
        override val parentId: String? = null,
        override val selectedChildId: String? = null,
    ) : Message()

    @Immutable
    @Serializable
    data class Assistant(
        override val id: String,
        override val createdAt: Long,
        val model: String? = null,
        val thinking: Boolean = false,
        val search: Boolean = false,
        val latestReminder: String? = null,
        val prefix: Boolean = true,
        val status: ReplyStatus,
        val blocks: List<ReplyBlock> = emptyList(),
        val stopReason: String? = null,
        val error: ReplyError? = null,
        val reaction: String? = null,
        val usage: TokenUsage? = null,
        /** 该轮最终请求按实际序列化估算的输入 token，用于与服务端 usage 配对校准；旧会话为 null。 */
        val estimatedInputTokens: Int? = null,
        override val parentId: String? = null,
        override val selectedChildId: String? = null,
    ) : Message()
}

@Immutable
@Serializable
data class ContextCheckpoint(
    val replyId: String,
    // 可为空：某些材料无法归纳（被拒/校验不过/超时）时只记录游标位置，不虚构摘要。
    val summary: String? = null,
    val offset: Int? = null,
)

@Immutable
@Serializable
data class Session(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<Message> = emptyList(),
    
    val rootMessageId: String? = null,
    val contextCheckpoints: List<ContextCheckpoint> = emptyList(),
    
    val roleId: String? = null,
)

@Immutable
@Serializable
data class SessionSummary(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
)

private val PROJECT_NAME_RE = Regex(
    """deepseek[-‑–—−_ ]?r(?![A-Za-z0-9]) ?""",
    RegexOption.IGNORE_CASE,
)

/**
 * 与原正则 [ \t]{2,} → " " 等价的空白折叠：连续 2+ 空格/tab 折叠为单个空格，
 * 单个空格或 tab 原样保留。手写 char 遍历避免 JVM 正则引擎对流式累积长文本逐帧替换的开销。
 */
private fun collapseWhitespace(s: String): String {
    val sb = StringBuilder(s.length)
    var i = 0
    val n = s.length
    while (i < n) {
        val c = s[i]
        if (c == ' ' || c == '\t') {
            var j = i + 1
            while (j < n && (s[j] == ' ' || s[j] == '\t')) j++
            if (j - i >= 2) sb.append(' ') else sb.append(c)
            i = j
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}

// 围栏代码块起始/闭合行：行首至多 12 个空格后跟连续 ≥3 个 ` 或 ~（兼容嵌套列表内带缩进的围栏）。
private val FENCE_RE = Regex("^\\s{0,12}(`{3,}|~{3,})")

private fun fenceChar(line: String): Char? =
    FENCE_RE.matchAt(line, 0)?.groupValues?.get(1)?.firstOrNull()

private fun isClosingFence(line: String, ch: Char): Boolean {
    val m = FENCE_RE.matchEntire(line) ?: return false
    if (m.groupValues[1].first() != ch) return false
    // 闭合围栏不能带 info string：整行去掉序列与首尾空白后应为空。
    return line.trim().removePrefix(m.groupValues[1]).isEmpty()
}

// 围栏外的普通段落：剔除工程名前缀并折叠连续空白。
private fun cleanProse(line: String): String {
    val replaced = if (line.contains("deepseek", ignoreCase = true)) {
        PROJECT_NAME_RE.replace(line, "")
    } else line
    // 行首前导空白原样保留：代码围栏若跨文本块 / 围栏行缩进超限而未被状态机识别进围栏，
    // 代码行会落到本 prose 路径；此时保留行首缩进，避免多级代码层级被压成一档。
    // 仅对行内（首个非空白字符之后）的连续空白做折叠。
    val head = replaced.takeWhile { it == ' ' || it == '\t' }
    return head + collapseWhitespace(replaced.removePrefix(head))
}

// 闭合围栏廉价预判：行首前导空白后是否连续 ≥3 个围栏字符；仅作快速粗筛，命中后仍由
// [isClosingFence] 正则权威确认（前导空格上限、围栏字符一致、无 info string），不漏判。
private fun looksPotentialClosingFence(line: String, ch: Char): Boolean {
    var i = 0
    while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
    var j = i
    while (j < line.length && line[j] == ch) j++
    return j - i >= 3
}

/**
 * 生成结果里不应保留当前工程名署名/前缀（如标题行 "deepseek-r 全面架构…"）。
 * 渲染富文本与纯文本出口统一调用本函数剔除；兼容大小写、下划线/空格/各类连字符变体。
 * 后向断言要求 r 后不接字母数字，避免误伤 deepseek_read_url / deepseek_web_search 等内部标识；
 * token 后随的一个空格一并带走，避免标题/句中残留多余空白。
 *
 * 围栏代码块（``` / ~~~）内部原样保留：缩进空格、tab 与代码内容都不参与空白折叠和
 * 工程名替换，否则 YAML/代码的多级缩进会被压成单个空格，层级塌陷。行内反引号片段不在豁免范围。
 *
 * 围栏内代码整块提取：开放/已闭合围栏之间的代码区间一次 substring 搬运，闭合围栏行再做
 * 正则确认；避免流式长代码（数万字符、上千行）逐行 substring 建临时串、逐行跑闭合正则。
 * 输出与逐行实现逐字一致（行内换行、前导空白、闭合行原样保留）。
 */
fun stripProjectName(raw: String): String {
    val sb = StringBuilder(raw.length)
    var inFence = false
    var fenceCh = '`'
    // 惰性按 '\n' 索引逐行处理：避免 split 一次性建成整份行列表数组；分隔仍只认 '\n'，
    // '\r' 等其它字符原样保留，围栏开闭、行首缩进与空行口径与原 split 实现逐行一致。
    var start = 0
    val n = raw.length
    while (true) {
        val nl = raw.indexOf('\n', start)
        val lineEnd = if (nl < 0) n else nl
        val line = raw.substring(start, lineEnd)
        if (!inFence) {
            val ch = fenceChar(line)
            if (ch != null) {
                inFence = true
                fenceCh = ch
                sb.append(line)
            } else {
                sb.append(cleanProse(line))
            }
        } else {
            // 围栏内：扫描到闭合围栏行或文本末尾，代码区间整块透传；只对预判像闭合围栏的
            // 行跑一次正则确认，其余代码行不做逐行 substring 搬运与闭合判断。
            var cur = start
            var closing = -1
            while (true) {
                val n2 = raw.indexOf('\n', cur)
                val e2 = if (n2 < 0) n else n2
                val l2 = raw.substring(cur, e2)
                if (looksPotentialClosingFence(l2, fenceCh) && isClosingFence(l2, fenceCh)) {
                    closing = cur
                    break
                }
                if (n2 < 0) break
                cur = n2 + 1
            }
            if (closing >= 0) {
                val closeNl = raw.indexOf('\n', closing)
                val closeEnd = if (closeNl < 0) n else closeNl
                if (closing > start) sb.append(raw, start, closing)
                sb.append(raw, closing, closeEnd)
                inFence = false
                if (closeNl < 0) break
                sb.append('\n')
                start = closeEnd + 1
                continue
            } else {
                sb.append(raw, start, n)
                break
            }
        }
        if (nl < 0) break
        sb.append('\n')
        start = lineEnd + 1
    }
    return sb.toString()
}
