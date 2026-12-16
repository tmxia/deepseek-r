package io.github.lijiahua1024.dsnative.ui.session

/**
 * Mermaid 解析层：与 app MermaidBlock.kt 解析段同口径，纯 Kotlin，不依赖 Compose 布局/绘制。
 * 数据模型、流程图/时序图/饼图/xy 图解析、状态/类/ER 图降级为流程图均在此落地；
 * 布局、Canvas 绘制与全屏页面随后续批次接入。
 */

internal enum class FlowDir { TD, BT, LR, RL }

internal enum class NodeShape {
    RECT, ROUND, STADIUM, DIAMOND, CIRCLE, SUBROUTINE, DATABASE, HEXAGON, START_DOT, END_DOT,
}

internal enum class EdgeStyle { SOLID, DOTTED, THICK }

internal enum class ArrowHead { ARROW, NONE, CIRCLE, CROSS }

internal data class FlowNode(
    val id: String,
    val label: String,
    val shape: NodeShape = NodeShape.RECT,
    val subgraphId: String? = null,
)

internal data class FlowEdge(
    val from: String,
    val to: String,
    val label: String = "",
    val style: EdgeStyle = EdgeStyle.SOLID,
    val headEnd: ArrowHead = ArrowHead.ARROW,
    val headStart: ArrowHead = ArrowHead.NONE,
)

internal data class Subgraph(
    val id: String,
    val title: String,
    val nodeIds: MutableList<String> = ArrayList(),
)

internal data class SeqParticipant(val id: String, val label: String)

internal sealed class SeqStep {
    data class Message(val from: String, val to: String, val text: String, val dashed: Boolean) : SeqStep()
    data class Note(val actors: List<String>, val text: String) : SeqStep()
    data class Block(val label: String, val startIndex: Int, val endIndex: Int) : SeqStep()
}

internal data class PieSlice(val label: String, val value: Float)

internal enum class XySeriesType { BAR, LINE }

internal data class XySeries(
    val name: String?,
    val type: XySeriesType,
    val values: List<Float?>,
)

internal enum class XySpecType { BAR, LINE }

internal data class XySeriesSpec(
    val name: String?,
    val type: XySpecType,
    val values: List<Float?>,
)

internal data class XyChartSpec(
    val title: String?,
    val xLabels: List<String>,
    val yLabel: String?,
    val yMin: Float?,
    val yMax: Float?,
    val series: List<XySeriesSpec>,
)

internal sealed class MermaidDiagram {
    data class Flowchart(
        val dir: FlowDir,
        val nodes: List<FlowNode>,
        val edges: List<FlowEdge>,
        val subgraphs: List<Subgraph>,
    ) : MermaidDiagram()

    data class Sequence(
        val participants: List<SeqParticipant>,
        val steps: List<SeqStep>,
    ) : MermaidDiagram()

    data class Pie(
        val title: String?,
        val slices: List<PieSlice>,
    ) : MermaidDiagram()

    data class XyChart(
        val title: String?,
        val xLabels: List<String>,
        val yLabel: String?,
        val yMin: Float?,
        val yMax: Float?,
        val series: List<XySeries>,
    ) : MermaidDiagram()
}

/** 权重型 LRU：对齐 android.util.LruCache 的 sizeOf 权重淘汰，maxWeight=32。 */
private class MermaidParseCache(private val maxWeight: Int) {
    private val map = LinkedHashMap<String, MermaidDiagram>(16, 0.75f, true)
    private var weight: Long = 0L
    private val lock = Any()
    private fun sizeOf(key: String): Int = key.length + 16

    fun get(key: String): MermaidDiagram? = synchronized(lock) { map[key] }

    fun put(key: String, value: MermaidDiagram) = synchronized(lock) {
        map.put(key, value)?.let { old -> weight -= sizeOf(key) }
        weight += sizeOf(key)
        while (weight > maxWeight && map.isNotEmpty()) {
            val eldest = map.entries.iterator().next()
            map.remove(eldest.key)
            weight -= sizeOf(eldest.key)
        }
    }
}

private val mermaidParseCache = MermaidParseCache(32)

internal fun parseMermaidCached(raw: String, langHint: String = ""): MermaidDiagram? {
    synchronized(mermaidParseCache) { mermaidParseCache.get(raw)?.let { return it } }
    return parseMermaidDiagram(raw, langHint)?.also {
        synchronized(mermaidParseCache) { mermaidParseCache.put(raw, it) }
    }
}

private fun parseMermaidDiagram(raw: String, langHint: String = ""): MermaidDiagram? {
    val lines = raw.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("%%") }
    if (lines.isEmpty()) return null

    // 围栏语言直接标成 xychart-beta / xychart 时，正文首行是 title 而非图表类型，
    // 无法靠 header 判定；按语言 hint 直接走 xychart 解析。
    if (langHint.trim().lowercase().startsWith("xychart")) {
        parseXyChart(lines)?.let { return it }
    }

    var idx = 0
    if (lines[0] == "---") {
        idx = 1
        while (idx < lines.size && lines[idx] != "---") idx++
        idx++
    }
    while (idx < lines.size && lines[idx].startsWith("%%")) idx++
    if (idx >= lines.size) return null

    val header = lines[idx]
    val lower = header.lowercase()
    return when {
        lower.startsWith("sequencediagram") -> parseSequence(lines.subList(idx + 1, lines.size))
        lower.startsWith("pie") -> parsePie(header, lines.subList(idx + 1, lines.size))
        lower.startsWith("xychart") -> parseXyChart(lines.subList(idx + 1, lines.size))
        lower.startsWith("statediagram") -> parseStateAsFlow(lines.subList(idx + 1, lines.size))
        lower.startsWith("classdiagram") -> parseClassAsFlow(lines.subList(idx + 1, lines.size))
        lower.startsWith("erdiagram") -> parseErAsFlow(lines.subList(idx + 1, lines.size))
        lower.startsWith("graph") || lower.startsWith("flowchart") -> {
            val tokens = header.split(Regex("\\s+"))
            val dir = when (tokens.getOrNull(1)?.uppercase()) {
                "LR" -> FlowDir.LR
                "RL" -> FlowDir.RL
                "BT" -> FlowDir.BT
                else -> FlowDir.TD
            }
            parseFlowchart(dir, lines.subList(idx + 1, lines.size))
        }
        else -> {
            if (lines.any { it.contains("-->") || it.contains("-.-") || it.contains("==>") }) {
                parseFlowchart(FlowDir.TD, lines.subList(idx, lines.size))
            } else {
                null
            }
        }
    }
}

internal fun cleanMermaidText(s: String): String {
    var t = s.trim()
    if ((t.startsWith("\"") && t.endsWith("\"") && t.length >= 2) ||
        (t.startsWith("'") && t.endsWith("'") && t.length >= 2)
    ) {
        t = t.substring(1, t.length - 1)
    }
    return t
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace("\\n", "\n")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .trim()
}

private fun parseFlowchart(dir: FlowDir, rawLines: List<String>): MermaidDiagram.Flowchart? {
    val nodeMap = LinkedHashMap<String, FlowNode>()
    val edges = ArrayList<FlowEdge>()
    val subgraphs = ArrayList<Subgraph>()
    val subStack = ArrayDeque<Subgraph>()

    fun ensureNode(rawToken: String): FlowNode? {
        val tok = rawToken.trim().trimEnd(';')
        if (tok.isEmpty()) return null
        val parsed = parseNodeSpec(tok, subStack.lastOrNull()?.id) ?: return null
        val existing = nodeMap[parsed.id]
        val merged = if (existing == null) parsed else FlowNode(
            id = parsed.id,
            label = if (parsed.label != parsed.id) parsed.label else existing.label,
            shape = if (parsed.shape != NodeShape.RECT || parsed.label != parsed.id) parsed.shape else existing.shape,
            subgraphId = existing.subgraphId ?: parsed.subgraphId,
        )
        nodeMap[parsed.id] = merged
        val curSub = subStack.lastOrNull()
        if (curSub != null && parsed.id !in curSub.nodeIds) curSub.nodeIds.add(parsed.id)
        return merged
    }

    val stmts = rawLines.flatMap { splitStatements(it) }
    for (stmt in stmts) {
        val s = stmt.trim()
        if (s.isEmpty() || s.startsWith("classDef ") || s.startsWith("class ") ||
            s.startsWith("style ") || s.startsWith("linkStyle ") || s.startsWith("click ") ||
            s.startsWith("direction ")
        ) continue

        if (s.startsWith("subgraph ", ignoreCase = true)) {
            val rest = s.substring(9).trim()
            val (sgId, sgTitle) = parseSubgraphHeader(rest, subgraphs.size)
            val sg = Subgraph(sgId, sgTitle)
            subgraphs.add(sg)
            subStack.addLast(sg)
            continue
        }
        if (s.equals("end", ignoreCase = true)) {
            if (subStack.isNotEmpty()) subStack.removeLast()
            continue
        }

        val chain = splitEdgeChain(s)
        if (chain.size > 1) {
            for (i in 0 until chain.size - 1) {
                val seg = chain[i]
                val next = chain[i + 1]
                val leftTokens = splitAmpersand(seg.nodeExpr)
                val rightTokens = splitAmpersand(next.nodeExpr)
                val leftNodes = leftTokens.mapNotNull { ensureNode(it) }
                val rightNodes = rightTokens.mapNotNull { ensureNode(it) }
                for (ln in leftNodes) {
                    for (rn in rightNodes) {
                        edges.add(FlowEdge(ln.id, rn.id, next.edgeLabel, next.style, next.headEnd, next.headStart))
                    }
                }
            }
        } else {
            for (tok in splitAmpersand(s)) {
                ensureNode(tok)
            }
        }
    }
    if (nodeMap.isEmpty()) return null
    return MermaidDiagram.Flowchart(dir, nodeMap.values.toList(), edges, subgraphs)
}

private fun parseSubgraphHeader(rest: String, index: Int): Pair<String, String> {
    val openBracket = rest.indexOf('[')
    if (openBracket > 0 && rest.endsWith("]")) {
        val id = rest.substring(0, openBracket).trim()
        val title = cleanMermaidText(rest.substring(openBracket + 1, rest.length - 1))
        return id to title.ifEmpty { id }
    }
    val cleaned = cleanMermaidText(rest)
    val id = cleaned.ifEmpty { "subgraph_$index" }
    return id to id
}

private data class ChainLink(
    val nodeExpr: String,
    val style: EdgeStyle = EdgeStyle.SOLID,
    val headStart: ArrowHead = ArrowHead.NONE,
    val headEnd: ArrowHead = ArrowHead.ARROW,
    val edgeLabel: String = "",
)

private val EDGE_REGEX = Regex(
    """(?<op><--+>|<-+\.-+->|<==+>|--+>|--+o|--+x|---+|\.-+\.->|\.-+->|\.-+\.-|==+>|===+|--+\s+[^-|>\n]+\s+--+>|--+\s+[^-|>\n]+\s+---+|-\.\s+[^.\n]+\s+\.->|==\s+[^=\n]+\s+==>)(?:\|(?<pipe>[^|]*)\|)?"""
)

private fun splitEdgeChain(stmt: String): List<ChainLink> {
    val ops = ArrayList<Triple<IntRange, EdgeStyle, String>>()
    val headStarts = ArrayList<ArrowHead>()
    val headEnds = ArrayList<ArrowHead>()
    val matches = EDGE_REGEX.findAll(stmt).toList()
    for (m in matches) {
        if (!isAtDepthZero(stmt, m.range.first)) continue
        val opStr = m.groupValues.getOrNull(1) ?: continue
        val pipeLabel = cleanMermaidText(m.groupValues.getOrNull(2) ?: "")
        val style = when {
            opStr.contains('=') -> EdgeStyle.THICK
            opStr.contains('.') -> EdgeStyle.DOTTED
            else -> EdgeStyle.SOLID
        }
        val hStart = if (opStr.startsWith("<")) ArrowHead.ARROW else ArrowHead.NONE
        val hEnd = when {
            opStr.endsWith(">") -> ArrowHead.ARROW
            opStr.endsWith("o") -> ArrowHead.CIRCLE
            opStr.endsWith("x") -> ArrowHead.CROSS
            else -> ArrowHead.NONE
        }
        var inlineLabel = pipeLabel
        if (inlineLabel.isEmpty()) {
            val stripped = opStr.trimStart('<', '-', '.', '=').trimEnd('>', '-', '.', '=', 'o', 'x').trim()
            if (stripped.isNotEmpty() && !stripped.all { it == '-' || it == '.' || it == '=' }) {
                inlineLabel = cleanMermaidText(stripped)
            }
        }
        ops.add(Triple(m.range, style, inlineLabel))
        headStarts.add(hStart)
        headEnds.add(hEnd)
    }
    if (ops.isEmpty()) return listOf(ChainLink(stmt))

    val out = ArrayList<ChainLink>()
    out.add(ChainLink(stmt.substring(0, ops[0].first.first).trim()))
    for (i in ops.indices) {
        val start = ops[i].first.last + 1
        val end = if (i + 1 < ops.size) ops[i + 1].first.first else stmt.length
        val nodeExpr = stmt.substring(start, end).trim()
        out.add(ChainLink(nodeExpr, ops[i].second, headStarts[i], headEnds[i], ops[i].third))
    }
    return out
}

private fun isAtDepthZero(s: String, index: Int): Boolean {
    var paren = 0
    var bracket = 0
    var brace = 0
    var quote: Char? = null
    for (i in 0 until index) {
        val c = s[i]
        if (quote != null) {
            if (c == quote) quote = null
            continue
        }
        when (c) {
            '"', '\'' -> quote = c
            '(' -> paren++
            ')' -> if (paren > 0) paren--
            '[' -> bracket++
            ']' -> if (bracket > 0) bracket--
            '{' -> brace++
            '}' -> if (brace > 0) brace--
        }
    }
    return quote == null && paren == 0 && bracket == 0 && brace == 0
}

private fun splitStatements(line: String): List<String> {
    val out = ArrayList<String>()
    val cur = StringBuilder()
    var paren = 0; var bracket = 0; var brace = 0; var quote: Char? = null
    for (c in line) {
        if (quote != null) {
            cur.append(c)
            if (c == quote) quote = null
            continue
        }
        when (c) {
            '"', '\'' -> { quote = c; cur.append(c) }
            '(' -> { paren++; cur.append(c) }
            ')' -> { if (paren > 0) paren--; cur.append(c) }
            '[' -> { bracket++; cur.append(c) }
            ']' -> { if (bracket > 0) bracket--; cur.append(c) }
            '{' -> { brace++; cur.append(c) }
            '}' -> { if (brace > 0) brace--; cur.append(c) }
            ';' -> if (paren == 0 && bracket == 0 && brace == 0) {
                out.add(cur.toString())
                cur.setLength(0)
            } else cur.append(c)
            else -> cur.append(c)
        }
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
}

private fun splitAmpersand(expr: String): List<String> {
    val out = ArrayList<String>()
    val cur = StringBuilder()
    var paren = 0; var bracket = 0; var brace = 0; var quote: Char? = null
    for (c in expr) {
        if (quote != null) {
            cur.append(c)
            if (c == quote) quote = null
            continue
        }
        when (c) {
            '"', '\'' -> { quote = c; cur.append(c) }
            '(' -> { paren++; cur.append(c) }
            ')' -> { if (paren > 0) paren--; cur.append(c) }
            '[' -> { bracket++; cur.append(c) }
            ']' -> { if (bracket > 0) bracket--; cur.append(c) }
            '{' -> { brace++; cur.append(c) }
            '}' -> { if (brace > 0) brace--; cur.append(c) }
            '&' -> if (paren == 0 && bracket == 0 && brace == 0) {
                out.add(cur.toString().trim())
                cur.setLength(0)
            } else cur.append(c)
            else -> cur.append(c)
        }
    }
    if (cur.isNotEmpty()) out.add(cur.toString().trim())
    return out
}

private fun parseNodeSpec(token: String, subgraphId: String?): FlowNode? {
    var t = token.trim()

    val classIdx = t.indexOf(":::")
    if (classIdx > 0) t = t.substring(0, classIdx).trim()
    if (t.isEmpty()) return null

    val openers = setOf('[', '(', '{')
    val firstOpen = t.indexOfFirst { it in openers }
    if (firstOpen <= 0) {
        val cleanId = t.takeWhile { !it.isWhitespace() }
        return if (cleanId.isEmpty()) null else FlowNode(cleanId, cleanId, NodeShape.RECT, subgraphId)
    }
    val id = t.substring(0, firstOpen).trim()
    val shapePart = t.substring(firstOpen).trim()
    val (shape, rawLabel) = when {
        shapePart.startsWith("([") && shapePart.endsWith("])") -> NodeShape.STADIUM to shapePart.drop(2).dropLast(2)
        shapePart.startsWith("((") && shapePart.endsWith("))") -> NodeShape.CIRCLE to shapePart.drop(2).dropLast(2)
        shapePart.startsWith("[[") && shapePart.endsWith("]]") -> NodeShape.SUBROUTINE to shapePart.drop(2).dropLast(2)
        shapePart.startsWith("[(") && shapePart.endsWith(")]") -> NodeShape.DATABASE to shapePart.drop(2).dropLast(2)
        shapePart.startsWith("{{") && shapePart.endsWith("}}") -> NodeShape.HEXAGON to shapePart.drop(2).dropLast(2)
        shapePart.startsWith("(") && shapePart.endsWith(")") -> NodeShape.ROUND to shapePart.drop(1).dropLast(1)
        shapePart.startsWith("[") && shapePart.endsWith("]") -> NodeShape.RECT to shapePart.drop(1).dropLast(1)
        shapePart.startsWith("{") && shapePart.endsWith("}") -> NodeShape.DIAMOND to shapePart.drop(1).dropLast(1)
        else -> NodeShape.RECT to shapePart
    }
    val label = cleanMermaidText(rawLabel).ifEmpty { id }
    return FlowNode(id, label, shape, subgraphId)
}

private fun parseSequence(lines: List<String>): MermaidDiagram.Sequence? {
    val participants = LinkedHashMap<String, SeqParticipant>()
    val steps = ArrayList<SeqStep>()
    val blockStack = ArrayDeque<Pair<String, Int>>()

    fun ensureActor(idRaw: String): String {
        val id = idRaw.trim()
        if (id !in participants) participants[id] = SeqParticipant(id, id)
        return id
    }

    for (rawLine in lines) {
        val line = rawLine.trim().trimEnd(';')
        if (line.isEmpty() || line.startsWith("autonumber", true) || line.startsWith("title", true)) continue
        when {
            line.startsWith("participant ", true) || line.startsWith("actor ", true) -> {
                val rest = line.substringAfter(' ').trim()
                val asMatch = Regex("""^(.+?)\s+as\s+(.+)$""", RegexOption.IGNORE_CASE).find(rest)
                if (asMatch != null) {
                    val id = asMatch.groupValues[1].trim()
                    val label = cleanMermaidText(asMatch.groupValues[2])
                    participants[id] = SeqParticipant(id, label)
                } else {
                    ensureActor(rest)
                }
            }
            line.startsWith("note ", true) -> {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val targetPart = line.substring(5, colon).trim()
                    val text = cleanMermaidText(line.substring(colon + 1))
                    val actorNames = targetPart
                        .replace(Regex("^(over|left of|right of)\\s+", RegexOption.IGNORE_CASE), "")
                        .split(',')
                        .map { ensureActor(it) }
                    steps.add(SeqStep.Note(actorNames, text))
                }
            }
            line.startsWith("loop ", true) || line.startsWith("alt ", true) ||
                line.startsWith("opt ", true) || line.startsWith("par ", true) -> {
                blockStack.addLast(line to steps.size)
            }
            line.equals("end", true) -> {
                val popped = if (blockStack.isNotEmpty()) blockStack.removeLast() else null
                if (popped != null && steps.size > popped.second) {
                    steps.add(SeqStep.Block(popped.first, popped.second, steps.size - 1))
                }
            }
            line.startsWith("activate ", true) || line.startsWith("deactivate ", true) ||
                line.startsWith("else", true) -> Unit
            else -> {
                val m = Regex("""^([^-\s<]+)\s*(--?>>|--?>|<<?--?)\s*([+-]?)([^:\s]+)\s*:\s*(.*)$""").find(line)
                if (m != null) {
                    val from = ensureActor(m.groupValues[1])
                    val arrow = m.groupValues[2]
                    val to = ensureActor(m.groupValues[4])
                    val msg = cleanMermaidText(m.groupValues[5])
                    steps.add(SeqStep.Message(from, to, msg, dashed = arrow.startsWith("--")))
                }
            }
        }
    }
    if (participants.isEmpty()) return null
    return MermaidDiagram.Sequence(participants.values.toList(), steps)
}

private fun parsePie(header: String, lines: List<String>): MermaidDiagram.Pie? {
    var title: String? = null
    val titleMatch = Regex("""title\s+(.+)$""", RegexOption.IGNORE_CASE).find(header)
    if (titleMatch != null) title = cleanMermaidText(titleMatch.groupValues[1])
    val slices = ArrayList<PieSlice>()
    for (l in lines) {
        if (l.startsWith("title ", true)) {
            title = cleanMermaidText(l.substring(6))
            continue
        }
        val m = Regex("""^["']?([^"':]+)["']?\s*:\s*([0-9]+(?:\.[0-9]+)?)$""").find(l) ?: continue
        val v = m.groupValues[2].toFloatOrNull() ?: continue
        if (v > 0f) slices.add(PieSlice(cleanMermaidText(m.groupValues[1]), v))
    }
    if (slices.isEmpty()) return null
    return MermaidDiagram.Pie(title, slices)
}

private fun splitBracketList(inner: String): List<String> =
    inner.split(',').map { it.trim().trim('"', '\'').trim() }.filter { it.isNotEmpty() }

internal fun parseXyChartSpec(lines: List<String>): XyChartSpec? {
    var title: String? = null
    var yLabel: String? = null
    var yMin: Float? = null
    var yMax: Float? = null
    val xLabels = ArrayList<String>()
    val series = ArrayList<XySeriesSpec>()
    val bracketRe = Regex("""\[([^\]]*)\]""")
    val quoteRe = Regex(""""([^"]*)"""")
    val rangeRe = Regex("""(-?[0-9]*\.?[0-9]+)\s*-+>?\s*(-?[0-9]*\.?[0-9]+)""")

    for (raw in lines) {
        val l = raw.trim()
        if (l.isEmpty()) continue
        if (l.startsWith("title", ignoreCase = true)) {
            title = cleanMermaidText(l.removePrefix("title").trim())
            continue
        }
        if (l.startsWith("x-axis", ignoreCase = true)) {
            bracketRe.find(l)?.let { xLabels += splitBracketList(it.groupValues[1]) }
            continue
        }
        if (l.startsWith("y-axis", ignoreCase = true)) {
            quoteRe.find(l)?.let { yLabel = cleanMermaidText(it.groupValues[1]) }
            rangeRe.find(l)?.let {
                yMin = it.groupValues[1].toFloatOrNull()
                yMax = it.groupValues[2].toFloatOrNull()
            }
            continue
        }
        val type = when {
            l.startsWith("bar", ignoreCase = true) -> XySpecType.BAR
            l.startsWith("line", ignoreCase = true) -> XySpecType.LINE
            else -> continue
        }
        val bracket = bracketRe.find(l) ?: continue
        val values = bracket.groupValues[1].split(',').map { it.trim().toFloatOrNull() }
        if (values.isEmpty()) continue
        val name = quoteRe.find(l)?.let { cleanMermaidText(it.groupValues[1]) }
        series.add(XySeriesSpec(name, type, values))
    }
    if (series.isEmpty()) return null
    return XyChartSpec(title, xLabels, yLabel, yMin, yMax, series)
}

private fun parseXyChart(lines: List<String>): MermaidDiagram.XyChart? {
    val spec = parseXyChartSpec(lines) ?: return null
    val series = spec.series.map {
        XySeries(
            it.name,
            if (it.type == XySpecType.BAR) XySeriesType.BAR else XySeriesType.LINE,
            it.values,
        )
    }
    return MermaidDiagram.XyChart(spec.title, spec.xLabels, spec.yLabel, spec.yMin, spec.yMax, series)
}

private fun parseStateAsFlow(lines: List<String>): MermaidDiagram.Flowchart? {
    val nodeMap = LinkedHashMap<String, FlowNode>()
    val edges = ArrayList<FlowEdge>()
    var starCount = 0
    fun resolveState(tok: String, isSource: Boolean): String {
        val t = tok.trim()
        if (t == "[*]") {
            val id = if (isSource) "__start_${starCount++}" else "__end_${starCount++}"
            nodeMap[id] = FlowNode(id, "", if (isSource) NodeShape.START_DOT else NodeShape.END_DOT)
            return id
        }
        if (t !in nodeMap) nodeMap[t] = FlowNode(t, t, NodeShape.ROUND)
        return t
    }
    for (raw in lines) {
        val l = raw.trim()
        if (l.startsWith("state ", true) && l.contains(" as ", true)) {
            val m = Regex("""^state\s+"([^"]+)"\s+as\s+(\S+)""", RegexOption.IGNORE_CASE).find(l)
            if (m != null) {
                nodeMap[m.groupValues[2]] = FlowNode(m.groupValues[2], cleanMermaidText(m.groupValues[1]), NodeShape.ROUND)
            }
            continue
        }
        val m = Regex("""^(.+?)\s*-->\s*([^:]+?)(?::\s*(.+))?$""").find(l)
        if (m != null) {
            val f = resolveState(m.groupValues[1], isSource = true)
            val to = resolveState(m.groupValues[2], isSource = false)
            edges.add(FlowEdge(f, to, cleanMermaidText(m.groupValues[3])))
        }
    }
    if (nodeMap.isEmpty()) return null
    return MermaidDiagram.Flowchart(FlowDir.TD, nodeMap.values.toList(), edges, emptyList())
}

private fun parseClassAsFlow(lines: List<String>): MermaidDiagram.Flowchart? {
    val nodes = LinkedHashMap<String, FlowNode>()
    val edges = ArrayList<FlowEdge>()
    var currentClass: String? = null
    val memberBuf = HashMap<String, MutableList<String>>()
    for (raw in lines) {
        val l = raw.trim()
        if (currentClass != null) {
            if (l == "}") currentClass = null
            else if (l.isNotEmpty()) memberBuf.getOrPut(currentClass) { ArrayList() }.add(l)
            continue
        }
        val cMatch = Regex("""^class\s+(\S+)\s*\{?$""").find(l)
        if (cMatch != null) {
            val cname = cMatch.groupValues[1]
            if (!nodes.containsKey(cname)) nodes[cname] = FlowNode(cname, cname, NodeShape.RECT)
            if (l.endsWith("{")) currentClass = cname
            continue
        }
        val rel = Regex("""^(\S+)\s*([<|*.o-]+--[>|*.o-]+|[<|*.o-]+)\s*(\S+?)(?:\s*:\s*(.+))?$""").find(l)
        if (rel != null) {
            val a = rel.groupValues[1]; val b = rel.groupValues[3]
            if (!nodes.containsKey(a)) nodes[a] = FlowNode(a, a, NodeShape.RECT)
            if (!nodes.containsKey(b)) nodes[b] = FlowNode(b, b, NodeShape.RECT)
            val lbl = cleanMermaidText(rel.groupValues[4])
            val op = rel.groupValues[2]
            edges.add(FlowEdge(a, b, lbl, if (op.contains('.')) EdgeStyle.DOTTED else EdgeStyle.SOLID))
        }
    }
    memberBuf.forEach { (id, members) ->
        val txt = (listOf(id) + members.take(6)).joinToString("\n")
        nodes[id] = FlowNode(id, txt, NodeShape.RECT)
    }
    if (nodes.isEmpty()) return null
    return MermaidDiagram.Flowchart(FlowDir.TD, nodes.values.toList(), edges, emptyList())
}

private fun parseErAsFlow(lines: List<String>): MermaidDiagram.Flowchart? {
    val nodes = LinkedHashMap<String, FlowNode>()
    val edges = ArrayList<FlowEdge>()
    for (raw in lines) {
        val m = Regex("""^(\S+)\s+([|o}{]+--[|o}{]+)\s+(\S+)\s*:\s*(.+)$""").find(raw.trim()) ?: continue
        val a = m.groupValues[1]; val b = m.groupValues[3]
        if (!nodes.containsKey(a)) nodes[a] = FlowNode(a, a, NodeShape.RECT)
        if (!nodes.containsKey(b)) nodes[b] = FlowNode(b, b, NodeShape.RECT)
        edges.add(FlowEdge(a, b, cleanMermaidText(m.groupValues[4])))
    }
    if (nodes.isEmpty()) return null
    return MermaidDiagram.Flowchart(FlowDir.TD, nodes.values.toList(), edges, emptyList())
}
