package io.github.tmxia.deepseekr.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.size
import io.github.tmxia.deepseekr.ui.excludeFromDrawerGesture
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.tmxia.deepseekr.theme.Strings
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.theme.DsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableBody
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.CustomNode
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as CText
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser






private val parser: Parser by lazy {
    Parser.builder()
        .extensions(
            listOf(
                TablesExtension.create(),
                StrikethroughExtension.create(),
                AutolinkExtension.create(),
            )
        )
        .build()
}


internal fun prewarmMarkdownParser() {
    parser.parse("**a** `b` ~~c~~")
    CODE_TOKEN_RE.find("val x = 1")
}

private val mathBlock = Regex("\\$\\$([\\s\\S]+?)\\$\\$")






private val CITE_RE = Regex("\\[citation:(\\d+)\\]")

/**
 * commonmark 按 CommonMark flanking 规则，会把紧贴标点开头/结尾的加粗（`**75%**`、`**-0.8**`、`**(备注)**`）
 * 判为不可闭合，整段降为普通 Text；此处在文本层对漏网的成对 `**...**` 二次容错闭合并标 SemiBold，
 * 避免字面星号裸露。已被 AST 识别为 StrongEmphasis 的节点不会进入此路径。
 */
internal val FALLBACK_BOLD_EMPHASIS_RE = Regex("""\*\*([^\s*][^*]*?[^\s*]|[^\s*])\*\*""")

/**
 * 漏网的单星斜体 `*...*` 容错闭合；按现有 Emphasis 口径直立渲染、去星号，不叠斜体。
 * 后顾/前瞻排除 `**` 两半；两端非空白非星号，避免误伤两侧带空格的乘号 `a * b`。
 */
internal val FALLBACK_ITALIC_EMPHASIS_RE = Regex("""(?<!\*)\*([^\s*][^*]*?[^\s*]|[^\s*])\*(?!\*)""")

// 尾部残骸剥除判定：手写字符扫描，避免在主线程长文本上反复跑正则与 while 全扫。
// Android ICU 正则对末尾锚定字符类 find 存在 O(n²) 退化路径，流式长正文（后台解析
// 未回填时整段正文都进 rawTail）会在主线程整段卡住。
// 对应旧正则 [a-z0-9:\[\]]+$：末尾连续的小写字母 / 数字 / 冒号 / 方括号残骸字符。
private fun isTailSuffixChar(c: Char): Boolean =
    c in 'a'..'z' || c in '0'..'9' || c == ':' || c == '[' || c == ']'

/** 末尾残骸 run 是否命中引用骨架：含方括号 / `:"` / `:数字` / 子串 citation。 */
private fun tailRunHasDebris(run: String): Boolean {
    var i = 0
    while (i < run.length) {
        val c = run[i]
        if (c == '[' || c == ']') return true
        if (c == ':') {
            val next = i + 1
            if (next < run.length && (run[next].isDigit() || run[next] == '"')) return true
        }
        i++
    }
    return run.contains("citation")
}
private val DIGITS_RE = Regex("""\d+""")

// 流式复用旧 AST 时，未覆盖的新增尾部走纯文本兜底；这一段常是被截断在半截的
// citation 标记链（如 itation:70][citation:31]）。兜底文本不经过 inlineText 的角标
// 替换，直接渲染会裸出 [citation:] 骨架。这里剥除完整标记与尾部残骸，保留其余正文。
internal fun stripCitationMarkup(raw: String): String {
    var s = CITE_RE.replace(raw, "")
    var end = s.length
    while (end > 0) {
        var j = end
        while (j > 0 && isTailSuffixChar(s[j - 1])) j--
        if (j == end) break // 末尾字符不属于残骸字符类，无尾部残骸可剥
        if (!tailRunHasDebris(s.substring(j, end))) break
        end = j
    }
    return if (end == s.length) s else s.substring(0, end)
}



private val dsLineStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)
private val cssLeading = androidx.compose.ui.text.TextStyle(lineHeightStyle = dsLineStyle)
// 代码块行距对齐官方反编译：Alignment.Top + Trim.FirstLineTop（紧凑、首行顶部裁齐）
private val codeLineStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Top,
    trim = LineHeightStyle.Trim.FirstLineTop,
)
private val codeLeading = androidx.compose.ui.text.TextStyle(lineHeightStyle = codeLineStyle)

private val CITE_BADGE_SHAPE = androidx.compose.foundation.shape.RoundedCornerShape(
    topStart = 6.dp, topEnd = 6.dp, bottomEnd = 6.dp, bottomStart = 0.dp)
private val URI_SCHEME_RE = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
private val ORDERED_LIST_PREFIX_RE = Regex("^\\d+[.)]\\s.*")

// 模型在表格/行内文本里用 <br>、<br/>、<br /> 表示换行；commonmark 按裸 HTML 保留，
// 若不转换行会在单元格内原样露出标签。代码块 literal 不走 inlineText，不受此处理影响。
private val BR_TAG_RE = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
internal fun breakBrTags(raw: String): String = BR_TAG_RE.replace(raw, "\n")

// 行内 HTML 标签（含可选属性，如 <br class=x>）；HtmlInline 节点由 commonmark 拆出，
// 包裹文本落在相邻文本节点，标签本身不携带可见内容。
private val BR_INLINE_RE = Regex("""<br(\s[^>]*)?/?>""", RegexOption.IGNORE_CASE)
private val INLINE_TAG_RE = Regex("""<[^>]*>""")

/**
 * 行内 HTML 节点文本口径：<br> 系列转换行；其余行内标签（span/b/i/div/p 等开闭标签）剥离。
 * 与复制链路 LatexCopyFormat 一致——标签不进可见文本；原样 append 会让 </span> 之类裸露成正文。
 */
internal fun inlineHtmlToText(raw: String): String {
    val withBr = BR_INLINE_RE.replace(raw, "\n")
    return INLINE_TAG_RE.replace(withBr, "")
}



@Composable
private fun citeContent(c: io.github.tmxia.deepseekr.theme.DsColors): Map<String, InlineTextContent> {
    val sources = LocalSources.current
    if (sources.isEmpty()) return emptyMap()
    val open = LocalOpenSources.current
    return remember(sources, c.dark, open) {
        val map = HashMap<String, InlineTextContent>(sources.size)
        for (s in sources) {
            val src = s
            map["cite_" + s.index] = InlineTextContent(
                Placeholder(
                    width = 18.sp,
                    height = 14.sp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextTop,
                ),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(width = 14.dp, height = 14.dp)
                            .clip(CITE_BADGE_SHAPE)
                            .background(c.markdownPlaceholder)
                            .border(0.5.dp, c.borderL1, CITE_BADGE_SHAPE)
                            .clickable { open(listOf(src)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(src.index.toString(), fontSize = 9.sp, lineHeight = 14.sp,
                            modifier = Modifier.semantics { contentDescription = Strings.get("citationLabel", "count" to src.index) },
                            fontWeight = FontWeight.Medium, fontFamily = DsTheme.monoFamily,
                            color = c.labelTertiary)
                    }
                }
            }
        }
        map
    }
}

@Immutable
internal data class ParsedMarkdownChunk(
    val source: String,
    val tokens: MathTokens,
    val blocks: List<Node>,
)

/**
 * 链接打开动作的稳定封装：平台 [androidx.compose.ui.platform.UriHandler] 接口未标 @Stable，
 * 直接作 Composable 入参会阻断块级 skip。这里不实现该接口、作为独立 @Immutable data class
 * 承载 base 处理器 / 上下文 / 明暗态（组合期一次性捕获、只读复用），openUri 逻辑与原匿名
 * 实现逐行一致，调用点 `uriHandler.openUri(...)` 不变。
 */
@Immutable
internal data class LinkLauncher(
    private val base: androidx.compose.ui.platform.UriHandler,
    private val context: android.content.Context,
    private val dark: Boolean,
) {
    fun openUri(uri: String) {
        val sanitized = if (uri.matches(URI_SCHEME_RE)) uri else "https://$uri"
        if (io.github.tmxia.deepseekr.SourceBrowserActivity.webUri(sanitized) != null) {
            io.github.tmxia.deepseekr.SourceBrowserActivity.open(context, sanitized, dark)
        } else {
            try { base.openUri(uri) } catch (_: Exception) {}
        }
    }
}



private const val MARKDOWN_CACHE_MAX_CHARS = 256 * 1024
// 真特长代码阈值：主动轮仅「流式生成中」且超过此行数才默认折叠。
private const val LONG_CODE_FOLD_LINES = 100
// 默认折叠门槛：行数 ≤ 该值的代码块不主动折叠，主动轮、历史轮口径一致；超过门槛才按
// 轮次/状态判定默认态。短代码仍可由用户手动折叠（折叠控件阈值另计 >5 行）。
private const val CODE_DEFAULT_FOLD_MIN_LINES = 20
// 代码高亮移出主线程的字符阈值：超过该长度（展开态全量代码）才把正则扫描与
// SpanStyle 组装放到后台协程，未就绪先用纯文本等宽兜底；小段维持同步计算，避免回填闪烁。
private const val HIGHLIGHT_ASYNC_MIN_CHARS = 4000
// 内嵌展开态代码块懒承载：超过该行数的代码在限高容器内用懒列表按行渲染，离屏行不
// measure/draw；行数不超过可视行数的短代码仍走单个 Text，避免懒列表组件开销。
private const val CODE_INLINE_VISIBLE_LINES = 50
// 静态历史消息 commonmark 解析移出主线程的字符阈值：仅极端超长残留（十万字符级）才后台
// 解析，未就绪先纯文本兜底；常规长消息维持同步解析，避免首帧纯文本→结构化回填闪烁。
private const val MARKDOWN_ASYNC_MIN_CHARS = 100_000
// 全屏代码按 16 行一组聚合（对齐官方 CodeBlockText chunk 口径）：每组代码侧一个多行 Text、
// 行号列同组多行 Text，Paragraph/组合节点数量级从逐行全量常驻降到 chunk 级；字号/行高/
// 横滚/空行占位口径与逐行渲染一致，输出逐像素不变。
private const val CODE_FULLSCREEN_CHUNK = 16

// 解析防爆兜底（对齐官方 markdown_top_level_node_limit 默认 2500）：解析后遍历全树计数，
// 节点总数或嵌套深度超阈值时，放弃块级 AST、整段降级为纯文本段落，避免极端嵌套 / 巨型
// 输入拖垮布局或递归爆栈。正常消息节点数远低于阈值，渲染逐像素不变。
internal const val MARKDOWN_NODE_LIMIT = 2500
internal const val MARKDOWN_DEPTH_LIMIT = 64

/** 节点数 / 深度是否越过防爆阈值，需要降级纯文本。纯函数，便于单测固化边界矩阵。 */
internal fun markdownNeedsFallback(nodeCount: Int, depth: Int): Boolean =
    nodeCount > MARKDOWN_NODE_LIMIT || depth > MARKDOWN_DEPTH_LIMIT

/**
 * 代码块默认折叠口径（与具体语言、高亮引擎无关，只按轮次 / 状态 / 行数判定）：
 * - 行数 ≤ [CODE_DEFAULT_FOLD_MIN_LINES]：短代码一律不主动折叠，主动轮、历史轮一致。
 * - 主动轮 [fresh]：超过门槛后，仅「流式生成中 [streaming] 且超过超长阈值」才默认折叠；
 *   已结束的回复、或未达超长阈值的主动轮代码一律展开，不被强制收起。
 * - 历史轮：超过门槛后维持既有默认折叠减负口径。
 * 抽成纯函数便于在 JVM 单测里固化判定矩阵，避免各渲染入口各写一份条件造成回退。
 */
internal fun defaultCodeBlockCollapsed(
    fresh: Boolean,
    streaming: Boolean,
    lineCount: Int,
): Boolean {
    if (lineCount <= CODE_DEFAULT_FOLD_MIN_LINES) return false
    return if (fresh) streaming && lineCount > LONG_CODE_FOLD_LINES else true
}
private val markdownChunkCache = object : android.util.LruCache<String, ParsedMarkdownChunk>(MARKDOWN_CACHE_MAX_CHARS) {
    override fun sizeOf(key: String, value: ParsedMarkdownChunk): Int =
        value.source.length.coerceAtLeast(1)
}



@Volatile
private var lastChunk: Pair<String, ParsedMarkdownChunk>? = null


private fun prefixIsClosed(text: String): Boolean {
    var fenceCount = 0
    for (line in text.lineSequence()) {
        val t = line.trimStart()
        if (t.startsWith("```") || t.startsWith("~~~")) {
            fenceCount++
            continue
        }
        if (t.count { it == '`' } % 2 != 0) return false
    }
    return fenceCount % 2 == 0
}

// 文本末尾是否仍处于未闭合的代码围栏内。流式中这段残留属于正在生长的代码，
// 已由代码块折叠 / 占位遮蔽，不应再当作普通段落裸露在代码卡片下方。
internal fun trailingFenceOpen(text: String): Boolean {
    var openFence: Char? = null
    for (line in text.lineSequence()) {
        val t = line.trimStart()
        val ch = when {
            t.startsWith("```") -> '`'
            t.startsWith("~~~") -> '~'
            else -> null
        }
        if (ch != null) openFence = if (openFence == null) ch else null
    }
    return openFence != null
}

// 流式复用上一版 AST 前，检查本次新增尾部是否接续出了新的 markdown 结构
// （表格行 / 标题 / 代码围栏 / 分隔线 / 列表前缀）。若出现，上一版的开放段落
// 即将被升级成表格、代码块等结构，复用上一版 AST 会让这些结构在流式期间无法
// 成形，退化成裸露的 | 竖线或符号；此时必须放弃复用、对当前文本重新解析。
internal fun addedHasNewMarkup(prevText: String, rawChunk: String): Boolean {
    val added = if (rawChunk.length > prevText.length) rawChunk.substring(prevText.length) else rawChunk
    for (raw in added.lineSequence()) {
        val t = raw.trimStart()
        if (t.isEmpty()) continue
        if (t.startsWith("|") || t.startsWith("#") ||
            t.startsWith("```") || t.startsWith("~~~") ||
            t == "---" || t == "***" || t == "___" ||
            ORDERED_LIST_PREFIX_RE.matches(t) ||
            t.startsWith("- ") || t.startsWith("* ")
        ) return true
    }
    return false
}

// 流式期对整片就是一道未闭合围栏代码块的尾片，跳过 commonmark 解析，直接构造
// 轻量代码块节点。代码块内部本就不解析 markdown，节点只需保留原文与语言；围栏一旦
// 闭合、出现第二道围栏（嵌套），或首行不是围栏，返回 null 回退完整解析。
internal fun tryBuildOpenFenceChunk(raw: String): ParsedMarkdownChunk? {
    if (raw.isEmpty()) return null
    val nl = raw.indexOf('\n')
    val first = if (nl < 0) raw else raw.substring(0, nl)
    val firstTrim = first.trimStart()
    val fenceChar = when {
        firstTrim.startsWith("```") -> '`'
        firstTrim.startsWith("~~~") -> '~'
        else -> return null
    }
    val fenceMarkLen = firstTrim.takeWhile { it == fenceChar }.length
    var fenceLines = 0
    for (line in raw.lineSequence()) {
        val t = line.trimStart()
        if (t.startsWith("```") || t.startsWith("~~~")) fenceLines++
    }
    // 仅整片只有这一道开启围栏（未闭合、无嵌套）才介入；其余情况走完整 parse。
    if (fenceLines != 1) return null
    val info = firstTrim.substring(fenceMarkLen).trim()
    // 代码体即首行围栏之后的剩余原文：一次 substring 直取，免 split('\n') 建行数组再
    // joinToString 两遍搬运整片代码（开放围栏每帧几万行，属冗余分配）。行集与原
    // split/join 逐字等价，末尾换行同样保留。
    val literal = if (nl < 0) "" else raw.substring(nl + 1)
    val block = FencedCodeBlock().apply {
        setFenceCharacter(fenceChar.toString())
        setOpeningFenceLength(fenceMarkLen)
        setInfo(info)
        setLiteral(literal)
    }
    return ParsedMarkdownChunk(raw, MathTokens.Empty, listOf(block))
}

/**
 * 迭代遍历整棵 AST，返回 (节点总数, 最大嵌套深度)。用栈而非递归，避免本身就是
 * 深层嵌套的极端输入在计数阶段触发栈溢出。
 */
internal fun countMarkdownNodes(root: Node): Pair<Int, Int> {
    var total = 0
    var maxDepth = 0
    val stack = ArrayDeque<Pair<Node, Int>>()
    var child = root.firstChild
    while (child != null) {
        stack.add(child to 1)
        child = child.next
    }
    while (stack.isNotEmpty()) {
        val (node, depth) = stack.removeFirst()
        total++
        if (depth > maxDepth) maxDepth = depth
        var c = node.firstChild
        while (c != null) {
            stack.add(c to depth + 1)
            c = c.next
        }
    }
    return total to maxDepth
}

/**
 * 防爆降级：不解析块级结构，整段作为单个纯文本段落返回；保留原文与换行，内容不丢。
 * 仅在节点数 / 深度超阈值的极端输入上使用，正常消息不走此路径。
 */
internal fun plainTextFallbackChunk(
    raw: String,
    tokens: MathTokens,
): ParsedMarkdownChunk {
    val para = Paragraph()
    para.appendChild(CText(raw))
    return ParsedMarkdownChunk(raw, tokens, listOf(para))
}

private fun getParsedMarkdownChunk(rawChunk: String, streaming: Boolean): ParsedMarkdownChunk {
    synchronized(markdownChunkCache) {
        markdownChunkCache.get(rawChunk)?.let {
            return it
        }
    }



    if (streaming) {
        lastChunk?.let { (prevText, prevParsed) ->
            if (prevText.length >= 64 &&
                rawChunk.length > prevText.length &&
                rawChunk.startsWith(prevText) &&
                prefixIsClosed(prevText) &&
                !addedHasNewMarkup(prevText, rawChunk)
            ) {
                return prevParsed
            }
        }
        // 开放围栏尾片：跳过 commonmark，轻量构造代码块节点。每帧原文都在变长，
        // 不入 LRU，按原文重建即可；围栏闭合后下一帧 fenceLines!=1 自动回退完整 parse。
        tryBuildOpenFenceChunk(rawChunk)?.let {
            return it
        }
    }
    val prep = preprocessMarkdownMath(rawChunk)
    val doc = parser.parse(prep.markdown)
    val blocks = ArrayList<Node>()
    var cur = doc.firstChild
    while (cur != null) {
        blocks.add(cur)
        cur = cur.next
    }
    val (nodeCount, depth) = countMarkdownNodes(doc)
    val parsed = if (markdownNeedsFallback(nodeCount, depth)) {
        plainTextFallbackChunk(rawChunk, prep.tokens)
    } else {
        ParsedMarkdownChunk(rawChunk, prep.tokens, blocks)
    }
    return parsed.also { p ->
        synchronized(markdownChunkCache) {
            markdownChunkCache.put(rawChunk, p)
        }
        lastChunk = rawChunk to p
    }
}

private fun isUnsafeContinuationStart(line: String): Boolean {
    if (line.isEmpty()) return true
    val first = line[0]
    if (first == ' ' || first == '\t' || first == '>' || first == '|' || first == '=' || first == '-') return true
    if ((first == '*' || first == '+') && line.length > 1 && line[1] == ' ') return true
    if (first.isDigit() && ORDERED_LIST_PREFIX_RE.matches(line)) return true
    return false
}






internal fun splitMarkdownChunks(input: String): List<String> {
    if (input.length < 400) return listOf(input)
    // 含引用式链接定义 [id]: url 时，不在闭合正文内部做段落硬切，避免引用定义被切断；
    // 开放围栏/公式尾片仍按边界独立成片（围栏边界不会切到引用定义），代码内容里的
    // ]: 片段也不再误伤整片回落。
    val hasRefDef = input.contains("]:")
    val chunks = ArrayList<String>()
    var chunkStart = 0
    var i = 0
    var inFenceChar = '\u0000'
    var inFenceLen = 0
    var inMath = false
    var lastNonBlankLine = ""
    // 末段未闭合围栏/数学块的起始下标：流式期已闭合前缀单独成片走缓存复用，
    // 开放尾部（正在生长的代码/公式）独立成末片，避免每帧对整段全文重解析。
    var openStart = -1
    while (i < input.length) {
        val nl = input.indexOf('\n', i)
        val lineEnd = if (nl < 0) input.length else nl
        val line = input.substring(i, lineEnd)
        val trimmed = line.trimStart()
        if (inFenceLen > 0) {
            var count = 0
            while (count < trimmed.length && trimmed[count] == inFenceChar) count++
            if (count >= inFenceLen && trimmed.substring(count).isBlank()) {
                inFenceLen = 0
                openStart = -1
            }
            lastNonBlankLine = trimmed
            i = if (nl < 0) input.length else nl + 1
            continue
        }
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val ch = trimmed[0]
            var count = 0
            while (count < trimmed.length && trimmed[count] == ch) count++
            inFenceChar = ch
            inFenceLen = count
            if (openStart < 0) openStart = i
            lastNonBlankLine = trimmed
            i = if (nl < 0) input.length else nl + 1
            continue
        }
        if (trimmed.startsWith("$$")) {
            val rest = trimmed.substring(2)
            if (!rest.contains("$$")) {
                if (!inMath) openStart = i else openStart = -1
                inMath = !inMath
            }
        }
        if (line.isBlank() && !inMath && nl >= 0 && !hasRefDef) {
            val nextStart = nl + 1
            if (nextStart < input.length && nextStart - chunkStart >= 280) {
                val nextNl = input.indexOf('\n', nextStart).let { if (it < 0) input.length else it }
                val nextLine = input.substring(nextStart, nextNl)
                if (!nextLine.isBlank() && !isUnsafeContinuationStart(lastNonBlankLine) && !isUnsafeContinuationStart(nextLine)) {
                    chunks.add(input.substring(chunkStart, nextStart))
                    chunkStart = nextStart
                }
            }
        } else if (line.isNotBlank()) {
            lastNonBlankLine = trimmed
        }
        i = if (nl < 0) input.length else nl + 1
    }
    if (chunkStart < input.length) {
        if ((inFenceLen > 0 || inMath) && openStart > chunkStart) {
            chunks.add(input.substring(chunkStart, openStart))
            chunks.add(input.substring(openStart, input.length))
        } else {
            chunks.add(input.substring(chunkStart))
        }
    }
    return if (chunks.isEmpty()) listOf(input) else chunks
}



private fun topMargin(n: Node): Int = when (n) {
    is Heading -> if (n.level <= 3) 32 else 16
    is TableBlock -> 0
    is ThematicBreak -> 32
    else -> 16
}

private fun bottomMargin(n: Node, isLast: Boolean): Int = when (n) {
    is TableBlock -> 0
    is BlockQuote -> 0
    is FencedCodeBlock, is IndentedCodeBlock -> if (isLast) 16 else 11
    is ThematicBreak -> 32
    else -> 16
}


private val LocalListState = compositionLocalOf<LazyListState?> { null }

/** 正文主文字色覆盖：null 时走主题 labelPrimary（消息正文）；非 null 时（如思考块）整体套用该色，代码高亮/链接/行内 code 等次级色不变。 */
private val LocalBodyTextColor = compositionLocalOf<Color?> { null }

/** 正文字号覆盖（sp）：null 走正文默认；非 null（如思考块）段落/标题/单元格/序号统一压到该字号，行高随旧口径 20sp。 */
private val LocalBodyFontSizeSp = compositionLocalOf<Float?> { null }

/** 紧凑块间距：true（如思考块）块间/列表条目间 Spacer 归零，回到纯文本平铺的行距密度。 */
private val LocalBodyCompact = compositionLocalOf<Boolean> { false }

@Composable
private fun bodyTextColor(c: io.github.tmxia.deepseekr.theme.DsColors): Color =
    LocalBodyTextColor.current ?: c.labelPrimary

@Composable
private fun bodyFontSize(default: Float): Float = LocalBodyFontSizeSp.current ?: default

@Composable
private fun bodyLineHeight(default: Float): Float =
    LocalBodyFontSizeSp.current?.let { 20f } ?: default

@Composable
private fun bodyCompact(): Boolean = LocalBodyCompact.current

@Composable
fun MarkdownBody(
    text: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    selectable: Boolean = false,
    fresh: Boolean = false,
    listState: LazyListState? = null,
    anchorPrefix: String,
    static: Boolean = false,
    bodyColor: Color? = null,
    bodyFontSizeSp: Float? = null,
    compactSpacing: Boolean = false,
) {
    val c = DsTheme.colors

    val baseUriHandler = LocalUriHandler.current
    val linkCtx = androidx.compose.ui.platform.LocalContext.current
    val dark = c.dark
    
    
    val uriHandler = remember(baseUriHandler, linkCtx, dark) {
        LinkLauncher(baseUriHandler, linkCtx, dark)
    }
    
    
    
    
    
    
    // 流式消息正文持续增长，需要后台解析完成后再刷新；历史/只读消息文本不再变化，
    // 直接在 remember 内解析一次即可，省去后台二次解析以及解析完成后触发的整树二次重组。
    val parsedChunks = if (streaming) {
        var asyncChunks by remember { mutableStateOf<List<ParsedMarkdownChunk>?>(null) }
        LaunchedEffect(text, streaming) {
            val chunks = withContext(Dispatchers.Default) {
                splitMarkdownChunks(text).map { getParsedMarkdownChunk(it, streaming) }
            }
            asyncChunks = chunks
        }
        // 后台结果未就绪时不回退主线程全量解析：保留上一版 chunks；首帧无旧版时用空占位，
        // 整段文本先由下方 rawTail 残片纯文本兜底，待 Default 线程解析完成后回填结构化块。
        asyncChunks ?: emptyList()
    } else if (text.length >= MARKDOWN_ASYNC_MIN_CHARS) {
        // 极端超长静态消息：解析与切块移出 Default 线程，未就绪走下方 rawTail 纯文本兜底，
        // 回填后结构化；阈值之上的常规长消息仍走同步解析，避免回填闪烁。
        var asyncChunks by remember(text) { mutableStateOf<List<ParsedMarkdownChunk>?>(null) }
        LaunchedEffect(text) {
            val chunks = withContext(Dispatchers.Default) {
                splitMarkdownChunks(text).map { getParsedMarkdownChunk(it, false) }
            }
            asyncChunks = chunks
        }
        asyncChunks ?: emptyList()
    } else {
        remember(text) {
            splitMarkdownChunks(text).map { getParsedMarkdownChunk(it, false) }
        }
    }
    
    
    
    
    
    
    
    
    
    // heldText 仅用于取切点长度：累加各块长度即可，避免每重组把整段正文拼回成字符串。
    val heldLen = parsedChunks.sumOf { it.source.length }
    val rawTail = if (text.length > heldLen) text.substring(heldLen) else ""
    // 尾部残骸清洗按文本缓存：流式逐帧重组时不重复跑线性扫描。
    val cleanedTail = remember(text, rawTail) {
        if (streaming && trailingFenceOpen(text)) "" else stripCitationMarkup(rawTail)
    }

    val content: @Composable () -> Unit = {
        IntrinsicHeightGuard {
        Column(
            Modifier.then(modifier),
        ) {
            parsedChunks.forEachIndexed { chunkIdx, chunk ->
                if (chunkIdx > 0) {
                    val prevLast = parsedChunks[chunkIdx - 1].blocks.lastOrNull()
                    val nextFirst = chunk.blocks.firstOrNull()
                    if (prevLast != null && nextFirst != null) {
                        val gap = if (bodyCompact()) 0 else maxOf(bottomMargin(prevLast, false), topMargin(nextFirst))
                        Spacer(Modifier.height(gap.dp))
                    }
                }
                val tailStreaming = streaming && chunkIdx == parsedChunks.lastIndex
                key(chunkIdx, chunk.source) {
                    RenderMarkdownChunk(chunk, c, uriHandler, tailStreaming, fresh, static, chunkIdx)
                }
            }
            if (cleanedTail.isNotEmpty()) {
                ParagraphText(androidx.compose.ui.text.AnnotatedString(cleanedTail), c)
            }
        }
        }
    }
    // 只读静态预览没有代码块展开/收起的视口还原需求，不建折叠作用域。
    val foldScope = if (static) null else remember(anchorPrefix) { FoldScope(anchorPrefix) }
    CompositionLocalProvider(
        LocalListState provides listState,
        LocalFoldScope provides foldScope,
        LocalBodyTextColor provides bodyColor,
        LocalBodyFontSizeSp provides bodyFontSizeSp,
        LocalBodyCompact provides compactSpacing,
    ) {
        if (selectable) {
            SelectionContainer { content() }
        } else {
            content()
        }
    }
}

@Composable
private fun RenderMarkdownChunk(
    chunk: ParsedMarkdownChunk,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    streaming: Boolean,
    fresh: Boolean,
    static: Boolean,
    chunkIdx: Int = 0,
) {
    val blocks = chunk.blocks
    for (idx in blocks.indices) {
        val node = blocks[idx]
        if (idx > 0) {
            val gap = if (bodyCompact()) 0 else maxOf(bottomMargin(blocks[idx - 1], false), topMargin(node))
            Spacer(Modifier.height(gap.dp))
        }
        RenderBlock(node, c, uriHandler, streaming, chunk.tokens, fresh,
            blockPath = "c$chunkIdx.b$idx", static = static)
    }
}

@Composable
private fun RenderBlock(
    node: Node,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    streaming: Boolean = false,
    mathTokens: MathTokens = MathTokens.Empty,
    fresh: Boolean = false,
    blockPath: String = "",
    static: Boolean = false,
) {
    val monoFamily = DsTheme.monoFamily
    // 行内 code 跟随正文覆写：思考等 bodyColor/bodyFontSize 被覆盖的路径下，code 用同款正文灰与字号；
    // 普通正文路径保留 labelTertiary / 14sp 既有口径不变。与有序列表序号的条件取色同模式。
    val codeColor = if (LocalBodyTextColor.current != null) bodyTextColor(c) else c.labelTertiary
    val codeSizeSp = if (LocalBodyFontSizeSp.current != null) bodyFontSize(14f) else 14f
    when (node) {
        is Paragraph -> {
            val annotated = remember(node, c.dark, uriHandler, codeColor, codeSizeSp) { inlineText(node, c, uriHandler, codeColor, codeSizeSp) }
            RenderParagraph(annotated, c, streaming, mathTokens, monoFamily)
        }
        is Heading -> {
            val (size, lh) = when (node.level) {
                1 -> 18.sp to 28.sp
                2 -> 17.sp to 26.sp
                3 -> 16.sp to 24.sp
                else -> 15.sp to 23.sp
            }
            val hSize = bodyFontSize(size.value).sp
            val hLh = bodyLineHeight(lh.value).sp
            val hAnnotated = remember(node, c.dark, uriHandler, codeColor, codeSizeSp) { inlineText(node, c, uriHandler, codeColor, codeSizeSp) }
            val (hStr, hInline) = rememberInlineMathPrepared(
                hAnnotated, c, mathTokens, fontSizeSp = hSize.value, mono = monoFamily,
            )
            Text(hStr, fontSize = hSize,
                lineHeight = hLh, fontWeight = FontWeight.SemiBold,
                style = cssLeading, color = bodyTextColor(c),
                inlineContent = citeContent(c) + hInline)
        }
        is FencedCodeBlock, is IndentedCodeBlock -> {
            val literal = when (node) {
                is FencedCodeBlock -> node.literal ?: ""
                else -> (node as IndentedCodeBlock).literal ?: ""
            }
            val lang = (node as? FencedCodeBlock)?.info ?: ""
            val langNorm = lang.trim().lowercase()
            if (langNorm == "mermaid" || langNorm.startsWith("xychart")) {
                MermaidCodeBlock(literal, streaming, c, lang) { code ->
                    val mScroll = rememberScrollState()
                    val highlighted = remember(code, c.dark) { getHighlighted(code, c) }
                    Text(
                        highlighted,
                        fontFamily = DsTheme.monoFamily, fontSize = 11.sp, lineHeight = 17.sp,
                        style = codeLeading,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (mScroll.maxValue > 0) Modifier.excludeFromDrawerGesture() else Modifier)
                            .horizontalScroll(mScroll),
                    )
                }
            } else {
            val fullscreenHost = LocalFullscreenHost.current
            IntrinsicHeightGuard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
                    .background(c.markdownCodeBlock, androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
            ) {
                val trimmedCode = remember(literal) { literal.trimEnd('\n') }

                // 行数按换行符计数即可，避免折叠态每帧对整段 30KB 代码 split 建数组；
                // 空串与原 split 行为一致计为 1 行。
                val codeLineCount = remember(trimmedCode) {
                    val trimmed = trimmedCode.trim()
                    if (trimmed.isEmpty()) 1 else trimmed.count { it == '\n' } + 1
                }
                val needsFold = !static && codeLineCount > 5
                // 真特长代码：仅主动轮流式阶段超过此行数的代码才默认折叠；未达阈值的主动轮
                // 代码一律展开，不被强制收起。历史轮维持既有默认折叠减负口径。
                val initialCollapsed = defaultCodeBlockCollapsed(fresh, streaming, codeLineCount)
                // null = 用户尚未手动干预，折叠态直接派生初始口径：随流式状态/行数重算，
                // 主动轮代码在生成过程中超过超长阈值即真正折叠，生成结束再放开；一旦手动
                // 展开/收起，记下覆盖值不再被初始口径刷新。锚点 save/restore 只在手动点击
                // 时触发，自动派生切换不改视口锚点，避免折叠/放开来回滚动抖动。
                var manualCollapsed by remember {
                    mutableStateOf<Boolean?>(null)
                }
                val collapsed = manualCollapsed ?: initialCollapsed
                val blockListState = LocalListState.current
                val foldController = LocalFoldAnchor.current
                val foldScope = LocalFoldScope.current
                val retainReset = LocalRetainHeightReset.current
                // 代码块进入折叠（自动派生收起或手动收起）使条目变矮：清零消息级高度保留
                // 峰值，避免展开旧高被 retain 锁住、下半残留空白，置底落点全是空白致白屏。
                LaunchedEffect(collapsed, needsFold) {
                    if (needsFold && collapsed) retainReset?.invoke()
                }
                // 锚点 key 用渲染树内的稳定路径下标：重组/回收后同一块路径不变，展开记下的锚点
                // 收起时能按同一 key 取回；锚点存储与还原协程由会话级常驻作用域承担。
                val blockKey = foldScope?.let { "${it.prefix}#$blockPath" } ?: "code"
                val toggleFold: () -> Unit = {
                    val wasCollapsed = collapsed
                    val curIdx = blockListState?.firstVisibleItemIndex ?: 0
                    val curOff = blockListState?.firstVisibleItemScrollOffset ?: 0
                    if (wasCollapsed) {
                        foldController?.save(blockKey, curIdx to curOff)
                    } else {
                        foldController?.requestRestore(blockKey)
                    }
                    manualCollapsed = !wasCollapsed
                }

                // static（思考预览）场景对齐官方：不渲染语言标签头部行与分隔线，代码直接贴卡片内边距。
                if (!static) {
                Row(
                    Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(lang.ifEmpty { "text" }, fontFamily = DsTheme.monoFamily,
                        fontSize = 11.sp, lineHeight = 17.sp, letterSpacing = 0.4.sp,
                        color = c.labelTertiary,
                        modifier = Modifier.padding(start = 8.dp))
                    Spacer(Modifier.weight(1f))

                    if (needsFold && !collapsed) {
                        // 头部折叠入口与复制/全屏按钮同款：线性 14dp 图标、34dp 点击区，
                        // 无底衬胶囊；预览区底部的展开胶囊仍走 CodeFoldToggleButton 原样。
                        val foldTint = if (c.dark) c.labelSecondary else Color(0xFF7B7F85)
                        androidx.compose.material3.IconButton(
                            onClick = toggleFold,
                            modifier = Modifier.size(34.dp),
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(
                                    io.github.tmxia.deepseekr.R.drawable.ic_chevron_down_14),
                                null,
                                tint = foldTint,
                                modifier = Modifier.size(14.dp).rotate(180f),
                            )
                        }
                    }

                    if (!static) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val actionTint = if (c.dark) c.labelSecondary else Color(0xFF7B7F85)
                        androidx.compose.material3.IconButton(
                            onClick = {
                                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("code", literal))
                                DsToast.show(Strings.get("copied"))
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_copy),
                                Strings.get("copy"), tint = actionTint, modifier = Modifier.size(14.dp))
                        }
                        androidx.compose.material3.IconButton(
                            onClick = {
                                fullscreenHost?.invoke(
                                    FullscreenContent.Code(literal.trimEnd('\n'), lang),
                                )
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_fullscreen),
                                Strings.get("mermaidFullscreen"), tint = actionTint, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(if (c.dark) c.borderL2 else Color(0xFFEBEBEB)))
                }

                Box(
                    Modifier.fillMaxWidth()
                        .background(c.markdownCodeBlockBanner)
                ) {
                    
                    // 流式中且处于折叠态时，隐藏逐帧生长、跳闪的代码预览，仅留静态占位；
                    // 用户手动展开或生成结束后再出预览。历史折叠态、手动展开不受影响。
                    val hidePreview = streaming && needsFold && collapsed
                    val highlightSource = when {
                        hidePreview -> ""
                        // 预览只需前 5 行：lineSequence 惰性取行，避免折叠态对整段 30KB 代码
                        // 先 lines() 建成整份行列表再截取。
                        needsFold && collapsed -> trimmedCode.lineSequence().take(5)
                            .joinToString("\n") { it.trimEnd('\r') }
                        else -> trimmedCode
                    }


                    // 大段代码（展开态全量）：正则扫描与 SpanStyle 组装移出主线程，后台协程算完
                    // 回填，未就绪先用纯文本等宽兜底；小段维持同步计算，避免回填闪烁。
                    val asyncLarge = highlightSource.length > HIGHLIGHT_ASYNC_MIN_CHARS
                    var asyncHighlighted by remember(highlightSource, c.dark, lang) {
                        mutableStateOf<AnnotatedString?>(null)
                    }
                    val syncHighlighted = remember(highlightSource, c.dark, lang) {
                        if (hidePreview || asyncLarge) null
                        else getHighlighted(highlightSource, c, lang)
                    }
                    LaunchedEffect(highlightSource, c.dark, lang) {
                        if (hidePreview || !asyncLarge) return@LaunchedEffect
                        val h = withContext(Dispatchers.Default) {
                            getHighlighted(highlightSource, c, lang)
                        }
                        asyncHighlighted = h
                    }
                    val highlightedCode: AnnotatedString = when {
                        hidePreview -> AnnotatedString("")
                        syncHighlighted != null -> syncHighlighted
                        asyncHighlighted != null -> asyncHighlighted!!
                        else -> AnnotatedString(highlightSource)
                    }
                    if (hidePreview) {
                        Text(
                            Strings.get("codeGenerating"),
                            fontFamily = DsTheme.monoFamily, fontSize = 11.sp, lineHeight = 17.sp,
                            color = c.labelSecondary,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                        )
                    } else {
                        val useLazyCode = needsFold && !collapsed &&
                            codeLineCount > CODE_INLINE_VISIBLE_LINES
                        if (useLazyCode) {
                            InlineLazyCodeBlock(
                                highlightedCode,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                highlightedCode,
                                fontFamily = DsTheme.monoFamily, fontSize = 11.sp, lineHeight = 17.sp,
                                style = codeLeading,
                                maxLines = if (needsFold && collapsed) 5 else Int.MAX_VALUE,
                                overflow = TextOverflow.Clip,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            )
                        }
                    }
                }
                
                if (needsFold) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CodeFoldToggleButton(
                            arrowDown = collapsed,
                            c = c,
                            onClick = toggleFold,
                        )
                    }
                }
            }
            }
            }
        }
        is BlockQuote -> {
            
            
            
            // 竖条等高背景层：直接在内容层背景 drawBehind 绘制（不参与测量、不构造约束）。
            // 旧实现用独立 matchParentSize Canvas 子项跟随尺寸：Box 需先用普通子项实测高度
            // 构造 fixed Constraints 套该子项，超长条目实测高度冲到 Constraints 位宽上限时
            // 抛 IllegalArgumentException。竖条位于左侧 padding 外，背景绘制即可。
            Box(
                Modifier.fillMaxWidth().drawBehind {
                    val lineW = 2.dp.toPx()
                    val x = lineW / 2f
                    drawLine(
                        color = c.labelCaption,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = lineW,
                    )
                }
            ) {
                Column(Modifier.padding(start = 14.dp)) {
                    IntrinsicHeightGuard {
                        Column {
                            var ch = node.firstChild
                            var sub = 0
                            while (ch != null) { RenderBlock(ch, c, uriHandler, streaming, mathTokens, fresh, blockPath = "$blockPath.q${sub++}", static = static); ch = ch.next }
                        }
                    }
                }
            }
        }
        is BulletList -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                var item = node.firstChild
                var li = 0
                while (item != null) {
                    if (item is ListItem) {
                        Row(Modifier.fillMaxWidth()) {

                            Box(Modifier.width(13.dp).height(24.dp), contentAlignment = Alignment.CenterStart) {
                                Box(Modifier.size(4.4.dp).background(c.labelSecondary, CircleShape))
                            }
                            Column(Modifier.weight(1f)) {
                                var ch = item.firstChild
                                var sub = 0
                                while (ch != null) { RenderBlock(ch, c, uriHandler, streaming, mathTokens, fresh, blockPath = "$blockPath.l${li}.c${sub++}", static = static); ch = ch.next }
                            }
                        }
                        li++
                    }
                    item = item.next
                }
            }
        }
        is OrderedList -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(if (bodyCompact()) 0.dp else 12.dp),
            ) {
                var i = node.startNumber
                var item = node.firstChild
                var li = 0
                while (item != null) {
                    if (item is ListItem) {
                        val seqColor = if (LocalBodyTextColor.current != null) bodyTextColor(c) else c.labelSecondary
                        val seqPadEnd = if (LocalBodyTextColor.current != null) 6.dp else 1.dp
                        Row(Modifier.fillMaxWidth()) {
                            Text("$i.", fontSize = bodyFontSize(15f).sp, lineHeight = bodyLineHeight(24f).sp, color = seqColor,
                                style = cssLeading, modifier = Modifier.widthIn(min = 14.dp).padding(end = seqPadEnd))
                            Column(Modifier.weight(1f)) {
                                var ch = item.firstChild
                                var sub = 0
                                while (ch != null) { RenderBlock(ch, c, uriHandler, streaming, mathTokens, fresh, blockPath = "$blockPath.l${li}.c${sub++}", static = static); ch = ch.next }
                            }
                        }
                        i++
                        li++
                    }
                    item = item.next
                }
            }
        }
        is TableBlock -> RenderTable(node, c, uriHandler, mathTokens, static = static)
        is ThematicBreak -> {
            val hrHairline = with(androidx.compose.ui.platform.LocalDensity.current) { (1f / density).dp }
            Box(Modifier.fillMaxWidth().height(hrHairline).background(if (c.dark) Color(0x2CFFFFFF) else Color(0x2C000000)))
        }
        is HtmlBlock -> {
            val raw = (node.literal ?: "").trim()
            if (raw.isNotEmpty()) {
                val host = LocalFullscreenHost.current
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(c.bgLayer2)
                        .border(1.dp, c.borderL2, shape)
                        .then(if (host != null && !static) Modifier.clickable { host.invoke(FullscreenContent.Html(raw)) } else Modifier)
                        .padding(14.dp),
                ) {
                    Text(
                        Strings.get("htmlPreview"),
                        fontSize = 12.sp, color = c.labelSecondary, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        raw.take(240), fontSize = 13.sp, color = c.labelTertiary,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        else -> {
            var ch = node.firstChild
            var sub = 0
            while (ch != null) { RenderBlock(ch, c, uriHandler, streaming, mathTokens, fresh, blockPath = "$blockPath.q${sub++}", static = static); ch = ch.next }
        }
    }
}

@Composable
private fun RenderParagraph(
    text: AnnotatedString,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    streaming: Boolean,
    mathTokens: MathTokens,
    mono: FontFamily = FontFamily.Monospace,
) {
    // splitMath 内含两段正则全表扫描，纳入 remember：同一文本/数学令牌下重组不再重复扫描。
    val segs = remember(text, mathTokens) { splitMath(text, mathTokens) }
    if (segs.size == 1 && segs[0].second == null) {
        ParagraphText(segs[0].first, c, mathTokens, mono)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for ((str, math) in segs) {
            if (math != null) {
                KaTeXMath(math, streaming, c) { fallbackTex ->
                    val measurer = rememberTextMeasurer(cacheSize = 32)
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val measured = remember(fallbackTex, c.dark, density, mono) {
                        measureInlineLatexFormula(fallbackTex, 18f, c.labelPrimary, measurer, density, mono)
                    }
                    val fbScroll = rememberScrollState()
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(if (fbScroll.maxValue > 0) Modifier.excludeFromDrawerGesture() else Modifier)
                            .horizontalScroll(fbScroll),
                        contentAlignment = Alignment.Center,
                    ) {
                        InlineLatexCanvas(measured)
                    }
                }
            } else if (str.text.isNotBlank() || segs.size == 1) {
                ParagraphText(str, c, mathTokens, mono)
            }
        }
    }
}

@Composable
private fun ParagraphText(
    str: AnnotatedString,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    mathTokens: MathTokens = MathTokens.Empty,
    mono: FontFamily = FontFamily.Monospace,
) {
    val sizeSp = bodyFontSize(15f)
    val lhSp = bodyLineHeight(24f)
    val (styled, mathInlineContent) = rememberInlineMathPrepared(str, c, mathTokens, fontSizeSp = sizeSp, mono = mono)
    val cite = citeContent(c)
    val inlineContent = remember(cite, mathInlineContent) {
        cite + mathInlineContent
    }
    Text(
        styled, fontSize = sizeSp.sp, lineHeight = lhSp.sp, color = bodyTextColor(c),
        fontFamily = DsTheme.fontFamily,
        
        
        
        
        style = cssLeading,
        inlineContent = inlineContent,
    )
}

@Immutable
internal data class ExtractedTableData(
    val headerRows: List<List<TableCell>>,
    val bodyRows: List<List<TableCell>>,
    val columnCount: Int,
)

/** 根层全屏覆盖层承载的内容：代码块或表格。由深层卡片经 [LocalFullscreenHost] 上报，挂在主窗口树内渲染，复用主窗口 EdgeToEdge。 */
internal sealed class FullscreenContent {
    data class Code(val code: String, val lang: String) : FullscreenContent()
    data class Diagram(val raw: String, val lang: String) : FullscreenContent()
    data class Html(val html: String) : FullscreenContent()
    data class Table(
        val data: ExtractedTableData,
        val uriHandler: LinkLauncher,
        val mathTokens: MathTokens,
    ) : FullscreenContent()
}

/** 深层 Composable 上报全屏内容到根层覆盖层的回调；未提供时为 null（静态/预览场景）。 */
internal val LocalFullscreenHost = compositionLocalOf<((FullscreenContent) -> Unit)?> { null }

private fun nodePlainText(node: Node): String {
    val sb = StringBuilder()
    var cur = node.firstChild
    while (cur != null) {
        when (cur) {
            is org.commonmark.node.Text -> sb.append(cur.literal)
            is org.commonmark.node.Code -> sb.append(cur.literal)
            is org.commonmark.node.SoftLineBreak, is org.commonmark.node.HardLineBreak -> sb.append(' ')
            else -> sb.append(nodePlainText(cur))
        }
        cur = cur.next
    }
    return sb.toString().trim()
}

/** 估算单行文本在 13sp 下的 dp 宽度：CJK/全角按全宽，ASCII 按半宽。纯字符估算，不做 intrinsic 测量，规避最窄宽度下的越界崩溃。 */
private fun estimatedTextDp(s: String): Float {
    var w = 0f
    for (ch in s) {
        w += when {
            ch.code >= 0x2E80 -> 13f
            ch.isWhitespace() -> 3.5f
            else -> 7.2f
        }
    }
    return w
}

/** 单元格内最长不可断片段（按空白与括号等分隔符切分，保留数字千分位逗号、小数点、下划线、连字符），作为代码标识符/长词的列宽依据；长段落不按整段量，避免逼出横滑。 */
private fun longestTokenDp(plain: String): Float {
    if (plain.isBlank()) return 0f
    var best = 0f
    var start = 0
    for (i in plain.indices) {
        val ch = plain[i]
        if (ch.isWhitespace() || ch in "():;[]{}<>/") {
            if (i > start) best = maxOf(best, estimatedTextDp(plain.substring(start, i)))
            start = i + 1
        }
    }
    if (start < plain.length) best = maxOf(best, estimatedTextDp(plain.substring(start)))
    return best
}

private fun collectTableData(table: TableBlock): ExtractedTableData {
    val headers = ArrayList<List<TableCell>>()
    val body = ArrayList<List<TableCell>>()
    var section = table.firstChild
    while (section != null) {
        val isHead = section is TableHead
        var row = section.firstChild
        while (row != null) {
            if (row is TableRow) {
                val cells = ArrayList<TableCell>()
                var cell = row.firstChild
                while (cell != null) {
                    if (cell is TableCell) cells.add(cell)
                    cell = cell.next
                }
                if (cells.isNotEmpty()) {
                    if (isHead) headers.add(cells) else body.add(cells)
                }
            }
            row = row.next
        }
        section = section.next
    }
    val allRows = headers + body
    val colCount = allRows.maxOfOrNull { it.size } ?: 0
    return ExtractedTableData(headers, body, colCount)
}

/** 复制为 Markdown 表格：点击复制时才现算，避免流式期每帧对全部单元格跑纯文本拼接。 */
private fun buildTableMarkdown(data: ExtractedTableData): String {
    val mdSb = StringBuilder()
    data.headerRows.forEach { row ->
        mdSb.append("| ").append(row.joinToString(" | ") { nodePlainText(it) }).append(" |\n")
        if (data.columnCount > 0) {
            mdSb.append("| ").append((0 until data.columnCount).joinToString(" | ") { "---" }).append(" |\n")
        }
    }
    data.bodyRows.forEach { row ->
        mdSb.append("| ").append(row.joinToString(" | ") { nodePlainText(it) }).append(" |\n")
    }
    return mdSb.toString().trimEnd()
}

/** 导出 CSV：点击导出时才现算，含逗号/引号/换行的单元格按 RFC4180 转义。 */
private fun buildTableCsv(data: ExtractedTableData): String {
    val csvSb = StringBuilder()
    (data.headerRows + data.bodyRows).forEach { row ->
        csvSb.append(row.joinToString(",") { cell ->
            val raw = nodePlainText(cell)
            if (raw.contains(',') || raw.contains('"') || raw.contains('\n'))
                "\"${raw.replace("\"", "\"\"")}\"" else raw
        }).append('\n')
    }
    return csvSb.toString()
}

private fun exportTableCsv(context: android.content.Context, csv: String): Boolean {
    return runCatching {
        val filename = "deepseek_table_${System.currentTimeMillis()}.csv"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, filename)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_DOWNLOADS}/DeepSeek")
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            val ok = resolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)); true } ?: false
            if (!ok) {
                resolver.delete(uri, null, null)
                false
            } else {
                values.clear()
                values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            }
        } else {
            val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            java.io.File(dir, filename).writeText(csv, Charsets.UTF_8)
            true
        }
    }.getOrDefault(false)
}

@Composable
private fun RenderTable(
    table: TableBlock,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    mathTokens: MathTokens = MathTokens.Empty,
    static: Boolean = false,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val data = remember(table) {
        collectTableData(table)
    }
    val fullscreenHost = LocalFullscreenHost.current

    val cardBg = if (c.dark) c.markdownCodeBlock else Color(0xFFFAFAFA)
    val gridColor = if (c.dark) c.borderL2 else Color(0xFFDCDCDC)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(0.75.dp, gridColor, shape)
            .background(cardBg),
    ) {
        if (!static) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(39.dp)
                    .background(cardBg)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    Strings.get("tableLabel"),
                    fontSize = 12.sp,
                    color = c.labelSecondary,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                val actionTint = if (c.dark) c.labelSecondary else Color(0xFF7B7F85)
                androidx.compose.material3.IconButton(
                    onClick = {
                        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("table", buildTableMarkdown(data)))
                        io.github.tmxia.deepseekr.ui.session.DsToast.show(Strings.get("copied"))
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_copy),
                        Strings.get("copy"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = {
                        val ok = exportTableCsv(ctx, buildTableCsv(data))
                        io.github.tmxia.deepseekr.ui.session.DsToast.show(
                            Strings.get(if (ok) "tableExported" else "tableExportFailed"),
                        )
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_download),
                        Strings.get("tableExportCsv"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = {
                        fullscreenHost?.invoke(
                            FullscreenContent.Table(data, uriHandler, mathTokens),
                        )
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_fullscreen),
                        Strings.get("mermaidFullscreen"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(0.75.dp).background(gridColor))
        }
        RenderTableGrid(data, c, uriHandler, mathTokens, gridColor)
    }
}

@Composable
private fun RenderTableGrid(
    data: ExtractedTableData,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    mathTokens: MathTokens,
    gridColor: Color,
) {
    val monoFamily = DsTheme.monoFamily
    val cite = citeContent(c)
    val headerBg = if (c.dark) c.markdownCodeBlock else Color(0xFFFAFAFA)
    val bodyBg = if (c.dark) c.bgBase else Color.White
    val tableScroll = rememberScrollState()
    val cols = data.columnCount.coerceAtLeast(1)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val rows = remember(data) {
            data.headerRows.map { true to it } + data.bodyRows.map { false to it }
        }
        val padX = 14.dp
        val cellPad = padX * 2

        // 每列需求宽（dp，含单元格水平 padding）：表头按整行；正文短内容按整串给足，超长段落回退最长不可断片段并封顶，靠内部折行而非撑宽表。
        val reqTextDp = remember(data) {
            val paragraphCap = 122f
            (0 until cols).map { col ->
                var headW = 0f
                data.headerRows.forEach { row ->
                    row.getOrNull(col)?.let { headW = maxOf(headW, estimatedTextDp(nodePlainText(it))) }
                }
                var bodyW = 0f
                data.bodyRows.forEach { row ->
                    row.getOrNull(col)?.let {
                        val plain = nodePlainText(it)
                        val fullW = estimatedTextDp(plain)
                        val cellW = if (fullW <= paragraphCap) fullW
                        else minOf(longestTokenDp(plain), paragraphCap)
                        bodyW = maxOf(bodyW, cellW)
                    }
                }
                maxOf(headW, bodyW)
            }
        }
        val indexCol = remember(data) {
            (0 until cols).map { col ->
                val head = data.headerRows.firstOrNull()?.getOrNull(col)
                    ?.let { nodePlainText(it).trim() }.orEmpty()
                if (head == "#" || head.equals("序号", true)) return@map true
                val bodies = data.bodyRows.mapNotNull {
                    it.getOrNull(col)?.let { cell -> nodePlainText(cell).trim() }
                }
                bodies.isNotEmpty() && bodies.all { it.matches(DIGITS_RE) }
            }
        }
        val colMin = indexCol.map { if (it) 40.dp else 56.dp }
        val colMax = 220.dp
        val reqWithPad = reqTextDp.map { it.dp + cellPad }
        val totalMin = colMin.fold(0.dp) { a, b -> a + b }
        val totalReq = reqWithPad.fold(0.dp) { a, b -> a + b }
        val needHScroll = totalReq > maxWidth + 0.5.dp

        // 非横滑：先给每列下限，剩余宽度按超出下限的需求比例分配；横滑：各列取需求宽并封顶单列上限。
        val widths: List<androidx.compose.ui.unit.Dp> = if (needHScroll) {
            reqWithPad.mapIndexed { i, r -> r.coerceIn(colMin[i], colMax) }
        } else {
            val spare = (maxWidth - totalMin).coerceAtLeast(0.dp)
            val excess = reqWithPad.mapIndexed { i, r -> (r - colMin[i]).coerceAtLeast(0.dp) }
            val totalExcess = excess.fold(0.dp) { a, b -> a + b }
            if (totalExcess <= 0.dp) {
                val even = spare / cols
                colMin.map { it + even }
            } else {
                colMin.zip(excess) { m, e -> m + spare * (e / totalExcess) }
            }
        }

        Column(
            Modifier
                .then(if (needHScroll) Modifier.excludeFromDrawerGesture().horizontalScroll(tableScroll) else Modifier.fillMaxWidth()),
        ) {
            rows.forEachIndexed { rIdx, (isHeader, rowCells) ->
                // 不再用 IntrinsicSize.Max 做等高：固有（max-intrinsic）测量会在最窄宽度下
                // 把长段落重排为爆炸高度并带入 Constraints 打包，触发位宽越界闪退。行高由
                // Row wrap-content 取最高单元格，行背景整行铺色；单元格顶对齐。
                // 宽表横向滚动时 Row 不 fillMaxWidth，否则行宽被锁死屏宽、超出列被裁切；
                // 仅非滚动的窄表铺满整行。
                Row(
                    Modifier
                        .then(if (needHScroll) Modifier else Modifier.fillMaxWidth())
                        .background(if (isHeader) headerBg else bodyBg),
                ) {
                    for (colIdx in 0 until cols) {
                        val cell = rowCells.getOrNull(colIdx)
                        Box(
                            Modifier
                                .width(widths[colIdx])
                                .padding(horizontal = 14.dp, vertical = 8.5.dp),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            IntrinsicHeightGuard {
                                if (cell != null) {
                                    val cellAnnotated = remember(cell, c.dark, uriHandler) {
                                        inlineText(cell, c, uriHandler)
                                    }
                                    val cellSize = bodyFontSize(13f)
                                    val cellLh = bodyLineHeight(21f)
                                    val (cellStr, cellInline) = rememberInlineMathPrepared(
                                        cellAnnotated,
                                        c,
                                        mathTokens,
                                        fontSizeSp = cellSize,
                                        mono = monoFamily,
                                    )
                                    Text(
                                        cellStr,
                                        fontSize = cellSize.sp,
                                        lineHeight = cellLh.sp,
                                        fontWeight = if (isHeader) FontWeight.Medium else FontWeight.Normal,
                                        style = cssLeading,
                                        color = bodyTextColor(c),
                                        inlineContent = cite + cellInline,
                                    )
                                }
                            }
                        }
                    }
                }
                if (rIdx < rows.lastIndex) {
                    Box(Modifier.width(widths.fold(0.dp) { a, b -> a + b }).height(0.75.dp).background(gridColor))
                }
            }
        }
    }
}

/** 全屏页内自有的轻提示：深色半透明胶囊居中，仅在覆盖层内可见，不依赖主树 DsToastHost。 */
@Composable
private fun FullscreenToast(text: String?) {
    if (text == null) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            fontSize = 14.sp, lineHeight = 22.sp, color = Color(0xFFF7F9FC),
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .background(Color(0xDB202020))
                .padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

/** 顶部工具栏右侧的小图标按钮：34dp 点按区、18dp 图标，避免 Material3 IconButton 默认 48dp 大框，对齐官方尺寸。 */
@Composable
private fun FullscreenIconButton(
    onClick: () -> Unit,
    tint: Color,
    icon: Int,
    desc: String,
) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(icon),
            desc, tint = tint, modifier = Modifier.size(18.dp),
        )
    }
}

/** 顶部工具栏：左侧圆形浅灰底返回箭头，右侧操作按钮；无标题文字、无分隔线，对齐官方全屏阅读页。 */
@Composable
private fun FullscreenTopBar(
    c: io.github.tmxia.deepseekr.theme.DsColors,
    onBack: () -> Unit,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(if (c.dark) c.borderL2 else Color(0xFFF0F0F0))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(io.github.tmxia.deepseekr.R.drawable.ic_back),
                Strings.get("back"), tint = c.labelPrimary, modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/** 根层全屏覆盖层入口：按内容类型渲染代码或表格全屏页。挂在主窗口树内，复用主窗口 EdgeToEdge，不再是独立 Dialog 窗口。 */
@Composable
internal fun FullscreenOverlay(content: FullscreenContent, onDismiss: () -> Unit) {
    val c = DsTheme.colors
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    androidx.activity.compose.BackHandler { onDismiss() }
    Box(Modifier.fillMaxSize().background(c.bgBase)) {
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
        ) {
            when (content) {
                is FullscreenContent.Code -> CodeFullscreenPage(content.code, content.lang, c, onDismiss)
                is FullscreenContent.Diagram -> MermaidFullscreenPage(content.raw, content.lang, onDismiss)
                is FullscreenContent.Html -> HtmlFullscreenPage(content.html, c, onDismiss)
                is FullscreenContent.Table -> TableFullscreenPage(
                    content.data, content.uriHandler, content.mathTokens, c, onDismiss,
                )
            }
        }
    }
}

// 高亮 AnnotatedString 按行切片：保留落在每行范围内的 spanStyle 并平移到行内偏移，
// 供全屏代码页逐行成对渲染行号与代码，避免行号列与整段代码列分离测量时脱节。
internal fun AnnotatedString.sliceCodeRange(start: Int, end: Int): AnnotatedString {
    if (start >= end) return AnnotatedString("")
    val clipStart = start.coerceIn(0, text.length)
    val clipEnd = end.coerceIn(0, text.length)
    if (clipStart >= clipEnd) return AnnotatedString("")
    val spans = spanStyles.mapNotNull { r ->
        val s = maxOf(r.start, clipStart)
        val e = minOf(r.end, clipEnd)
        if (s < e) AnnotatedString.Range<SpanStyle>(
            item = r.item, start = s - clipStart, end = e - clipStart, tag = r.tag,
        ) else null
    }
    return AnnotatedString(text.substring(clipStart, clipEnd), spanStyles = spans)
}

internal fun AnnotatedString.splitCodeLines(): List<AnnotatedString> {
    val out = ArrayList<AnnotatedString>()
    var start = 0
    val t = text
    for (idx in t.indices) {
        if (t[idx] == '\n') {
            out.add(sliceCodeRange(start, idx))
            start = idx + 1
        }
    }
    out.add(sliceCodeRange(start, t.length))
    return out
}

internal data class CodeFullscreenChunk(val code: AnnotatedString, val numbers: String)

/**
 * 全屏代码按 [chunkSize] 行聚合成 chunk：代码侧多行 AnnotatedString（行间补 `\n`，行内 span 经
 * Builder.append 平移保留），行号列同组多行序号文本。Paragraph/组合节点从逐行全量常驻降到
 * chunk 级；空行占位为单个空格，与逐行渲染口径一致，输出逐像素不变。
 */
internal fun buildFullscreenCodeChunks(
    lineAnnot: List<AnnotatedString>,
    chunkSize: Int,
): List<CodeFullscreenChunk> =
    lineAnnot.chunked(chunkSize).mapIndexed { ci, group ->
        val startLine = ci * chunkSize + 1
        val codeAnnot = buildAnnotatedString {
            group.forEachIndexed { k, a ->
                if (k > 0) append('\n')
                append(if (a.text.isEmpty()) AnnotatedString(" ") else a)
            }
        }
        val numbers = (startLine until startLine + group.size).joinToString("\n")
        CodeFullscreenChunk(codeAnnot, numbers)
    }

/**
 * 全屏代码按 [chunkSize] 行直接从整段高亮 AnnotatedString 切出 chunk，跳过「先拆全行
 * List 再 chunked 分组」的中间表。行区间一次遍历确定，组内逐行 append（空行占位空格、
 * 行间补 `\n`、span 经 Builder.append 平移），输出与 [buildFullscreenCodeChunks] 逐行
 * 两阶段等价；816 行量级下少驻留一个单行 AnnotatedString 列表与分组拷贝，降低首帧分配与 GC 压力。
 */
internal fun buildFullscreenCodeChunksDirect(
    annot: AnnotatedString,
    chunkSize: Int,
): List<CodeFullscreenChunk> {
    val t = annot.text
    val lineStarts = ArrayList<Int>()
    lineStarts.add(0)
    for (idx in t.indices) {
        if (t[idx] == '\n') lineStarts.add(idx + 1)
    }
    val lineCount = lineStarts.size
    val chunks = ArrayList<CodeFullscreenChunk>((lineCount + chunkSize - 1) / chunkSize)
    var from = 0
    while (from < lineCount) {
        val to = minOf(from + chunkSize, lineCount)
        val codeAnnot = buildAnnotatedString {
            for (k in from until to) {
                if (k > from) append('\n')
                val ls = lineStarts[k]
                val le = if (k + 1 < lineCount) lineStarts[k + 1] - 1 else t.length
                val lineSlice = annot.sliceCodeRange(ls, le)
                append(if (lineSlice.text.isEmpty()) AnnotatedString(" ") else lineSlice)
            }
        }
        val numbers = ((from + 1)..to).joinToString("\n")
        chunks.add(CodeFullscreenChunk(codeAnnot, numbers))
        from = to
    }
    return chunks
}

/**
 * 代码块折叠/收起小胶囊按钮：[arrowDown] 为 true 时箭头朝下（展开），
 * false 时朝上（收起）。头部快捷收起入口与底部折叠开关共用同一纯图标样式。
 */
@Composable
private fun CodeFoldToggleButton(
    arrowDown: Boolean,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .shadow(1.5.dp, androidx.compose.foundation.shape.RoundedCornerShape(50))
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(c.buttonElevatedFill)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(
                io.github.tmxia.deepseekr.R.drawable.ic_chevron_down_14),
            null, tint = c.labelSecondary,
            modifier = Modifier.size(17.dp).rotate(if (arrowDown) 0f else 180f),
        )
    }
}

/**
 * 内嵌展开态超长代码：限高容器内用懒列表按行承载，离屏行不参与 measure/draw，
 * 避免整段上千行撑出 7 万 px 树高。行字号/行高/裁剪口径与原单个 Text 一致；
 * 着色由 AnnotatedString 的 span 携带，纯文本兜底行走默认内容色。全量查看仍走全屏入口。
 */
@Composable
private fun InlineLazyCodeBlock(
    annotated: AnnotatedString,
    modifier: Modifier = Modifier,
) {
    val lineAnnot = remember(annotated) { annotated.splitCodeLines() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val maxH = with(density) {
        (17.sp * CODE_INLINE_VISIBLE_LINES).toDp()
    }
    Box(modifier.heightIn(max = maxH)) {
        LazyColumn(Modifier.fillMaxWidth()) {
            items(lineAnnot.size) { i ->
                val row = lineAnnot[i]
                Text(
                    if (row.text.isEmpty()) AnnotatedString(" ") else row,
                    fontFamily = DsTheme.monoFamily,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    style = codeLeading,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun CodeFullscreenPage(
    code: String,
    lang: String,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    // 大段代码高亮移出主线程，与会话展开态同口径：后台协程算完回填，未就绪先用纯文本兜底；
    // 小段维持同步，避免回填闪烁。
    val asyncLarge = code.length > HIGHLIGHT_ASYNC_MIN_CHARS
    var asyncHighlighted by remember(code, c.dark, lang) { mutableStateOf<AnnotatedString?>(null) }
    val syncHighlighted = remember(code, c.dark, lang) {
        if (asyncLarge) null else getHighlighted(code, c, lang)
    }
    LaunchedEffect(code, c.dark, lang) {
        if (!asyncLarge) return@LaunchedEffect
        val h = withContext(Dispatchers.Default) {
            getHighlighted(code, c, lang)
        }
        asyncHighlighted = h
    }
    val highlighted: AnnotatedString = syncHighlighted ?: asyncHighlighted ?: AnnotatedString(code)
    // 直切 chunk：不再先拆全行 AnnotatedString List 再分组，一次遍历按 chunk 边界出块。
    val chunks = remember(highlighted) {
        buildFullscreenCodeChunksDirect(highlighted, CODE_FULLSCREEN_CHUNK)
    }
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(1800); toast = null } }

    Column(Modifier.fillMaxSize().background(c.bgBase)) {
        FullscreenTopBar(c, onBack = onDismiss) {
            FullscreenIconButton(
                onClick = {
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("code", code))
                    toast = Strings.get("copied")
                },
                tint = c.labelSecondary,
                icon = io.github.tmxia.deepseekr.R.drawable.ic_copy,
                desc = Strings.get("copy"),
            )
        }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(vScroll),
        ) {
            Row(
                Modifier
                    .then(if (hScroll.maxValue > 0) Modifier.excludeFromDrawerGesture() else Modifier)
                    .horizontalScroll(hScroll)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                Column {
                    chunks.forEach { chunk ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                chunk.numbers,
                                fontFamily = DsTheme.monoFamily,
                                fontSize = 9.sp, lineHeight = 17.sp,
                                color = c.labelTertiary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.widthIn(min = 24.dp),
                            )
                            Text(
                                chunk.code,
                                fontFamily = DsTheme.monoFamily,
                                fontSize = 11.sp, lineHeight = 17.sp,
                                style = codeLeading,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    FullscreenToast(toast)
}

@Composable
private fun HtmlFullscreenPage(
    content: String,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 内联 HTML 包一层严格 CSP：禁脚本 / 连接 / 对象 / 表单 / base-uri，仅放行内联样式与 https/data 图片。
    val wrapped = remember(content) {
        buildString {
            append("<meta charset=\"utf-8\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'none'; img-src https: data:; style-src 'unsafe-inline'; frame-src https:; connect-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
            append("<body>").append(content).append("</body>")
        }
    }
    val webView = remember(ctx) { android.webkit.WebView(ctx) }
    androidx.compose.runtime.DisposableEffect(webView) {
        onDispose { webView.destroy() }
    }
    LaunchedEffect(webView, wrapped) {
        webView.settings.apply {
            javaScriptEnabled = false
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            textZoom = 100
        }
        webView.webViewClient = android.webkit.WebViewClient()
        webView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        webView.loadDataWithBaseURL(null, wrapped, "text/html", "UTF-8", null)
    }
    Column(Modifier.fillMaxSize().background(c.bgBase)) {
        FullscreenTopBar(c, onBack = onDismiss) {}
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun TableFullscreenPage(
    data: ExtractedTableData,
    uriHandler: LinkLauncher,
    mathTokens: MathTokens,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val gridColor = if (c.dark) c.borderL2 else Color(0xFFDCDCDC)
    val vScroll = rememberScrollState()
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(1800); toast = null } }

    Column(Modifier.fillMaxSize().background(c.bgBase)) {
        FullscreenTopBar(c, onBack = onDismiss) {
            FullscreenIconButton(
                onClick = {
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("table", buildTableMarkdown(data)))
                    toast = Strings.get("copied")
                },
                tint = c.labelSecondary,
                icon = io.github.tmxia.deepseekr.R.drawable.ic_copy,
                desc = Strings.get("copy"),
            )
            FullscreenIconButton(
                onClick = {
                    val ok = exportTableCsv(ctx, buildTableCsv(data))
                    toast = Strings.get(if (ok) "tableExported" else "tableExportFailed")
                },
                tint = c.labelSecondary,
                icon = io.github.tmxia.deepseekr.R.drawable.ic_download,
                desc = Strings.get("tableExportCsv"),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll)) {
            RenderTableGrid(data, c, uriHandler, mathTokens, gridColor)
        }
    }
    FullscreenToast(toast)
}


/** 按块级公式占位符与 $$...$$ 拆分段落；返回 (styled, tex?) 列表。 */
private fun splitMath(
    styled: AnnotatedString,
    mathTokens: MathTokens,
): List<Pair<AnnotatedString, String?>> {
    val plain = styled.text
    val tokenMatches = BLOCK_TOKEN_REGEX.findAll(plain).toList()
    if (tokenMatches.isEmpty()) {
        val rawMatches = mathBlock.findAll(plain).toList()
        if (rawMatches.isEmpty()) return listOf(styled to null)
        val out = mutableListOf<Pair<AnnotatedString, String?>>()
        var i = 0
        for (m in rawMatches) {
            if (m.range.first > i) out.add(styled.subSequence(androidx.compose.ui.text.TextRange(i, m.range.first)) to null)
            out.add(AnnotatedString("") to sanitizeLatexDialect(m.groupValues[1].trim()))
            i = m.range.last + 1
        }
        if (i < plain.length) out.add(styled.subSequence(androidx.compose.ui.text.TextRange(i, plain.length)) to null)
        return out
    }
    val out = mutableListOf<Pair<AnnotatedString, String?>>()
    var i = 0
    for (m in tokenMatches) {
        if (m.range.first > i) out.add(styled.subSequence(androidx.compose.ui.text.TextRange(i, m.range.first)) to null)
        val id = m.groupValues[1].toIntOrNull()
        val tex = id?.let { mathTokens[it]?.sanitizedTex }
        if (tex != null) {
            out.add(AnnotatedString("") to tex)
        } else {
            out.add(styled.subSequence(androidx.compose.ui.text.TextRange(m.range.first, m.range.last + 1)) to null)
        }
        i = m.range.last + 1
    }
    if (i < plain.length) out.add(styled.subSequence(androidx.compose.ui.text.TextRange(i, plain.length)) to null)
    return out
}

@Composable
private fun rememberInlineMathPrepared(
    str: AnnotatedString,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    mathTokens: MathTokens,
    fontSizeSp: Float,
    mono: FontFamily = FontFamily.Monospace,
): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val plain = str.text
    if (!INLINE_TOKEN_REGEX.containsMatchIn(plain)) {
        return str to emptyMap()
    }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(str, c.dark, mathTokens, fontSizeSp, density, mono) {
        val inlineMap = HashMap<String, InlineTextContent>()
        val built = buildAnnotatedString {
            var cursor = 0
            for (m in INLINE_TOKEN_REGEX.findAll(plain)) {
                if (m.range.first > cursor) {
                    append(str.subSequence(cursor, m.range.first))
                }
                val id = m.groupValues[1].toIntOrNull()
                val tok = id?.let { mathTokens[it] }
                if (tok != null) {
                    val ast = parseLatexInlineAst(tok.sanitizedTex)
                    if (!ast.hasComplexLayout()) {
                        append(simpleAstToAnnotatedString(ast, mono))
                    } else {
                        val measured = measureInlineLatexFormula(tok.sanitizedTex, fontSizeSp, c.labelPrimary, measurer, density, mono)
                        val key = "dsm_${tok.id}"
                        appendInlineContent(key, tok.rawTex)
                        inlineMap[key] = InlineTextContent(
                            Placeholder(
                                width = measured.widthSp,
                                height = measured.heightSp,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                            ),
                        ) {
                            InlineLatexCanvas(measured)
                        }
                    }
                } else {
                    append(str.subSequence(m.range.first, m.range.last + 1))
                }
                cursor = m.range.last + 1
            }
            if (cursor < plain.length) {
                append(str.subSequence(cursor, plain.length))
            }
        }
        built to inlineMap
    }
}

private fun simpleAstToAnnotatedString(
    node: LatexNode,
    mono: FontFamily = FontFamily.Monospace,
): AnnotatedString = buildAnnotatedString {
    fun emit(n: LatexNode) {
        when (n) {
            is LatexNode.Seq -> n.children.forEach(::emit)
            is LatexNode.Space -> if (n.em > 0.1f) append(' ')
            is LatexNode.Text -> {
                val style = when (n.style) {
                    MathTextStyle.MATH_ITALIC -> SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
                    MathTextStyle.BOLD -> SpanStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    MathTextStyle.MONO -> SpanStyle(fontFamily = mono)
                    MathTextStyle.UPRIGHT, MathTextStyle.OPERATOR, MathTextStyle.BLACKBOARD, MathTextStyle.CALLIGRAPHIC ->
                        SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Normal)
                }
                withStyle(style) { append(n.text) }
            }
            is LatexNode.Script -> {
                emit(n.base)
                n.sub?.let { sub ->
                    withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 11.sp, fontFamily = FontFamily.Serif)) {
                        append(simpleAstToAnnotatedString(sub, mono))
                    }
                }
                n.sup?.let { sup ->
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 11.sp, fontFamily = FontFamily.Serif)) {
                        append(simpleAstToAnnotatedString(sup, mono))
                    }
                }
            }
            is LatexNode.Delimited -> {
                if (n.left.isNotEmpty()) withStyle(SpanStyle(fontFamily = FontFamily.Serif)) { append(n.left) }
                emit(n.body)
                if (n.right.isNotEmpty()) withStyle(SpanStyle(fontFamily = FontFamily.Serif)) { append(n.right) }
            }
            is LatexNode.Colored -> emit(n.body)
            else -> {}
        }
    }
    emit(node)
}

/**
 * 渲染 emphasis（*斜体*）子节点：按正体直立渲染，不再叠加 italic。
 * 行内代码、加粗、链接等子节点维持各自既有样式，字号/颜色/字体继承正文。
 */
private fun AnnotatedString.Builder.appendEmphasis(
    node: Node,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    codeColor: Color = c.labelTertiary,
    codeSizeSp: Float = 14f,
) {
    var sub = node.firstChild
    while (sub != null) {
        when (sub) {
            is CText -> appendEmphasisText(sub.literal)
            is SoftLineBreak, is HardLineBreak -> append('\n')
            // 叶子内联节点没有孩子，不能再当容器递归 inlineText（那样会遍历不到任何文本而把内容吞掉）；
            // 直接取其 literal，并沿用各自既有样式。容器节点（链接/加粗/嵌套斜体/删除线）才递归。
            is Code -> withStyle(
                // 行内 code 对齐官方：沿用正文比例体（不挂等宽 Mono），仅以颜色/字号区分；等宽只用于块级代码卡与公式 MONO 节点。
                SpanStyle(fontSize = codeSizeSp.sp, color = codeColor)
            ) { append(sub.literal) }
            is Image -> append(sub.title ?: "[image]")
            is HtmlInline -> append(inlineHtmlToText(sub.literal ?: ""))
            else -> append(inlineText(sub, c, uriHandler, codeColor, codeSizeSp))
        }
        sub = sub.next
    }
}

/** 普通文本先剥离 citation 占位；emphasis 统一直立正体渲染，不再叠加斜体。 */
private fun AnnotatedString.Builder.appendEmphasisText(literal: String) {
    var pos = 0
    for (m in CITE_RE.findAll(literal)) {
        if (m.range.first > pos) appendPlainLiteral(literal.substring(pos, m.range.first))
        appendInlineContent("cite_" + m.groupValues[1], m.groupValues[1])
        pos = m.range.last + 1
    }
    if (pos < literal.length) appendPlainLiteral(literal.substring(pos))
}

/**
 * 渲染一段已剥离 citation 占位的普通文本字面：先容错闭合漏网的成对 `**...**` 加粗并标 SemiBold；
 * 粗体片段之外的普通片段再容错闭合漏网的单星 `*...*`（直立去星号，不叠斜体）。
 * 未命中区间按正文普通体追加。内部统一完成 `<br>` 标签折行转换。
 */
private fun AnnotatedString.Builder.appendPlainLiteral(text: String) {
    if (!FALLBACK_BOLD_EMPHASIS_RE.containsMatchIn(text)) {
        appendPlainAndItalic(text)
        return
    }
    var last = 0
    for (m in FALLBACK_BOLD_EMPHASIS_RE.findAll(text)) {
        if (m.range.first > last) appendPlainAndItalic(text.substring(last, m.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
            append(breakBrTags(m.groupValues[1]))
        }
        last = m.range.last + 1
    }
    if (last < text.length) appendPlainAndItalic(text.substring(last))
}

/** 普通片段内容错闭合漏网的单星 `*...*`；按现有 Emphasis 口径直立渲染、去星号，不叠斜体。 */
private fun AnnotatedString.Builder.appendPlainAndItalic(text: String) {
    if (!FALLBACK_ITALIC_EMPHASIS_RE.containsMatchIn(text)) {
        append(breakBrTags(text))
        return
    }
    var last = 0
    for (m in FALLBACK_ITALIC_EMPHASIS_RE.findAll(text)) {
        if (m.range.first > last) append(breakBrTags(text.substring(last, m.range.first)))
        append(breakBrTags(m.groupValues[1]))
        last = m.range.last + 1
    }
    if (last < text.length) append(breakBrTags(text.substring(last)))
}

private fun inlineText(
    node: Node,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    uriHandler: LinkLauncher,
    codeColor: Color = c.labelTertiary,
    codeSizeSp: Float = 14f,
): AnnotatedString = buildAnnotatedString {
    var ch = node.firstChild
    while (ch != null) {
        when (ch) {
            is CText -> {
                // ref joinTextBlocks 在文本末尾插入 [citation:N]，Markdown 里渲染为角标
                var pos = 0
                var hit = false
                for (m in CITE_RE.findAll(ch.literal)) {
                    hit = true
                    if (m.range.first > pos) appendPlainLiteral(ch.literal.substring(pos, m.range.first))
                    // 备用文本只放编号，不带 [citation:N] 骨架；长字面在角标折行/缺键
                    // 回退时会被当普通文本折出裸标记。命中占位由胶囊组件替换。
                    appendInlineContent("cite_" + m.groupValues[1], m.groupValues[1])
                    pos = m.range.last + 1
                }
                if (!hit || pos < ch.literal.length) appendPlainLiteral(ch.literal.substring(pos))
            }
            is SoftLineBreak -> append('\n')
            is HardLineBreak -> append('\n')
            is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(inlineText(ch, c, uriHandler, codeColor, codeSizeSp))
            }
            // emphasis 按正体渲染，不叠加斜体；字号、颜色、字体继承正文。
            is Emphasis -> appendEmphasis(ch, c, uriHandler, codeColor, codeSizeSp)
            is Strikethrough -> withStyle(SpanStyle(
                textDecoration = TextDecoration.LineThrough,
            )) {
                append(inlineText(ch, c, uriHandler, codeColor, codeSizeSp))
            }
            is Code -> {
                withStyle(
                    SpanStyle(fontSize = codeSizeSp.sp,
                        color = codeColor),
                ) { append(ch.literal) }
            }
            is Link -> {
                val url = ch.destination
                withLink(
                    LinkAnnotation.Url(
                        url,
                        TextLinkStyles(style = SpanStyle(color = c.brandText)),
                    ) { uriHandler.openUri(url) },
                ) { append(inlineText(ch, c, uriHandler, codeColor, codeSizeSp)) }
            }
            is Image -> append(ch.title ?: "[image]")
            is HtmlInline -> append(inlineHtmlToText(ch.literal ?: ""))
            else -> {
                if (ch is CustomNode || ch.firstChild == null) {
                    append(ch.toString())
                } else {
                    append(inlineText(ch, c, uriHandler, codeColor, codeSizeSp))
                }
            }
        }
        ch = ch.next
    }
}

private val KEYWORDS = setOf(
    "fun", "val", "var", "class", "interface", "object", "return", "if", "else", "elif",
    "for", "while", "when", "import", "package", "null", "None", "is", "not", "and", "or",
    "in", "as", "data", "sealed", "public", "private", "internal", "override", "suspend",
    "const", "def", "function", "let", "new", "void", "int", "long", "double", "float",
    "static", "final", "extends", "implements", "async", "await", "yield", "pass", "break",
    "continue", "raise", "except", "finally", "assert", "with", "from", "lambda", "self",
    "this", "super", "try", "catch", "throw", "throws", "switch", "case", "default",
    "struct", "enum", "type", "export", "fn", "pub", "impl", "mut", "match", "use",
)

private val BOOLEANS = setOf("true", "false", "True", "False")
internal val CODE_TOKEN_RE = Regex("(\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'|(?<![\\w.:/])//[^\n]*|(?<![\\w#])#[^\n]*|(?<![\\w./%#$*\\-])/\\*[\\s\\S]*?\\*/|\\b\\d+(\\.\\d+)?\\b|\\b[A-Za-z_][A-Za-z0-9_]*\\b)")

// 代码高亮 AnnotatedString 跨实例缓存：产物为纯 SpanStyle 文本数据、不可变，
// 回收重挂命中即免重复正则扫描与组装；键含明暗主题与语言。
private val highlightCache = object : android.util.LruCache<String, AnnotatedString>(320) {
    override fun sizeOf(key: String, value: AnnotatedString): Int = 1
}

// 流式代码块最近一次高亮：流式 code 单调追加（text + delta），前缀 span 标注可跨帧复用，
// 只对新增尾部重扫正则。组合随 chunk.source 每帧重建、remember 留不住状态，故放进程级；
// startsWith 守卫防止跨代码块 / 跨消息串扰。
private class StreamHighlight(
    val dark: Boolean,
    val lang: String,
    val code: String,
    val annotated: AnnotatedString,
)
@Volatile
private var lastStreamHighlight: StreamHighlight? = null

// 把 span/annotation 区间钳制到 [0, len]，丢弃 start>=end 或完全越界的条目。
// Compose 无障碍层（toAccessibilitySpannableString）直接按 Range.start/end setSpan，
// 不做长度校验；一旦某段产物的文本与区间基准脱节（end > text.length），预取无障碍节点
// 时即 IndexOutOfBoundsException 闪退。这里在手动组装 span 的出口统一收口。
private fun <T> List<AnnotatedString.Range<T>>.clampedTo(len: Int): List<AnnotatedString.Range<T>> =
    mapNotNull { r ->
        val s = r.start.coerceIn(0, len)
        val e = r.end.coerceIn(0, len)
        if (s < e) r.copy(r.item, s, e, r.tag) else null
    }

// 高亮产物若与原文长度不等长（引擎/正则切分丢补字符），其 span 区间基准已不可信，
// 不信任其着色区间，回退纯文本，避免脱节 span 残留到无障碍渲染。
private fun AnnotatedString.orFallbackPlain(code: String): AnnotatedString =
    if (text.length == code.length) this else AnnotatedString(code)

private fun getHighlighted(
    code: String,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    lang: String = "",
): AnnotatedString {
    val key = "${c.dark}|$lang|$code"
    synchronized(highlightCache) {
        highlightCache.get(key)?.let {
            // 缓存命中也回填流式单例：后续同块增长可从这份结果接续做前缀增量，
            // 避免单例被其他块踩踏后回退全量正则重扫。
            lastStreamHighlight = StreamHighlight(c.dark, lang, code, it)
            return it.orFallbackPlain(code)
        }
    }
    val prev = lastStreamHighlight
    if (prev != null && prev.dark == c.dark && prev.lang == lang &&
        prev.code.isNotEmpty() && code.length > prev.code.length && code.startsWith(prev.code)
    ) {
        val merged = appendHighlightTail(prev.annotated, prev.code, code, c, lang)
        lastStreamHighlight = StreamHighlight(c.dark, lang, code, merged)
        return merged
    }
    return highlightCode(code, c, lang).orFallbackPlain(code).also {
        synchronized(highlightCache) { highlightCache.put(key, it) }
        lastStreamHighlight = StreamHighlight(c.dark, lang, code, it)
    }
}

// 前缀 span 原样复用（跨边界标注裁剪到旧文本末尾），新增尾部独立高亮后平移 offset 拼回。
private fun appendHighlightTail(
    prev: AnnotatedString,
    prevCode: String,
    code: String,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    lang: String,
): AnnotatedString {
    val base = prevCode.length
    val len = code.length
    val prefixRanges = prev.spanStyles.mapNotNull {
        if (it.start >= base) null
        else AnnotatedString.Range(
            start = it.start, end = minOf(it.end, base), item = it.item, tag = it.tag,
        )
    }.clampedTo(len)
    val tailAnnotated = highlightCode(code.substring(base), c, lang)
    val tailRanges = tailAnnotated.spanStyles.map {
        AnnotatedString.Range(
            start = it.start + base, end = it.end + base, item = it.item, tag = it.tag,
        )
    }.clampedTo(len)
    return AnnotatedString(code, spanStyles = prefixRanges + tailRanges)
}

// Atom One Light/Dark palette matching official DeepSeek code card.
internal class CodeColors(
    val plain: Color,
    val comment: Color,
    val keyword: Color,
    val function: Color,
    val string: Color,
    val number: Color,
    val boolean: Color,
    val property: Color,
    val className: Color,
)

// 分类对齐 hljs token 名：root/comment/keyword/title.function_/string/number/attr/title.class_。
// 亮色 plain 按官方 APK 截图实测墨色定标为近黑；其余 token 沿用 Atom One Light/Dark 分类色。
internal fun codeColors(c: io.github.tmxia.deepseekr.theme.DsColors): CodeColors =
    if (c.dark) CodeColors(
        plain = Color(0xFFABB2BF), comment = Color(0xFF5C6370),
        keyword = Color(0xFFC678DD), function = Color(0xFF61AEEE),
        string = Color(0xFF98C379), number = Color(0xFFD19A66),
        boolean = Color(0xFF61AEEE), property = Color(0xFFD19A66),
        className = Color(0xFFE6C07B),
    ) else CodeColors(
        plain = Color(0xFF1B1C1F), comment = Color(0xFFA0A1A7),
        keyword = Color(0xFFA626A4), function = Color(0xFF4078F2),
        string = Color(0xFF50A14F), number = Color(0xFF986801),
        boolean = Color(0xFF4078F2), property = Color(0xFF986801),
        className = Color(0xFF4078F2),
    )

private val YAML_KV_RE = Regex("^(\\s*)(\"[^\"]*\"|'[^']*'|[^:#]+?):(\\s*)(.*)$")
private val YAML_LIST_RE = Regex("^(\\s*-\\s+)(.*)$")
private val YAML_COMMENT_RE = Regex("^(\\s*)(#.*)$")
private val NUMBER_RE = Regex("^-?\\d+(\\.\\d+)?$")
private val YAML_BOOLEANS = setOf(
    "true", "false", "yes", "no", "on", "off", "null", "~",
    "True", "False", "Yes", "No", "On", "Off", "Null", "NULL",
)

// 标量值着色：引号串绿、布尔蓝、数字棕黄；非空裸标量按字符串绿（对齐官方 yaml/json 值着色），空值普通色。
internal fun scalarColor(text: String, colors: CodeColors): Color {
    val t = text.trim()
    return when {
        t.isEmpty() -> colors.plain
        t.startsWith("\"") || t.startsWith("'") -> colors.string
        t in YAML_BOOLEANS -> colors.boolean
        NUMBER_RE.matches(t) -> colors.number
        else -> colors.string
    }
}

internal fun highlightCode(
    code: String,
    c: io.github.tmxia.deepseekr.theme.DsColors,
    lang: String = "",
): AnnotatedString {
    val colors = codeColors(c)
    return when (lang.trim().lowercase()) {
        "yaml", "yml" -> highlightYaml(code, colors)
        "json" -> highlightJson(code, colors)
        else -> highlightByEngine(code, lang, colors) ?: highlightGeneric(code, colors)
    }
}

// 通用语言：沿用 token 正则扫描，布尔独立蓝色，其余关键字/函数/类名/字符串/注释分类不变。
internal fun highlightGeneric(code: String, colors: CodeColors): AnnotatedString = buildAnnotatedString {
    var i = 0
    for (m in CODE_TOKEN_RE.findAll(code)) {
        if (m.range.first > i) withStyle(SpanStyle(color = colors.plain)) { append(code.substring(i, m.range.first)) }
        val t = m.value
        val color = when {
            t.startsWith("//") || t.startsWith("/*") || (t.startsWith("#") && !t.startsWith("#!")) -> colors.comment
            t.startsWith("\"") || t.startsWith("'") -> colors.string
            t.first().isDigit() -> colors.number
            BOOLEANS.contains(t) -> colors.boolean
            KEYWORDS.contains(t) -> colors.keyword
            t.first().isUpperCase() -> colors.className
            code.getOrNull(m.range.last + 1) == '(' -> colors.function
            else -> colors.plain
        }
        withStyle(SpanStyle(color = color)) { append(t) }
        i = m.range.last + 1
    }
    if (i < code.length) withStyle(SpanStyle(color = colors.plain)) { append(code.substring(i)) }
}

// YAML：行级识别「键: 值」，键名染 property 棕黄，冒号与缩进普通色，右侧标量按值分类。
internal fun highlightYaml(code: String, colors: CodeColors): AnnotatedString = buildAnnotatedString {
    code.split('\n').forEachIndexed { idx, line ->
        if (idx > 0) append("\n")
        val comment = YAML_COMMENT_RE.matchEntire(line)
        val list = YAML_LIST_RE.matchEntire(line)
        val kv = YAML_KV_RE.matchEntire(line)
        when {
            comment != null -> {
                withStyle(SpanStyle(color = colors.plain)) { append(comment.groupValues[1]) }
                withStyle(SpanStyle(color = colors.comment)) { append(comment.groupValues[2]) }
            }
            list != null -> {
                withStyle(SpanStyle(color = colors.plain)) { append(list.groupValues[1]) }
                val v = list.groupValues[2]
                withStyle(SpanStyle(color = scalarColor(v, colors))) { append(v) }
            }
            kv != null -> {
                withStyle(SpanStyle(color = colors.plain)) { append(kv.groupValues[1]) }
                withStyle(SpanStyle(color = colors.property)) { append(kv.groupValues[2]) }
                withStyle(SpanStyle(color = colors.plain)) { append(":") }
                withStyle(SpanStyle(color = colors.plain)) { append(kv.groupValues[3]) }
                val v = kv.groupValues[4]
                withStyle(SpanStyle(color = scalarColor(v, colors))) { append(v) }
            }
            else -> withStyle(SpanStyle(color = scalarColor(line, colors))) { append(line) }
        }
    }
}

// JSON：引号串后紧跟冒号判为键名 property，否则为字符串值；布尔蓝、数字棕黄。
internal fun highlightJson(code: String, colors: CodeColors): AnnotatedString = buildAnnotatedString {
    var i = 0
    for (m in CODE_TOKEN_RE.findAll(code)) {
        if (m.range.first > i) withStyle(SpanStyle(color = colors.plain)) { append(code.substring(i, m.range.first)) }
        val t = m.value
        val after = code.substring(m.range.last + 1).trimStart()
        val color = when {
            t.startsWith("\"") || t.startsWith("'") ->
                if (after.startsWith(":")) colors.property else colors.string
            BOOLEANS.contains(t) -> colors.boolean
            t.first().isDigit() -> colors.number
            else -> colors.plain
        }
        withStyle(SpanStyle(color = color)) { append(t) }
        i = m.range.last + 1
    }
    if (i < code.length) withStyle(SpanStyle(color = colors.plain)) { append(code.substring(i)) }
}
