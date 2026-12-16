package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mermaid 布局与 Canvas 绘制层：与 app MermaidBlock.kt 布局/绘制段同口径，跨端 Compose
 * DrawScope/geometry/text API。输入为 [MermaidParser] 解析结果，输出 [MeasuredMermaidDiagram]
 * （尺寸 + 绘制闭包）；Composable 装配随后续批次接入。
 */

internal data class MermaidPalette(
    val nodeFill: Color,
    val nodeStroke: Color,
    val text: Color,
    val edge: Color,
    val edgeLabelBg: Color,
    val clusterFill: Color,
    val clusterStroke: Color,
    val clusterText: Color,
    val actorLine: Color,
    val noteFill: Color,
    val noteStroke: Color,
    val startEndDot: Color,
)

internal fun mermaidPalette(dark: Boolean): MermaidPalette = if (!dark) {
    MermaidPalette(
        nodeFill = Color(0xFFECECFF),
        nodeStroke = Color(0xFF9370DB),
        text = Color(0xFF333333),
        edge = Color(0xFF333333),
        edgeLabelBg = Color(0xE6E8E8E8),
        clusterFill = Color(0xFFFFFFDE),
        clusterStroke = Color(0xFFAAAA33),
        clusterText = Color(0xFF333333),
        actorLine = Color(0xFF999999),
        noteFill = Color(0xFFFFF5AD),
        noteStroke = Color(0xFFAAAA33),
        startEndDot = Color(0xFF333333),
    )
} else {
    MermaidPalette(
        nodeFill = Color(0xFF2B2A42),
        nodeStroke = Color(0xFF8D7CE0),
        text = Color(0xFFE6E6EE),
        edge = Color(0xFFB4B7C5),
        edgeLabelBg = Color(0xE6262730),
        clusterFill = Color(0xFF272722),
        clusterStroke = Color(0xFF6B6B38),
        clusterText = Color(0xFFE6E6EE),
        actorLine = Color(0xFF7B7F8D),
        noteFill = Color(0xFF353322),
        noteStroke = Color(0xFF807B40),
        startEndDot = Color(0xFFE6E6EE),
    )
}

internal data class MeasuredMermaidDiagram(
    val widthPx: Float,
    val heightPx: Float,
    val draw: DrawScope.() -> Unit,
)

internal fun layoutMermaidDiagram(
    diagram: MermaidDiagram,
    palette: MermaidPalette,
    measurer: TextMeasurer,
    density: Density,
    fontFamily: FontFamily,
): MeasuredMermaidDiagram = when (diagram) {
    is MermaidDiagram.Flowchart -> layoutFlowchart(diagram, palette, measurer, density, fontFamily)
    is MermaidDiagram.Sequence -> layoutSequence(diagram, palette, measurer, density, fontFamily)
    is MermaidDiagram.Pie -> layoutPie(diagram, palette, measurer, density, fontFamily)
    is MermaidDiagram.XyChart -> layoutXyChart(diagram, palette, measurer, density, fontFamily)
}

internal data class EdgeCurve(
    val p1: Offset,
    val p2: Offset,
    val ctrl1: Offset,
    val ctrl2: Offset,
    val labelCenter: Offset,
)

private fun computeEdgeAnchors(
    from: Rect,
    to: Rect,
    isHorizontal: Boolean,
    d: Float,
    selfLoop: Boolean,
): EdgeCurve {
    if (selfLoop) {
        val p1 = Offset(from.right, from.center.y - 6f * d)
        val p2 = Offset(from.right, from.center.y + 6f * d)
        val ctrl1 = Offset(from.right + 36f * d, from.top - 10f * d)
        val ctrl2 = Offset(from.right + 36f * d, from.bottom + 10f * d)
        return EdgeCurve(p1, p2, ctrl1, ctrl2, Offset(from.right + 28f * d, from.center.y))
    }
    if (isHorizontal) {
        val forward = to.center.x >= from.center.x
        val p1 = if (forward) Offset(from.right, from.center.y) else Offset(from.left, from.center.y)
        val p2 = if (forward) Offset(to.left, to.center.y) else Offset(to.right, to.center.y)
        val dx = (p2.x - p1.x) * 0.45f
        val ctrl1 = Offset(p1.x + dx, p1.y)
        val ctrl2 = Offset(p2.x - dx, p2.y)
        val mid = cubicPoint(p1, ctrl1, ctrl2, p2, 0.5f)
        return EdgeCurve(p1, p2, ctrl1, ctrl2, mid)
    } else {
        val forward = to.center.y >= from.center.y
        val p1 = if (forward) Offset(from.center.x, from.bottom) else Offset(from.center.x, from.top)
        val p2 = if (forward) Offset(to.center.x, to.top) else Offset(to.center.x, to.bottom)
        val dy = (p2.y - p1.y) * 0.45f
        val ctrl1 = Offset(p1.x, p1.y + dy)
        val ctrl2 = Offset(p2.x, p2.y - dy)
        val mid = cubicPoint(p1, ctrl1, ctrl2, p2, 0.5f)
        return EdgeCurve(p1, p2, ctrl1, ctrl2, mid)
    }
}

private fun cubicPoint(p0: Offset, p1: Offset, p2: Offset, p3: Offset, t: Float): Offset {
    val u = 1f - t
    val tt = t * t
    val uu = u * u
    val uuu = uu * u
    val ttt = tt * t
    return Offset(
        uuu * p0.x + 3f * uu * t * p1.x + 3f * u * tt * p2.x + ttt * p3.x,
        uuu * p0.y + 3f * uu * t * p1.y + 3f * u * tt * p2.y + ttt * p3.y,
    )
}

private fun DrawScope.drawArrowHead(tip: Offset, tailDir: Offset, color: Color, sizePx: Float) {
    val angle = atan2((tip.y - tailDir.y).toDouble(), (tip.x - tailDir.x).toDouble())
    val spread = 0.48
    val pA = Offset(
        (tip.x - sizePx * cos(angle - spread)).toFloat(),
        (tip.y - sizePx * sin(angle - spread)).toFloat(),
    )
    val pB = Offset(
        (tip.x - sizePx * cos(angle + spread)).toFloat(),
        (tip.y - sizePx * sin(angle + spread)).toFloat(),
    )
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(pA.x, pA.y)
        lineTo(pB.x, pB.y)
        close()
    }
    drawPath(path, color = color, style = Fill)
}

private fun DrawScope.drawFlowNodeShape(shape: NodeShape, r: Rect, p: MermaidPalette, d: Float) {
    val strokeW = 1.2f * d
    when (shape) {
        NodeShape.START_DOT -> {
            drawCircle(p.startEndDot, radius = min(r.width, r.height) * 0.42f, center = r.center)
        }
        NodeShape.END_DOT -> {
            val rad = min(r.width, r.height) * 0.46f
            drawCircle(p.startEndDot, radius = rad, center = r.center, style = Stroke(width = 1.5f * d))
            drawCircle(p.startEndDot, radius = rad * 0.6f, center = r.center)
        }
        NodeShape.RECT, NodeShape.SUBROUTINE -> {
            drawRect(p.nodeFill, topLeft = r.topLeft, size = r.size)
            drawRect(p.nodeStroke, topLeft = r.topLeft, size = r.size, style = Stroke(width = strokeW))
            if (shape == NodeShape.SUBROUTINE) {
                val inset = 6f * d
                drawLine(p.nodeStroke, Offset(r.left + inset, r.top), Offset(r.left + inset, r.bottom), strokeWidth = strokeW)
                drawLine(p.nodeStroke, Offset(r.right - inset, r.top), Offset(r.right - inset, r.bottom), strokeWidth = strokeW)
            }
        }
        NodeShape.ROUND, NodeShape.STADIUM -> {
            val rad = if (shape == NodeShape.STADIUM) r.height * 0.5f else 6f * d
            drawRoundRect(p.nodeFill, topLeft = r.topLeft, size = r.size, cornerRadius = CornerRadius(rad, rad))
            drawRoundRect(p.nodeStroke, topLeft = r.topLeft, size = r.size, cornerRadius = CornerRadius(rad, rad), style = Stroke(width = strokeW))
        }
        NodeShape.CIRCLE -> {
            val rad = min(r.width, r.height) * 0.5f
            drawCircle(p.nodeFill, radius = rad, center = r.center)
            drawCircle(p.nodeStroke, radius = rad, center = r.center, style = Stroke(width = strokeW))
        }
        NodeShape.DIAMOND -> {
            val path = Path().apply {
                moveTo(r.center.x, r.top)
                lineTo(r.right, r.center.y)
                lineTo(r.center.x, r.bottom)
                lineTo(r.left, r.center.y)
                close()
            }
            drawPath(path, p.nodeFill, style = Fill)
            drawPath(path, p.nodeStroke, style = Stroke(width = strokeW, join = StrokeJoin.Miter))
        }
        NodeShape.HEXAGON -> {
            val dx = min(r.width * 0.16f, 14f * d)
            val path = Path().apply {
                moveTo(r.left + dx, r.top)
                lineTo(r.right - dx, r.top)
                lineTo(r.right, r.center.y)
                lineTo(r.right - dx, r.bottom)
                lineTo(r.left + dx, r.bottom)
                lineTo(r.left, r.center.y)
                close()
            }
            drawPath(path, p.nodeFill, style = Fill)
            drawPath(path, p.nodeStroke, style = Stroke(width = strokeW))
        }
        NodeShape.DATABASE -> {
            val ry = min(r.height * 0.16f, 8f * d)
            drawRoundRect(p.nodeFill, topLeft = r.topLeft, size = r.size, cornerRadius = CornerRadius(r.width * 0.5f, ry))
            drawRoundRect(p.nodeStroke, topLeft = r.topLeft, size = r.size, cornerRadius = CornerRadius(r.width * 0.5f, ry), style = Stroke(width = strokeW))
            drawOval(p.nodeFill, topLeft = r.topLeft, size = Size(r.width, ry * 2f))
            drawOval(p.nodeStroke, topLeft = r.topLeft, size = Size(r.width, ry * 2f), style = Stroke(width = strokeW))
        }
    }
}

private fun layoutFlowchart(
    flow: MermaidDiagram.Flowchart,
    p: MermaidPalette,
    measurer: TextMeasurer,
    density: Density,
    fontFamily: FontFamily,
): MeasuredMermaidDiagram {
    val d = density.density
    val pxPerSp = d * density.fontScale
    val textStyle = TextStyle(color = p.text, fontSize = 14.sp, lineHeight = 18.sp, fontFamily = fontFamily)
    val edgeTextStyle = TextStyle(color = p.text, fontSize = 12.sp, lineHeight = 15.sp, fontFamily = fontFamily)
    val clusterTitleStyle = TextStyle(color = p.clusterText, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = fontFamily)

    val textLayouts = HashMap<String, TextLayoutResult>()
    val nodeSize = HashMap<String, Pair<Float, Float>>()
    for (n in flow.nodes) {
        if (n.shape == NodeShape.START_DOT || n.shape == NodeShape.END_DOT) {
            nodeSize[n.id] = 20f * d to 20f * d
            continue
        }
        val tl = measurer.measure(
            text = AnnotatedString(n.label),
            style = textStyle,
            constraints = Constraints(maxWidth = (180f * d).roundToInt()),
        )
        textLayouts[n.id] = tl
        val padH = when (n.shape) {
            NodeShape.DIAMOND -> 28f * d
            NodeShape.CIRCLE -> 20f * d
            NodeShape.STADIUM, NodeShape.HEXAGON -> 22f * d
            else -> 16f * d
        }
        val padV = when (n.shape) {
            NodeShape.DIAMOND -> 22f * d
            NodeShape.CIRCLE -> 20f * d
            else -> 11f * d
        }
        var w = tl.size.width + padH * 2
        var h = tl.size.height + padV * 2
        if (n.shape == NodeShape.CIRCLE) {
            val side = max(w, h)
            w = side; h = side
        } else if (n.shape == NodeShape.DIAMOND) {
            w = max(w, h * 1.25f)
            h = max(h, w * 0.72f)
        }
        nodeSize[n.id] = max(56f * d, w) to max(34f * d, h)
    }

    val edgeLayouts = flow.edges.map { e ->
        if (e.label.isBlank()) null
        else measurer.measure(
            AnnotatedString(e.label),
            style = edgeTextStyle,
            constraints = Constraints(maxWidth = (130f * d).roundToInt()),
        )
    }

    val adj = HashMap<String, MutableList<String>>()
    val inDeg = HashMap<String, Int>()
    for (n in flow.nodes) {
        adj[n.id] = ArrayList()
        inDeg[n.id] = 0
    }

    val visitState = HashMap<String, Int>()
    val dagEdges = ArrayList<FlowEdge>()
    val rawAdj = HashMap<String, MutableList<FlowEdge>>()
    for (e in flow.edges) rawAdj.getOrPut(e.from) { ArrayList() }.add(e)
    fun dfs(u: String) {
        visitState[u] = 1
        for (e in rawAdj[u].orEmpty()) {
            when (visitState[e.to] ?: 0) {
                0 -> { dagEdges.add(e); dfs(e.to) }
                2 -> dagEdges.add(e)
                else -> Unit
            }
        }
        visitState[u] = 2
    }
    for (n in flow.nodes) if ((visitState[n.id] ?: 0) == 0) dfs(n.id)

    for (e in dagEdges) {
        adj.getOrPut(e.from) { ArrayList() }.add(e.to)
        inDeg[e.to] = (inDeg[e.to] ?: 0) + 1
    }
    val rank = HashMap<String, Int>()
    val queue = ArrayDeque<String>()
    for (n in flow.nodes) {
        if ((inDeg[n.id] ?: 0) == 0) {
            rank[n.id] = 0
            queue.addLast(n.id)
        }
    }
    while (queue.isNotEmpty()) {
        val u = queue.removeFirst()
        val rU = rank[u] ?: 0
        for (v in adj[u].orEmpty()) {
            rank[v] = max(rank[v] ?: 0, rU + 1)
            val rem = (inDeg[v] ?: 1) - 1
            inDeg[v] = rem
            if (rem <= 0) queue.addLast(v)
        }
    }
    for (n in flow.nodes) if (n.id !in rank) rank[n.id] = 0

    val maxRank = rank.values.maxOrNull() ?: 0
    val layerBuckets = Array(maxRank + 1) { ArrayList<FlowNode>() }
    for (n in flow.nodes) layerBuckets[rank[n.id] ?: 0].add(n)

    val posInLayer = HashMap<String, Float>()
    fun refreshPositions() {
        for (l in layerBuckets) l.forEachIndexed { idx, node -> posInLayer[node.id] = idx.toFloat() }
    }
    refreshPositions()
    val preds = HashMap<String, MutableList<String>>()
    for (e in dagEdges) preds.getOrPut(e.to) { ArrayList() }.add(e.from)
    repeat(2) {
        for (r in 1..maxRank) {
            layerBuckets[r].sortBy { node ->
                val ps = preds[node.id].orEmpty()
                if (ps.isEmpty()) posInLayer[node.id] ?: 0f
                else ps.mapNotNull { posInLayer[it] }.average().toFloat()
            }
            refreshPositions()
        }
        for (r in maxRank - 1 downTo 0) {
            layerBuckets[r].sortBy { node ->
                val ss = adj[node.id].orEmpty()
                if (ss.isEmpty()) posInLayer[node.id] ?: 0f
                else ss.mapNotNull { posInLayer[it] }.average().toFloat()
            }
            refreshPositions()
        }
    }

    val isHorizontal = flow.dir == FlowDir.LR || flow.dir == FlowDir.RL
    val reversed = flow.dir == FlowDir.BT || flow.dir == FlowDir.RL
    val orderedLayers = if (reversed) layerBuckets.reversedArray() else layerBuckets

    val crossGap = 24f * d
    val mainGap = 42f * d
    val edgeLabelExtraGap = 18f * d
    val outerPad = 18f * d
    val hasSubgraphs = flow.subgraphs.isNotEmpty()
    val sgTopPad = if (hasSubgraphs) 28f * d else 0f

    val layerMainSizes = FloatArray(orderedLayers.size) { r ->
        val bucket = orderedLayers[r]
        if (bucket.isEmpty()) 0f
        else bucket.maxOf { n ->
            val (w, h) = nodeSize[n.id]!!
            if (isHorizontal) w else h
        }
    }
    val layerCrossTotals = FloatArray(orderedLayers.size) { r ->
        val bucket = orderedLayers[r]
        if (bucket.isEmpty()) 0f
        else bucket.sumOf { n ->
            val (w, h) = nodeSize[n.id]!!
            (if (isHorizontal) h else w).toDouble()
        }.toFloat() + max(0, bucket.size - 1) * crossGap
    }
    val maxCross = layerCrossTotals.maxOrNull() ?: 0f

    val layerOffsets = FloatArray(orderedLayers.size)
    var curMain = outerPad + sgTopPad
    for (r in orderedLayers.indices) {
        layerOffsets[r] = curMain
        val hasLabelsOnGap = flow.edges.withIndex().any { (idx, e) ->
            edgeLayouts[idx] != null && rank[e.from] != rank[e.to]
        }
        curMain += layerMainSizes[r] + mainGap + (if (hasLabelsOnGap) edgeLabelExtraGap else 0f)
    }
    val totalMain = (curMain - mainGap - (if (flow.edges.any { it.label.isNotBlank() }) edgeLabelExtraGap else 0f)) + outerPad
    val totalCross = maxCross + outerPad * 2 + (if (hasSubgraphs) 16f * d else 0f)

    val nodeRects = HashMap<String, Rect>()
    for (r in orderedLayers.indices) {
        val bucket = orderedLayers[r]
        val startCross = (totalCross - layerCrossTotals[r]) * 0.5f
        var curC = startCross
        for (n in bucket) {
            val (w, h) = nodeSize[n.id]!!
            val rect = if (isHorizontal) {
                val x = layerOffsets[r] + (layerMainSizes[r] - w) * 0.5f
                val y = curC
                curC += h + crossGap
                Rect(x, y, x + w, y + h)
            } else {
                val x = curC
                val y = layerOffsets[r] + (layerMainSizes[r] - h) * 0.5f
                curC += w + crossGap
                Rect(x, y, x + w, y + h)
            }
            nodeRects[n.id] = rect
        }
    }

    val canvasW = if (isHorizontal) totalMain else totalCross
    val canvasH = if (isHorizontal) totalCross else totalMain

    val sgRects = flow.subgraphs.mapNotNull { sg ->
        val rects = sg.nodeIds.mapNotNull { nodeRects[it] }
        if (rects.isEmpty()) null else {
            val l = rects.minOf { it.left } - 12f * d
            val t = rects.minOf { it.top } - 28f * d
            val r = rects.maxOf { it.right } + 12f * d
            val b = rects.maxOf { it.bottom } + 12f * d
            val tl = measurer.measure(AnnotatedString(sg.title), style = clusterTitleStyle)
            val minR = max(r, l + tl.size.width + 24f * d)
            Triple(Rect(l, t, minR, b), tl, sg)
        }
    }

    return MeasuredMermaidDiagram(
        widthPx = canvasW + (if (hasSubgraphs) 12f * d else 0f),
        heightPx = canvasH,
    ) {
        for ((rect, tl, _) in sgRects) {
            drawRoundRect(
                color = p.clusterFill,
                topLeft = rect.topLeft,
                size = rect.size,
                cornerRadius = CornerRadius(6f * d, 6f * d),
            )
            drawRoundRect(
                color = p.clusterStroke,
                topLeft = rect.topLeft,
                size = rect.size,
                cornerRadius = CornerRadius(6f * d, 6f * d),
                style = Stroke(width = 1.1f * d),
            )
            drawText(tl, topLeft = Offset(rect.left + (rect.width - tl.size.width) * 0.5f, rect.top + 6f * d))
        }

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)
        flow.edges.forEachIndexed { idx, edge ->
            val fromR = nodeRects[edge.from] ?: return@forEachIndexed
            val toR = nodeRects[edge.to] ?: return@forEachIndexed
            val (p1, p2, ctrl1, ctrl2, labelPos) = computeEdgeAnchors(fromR, toR, isHorizontal, d, edge.from == edge.to)
            val strokeW = when (edge.style) {
                EdgeStyle.THICK -> 2.6f * d
                else -> 1.4f * d
            }
            val effect = if (edge.style == EdgeStyle.DOTTED) dashEffect else null
            if (edge.from == edge.to) {
                val loopPath = Path().apply {
                    moveTo(p1.x, p1.y)
                    cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, p2.x, p2.y)
                }
                drawPath(loopPath, color = p.edge, style = Stroke(width = strokeW, pathEffect = effect, cap = StrokeCap.Round))
            } else {
                val edgePath = Path().apply {
                    moveTo(p1.x, p1.y)
                    cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, p2.x, p2.y)
                }
                drawPath(edgePath, color = p.edge, style = Stroke(width = strokeW, pathEffect = effect, cap = StrokeCap.Round))
            }

            if (edge.headEnd == ArrowHead.ARROW) {
                drawArrowHead(tip = p2, tailDir = ctrl2, color = p.edge, sizePx = 7.5f * d)
            } else if (edge.headEnd == ArrowHead.CIRCLE) {
                drawCircle(p.edge, radius = 3.5f * d, center = p2, style = Stroke(width = 1.4f * d))
            }
            if (edge.headStart == ArrowHead.ARROW) {
                drawArrowHead(tip = p1, tailDir = ctrl1, color = p.edge, sizePx = 7.5f * d)
            }

            val tl = edgeLayouts[idx]
            if (tl != null) {
                val lw = tl.size.width + 10f * d
                val lh = tl.size.height + 4f * d
                drawRoundRect(
                    color = p.edgeLabelBg,
                    topLeft = Offset(labelPos.x - lw * 0.5f, labelPos.y - lh * 0.5f),
                    size = Size(lw, lh),
                    cornerRadius = CornerRadius(4f * d, 4f * d),
                )
                drawText(
                    tl,
                    topLeft = Offset(labelPos.x - tl.size.width * 0.5f, labelPos.y - tl.size.height * 0.5f),
                )
            }
        }

        for (n in flow.nodes) {
            val rect = nodeRects[n.id] ?: continue
            drawFlowNodeShape(n.shape, rect, p, d)
            textLayouts[n.id]?.let { tl ->
                drawText(
                    textLayoutResult = tl,
                    topLeft = Offset(
                        rect.center.x - tl.size.width * 0.5f,
                        rect.center.y - tl.size.height * 0.5f,
                    ),
                )
            }
        }
    }
}

private fun layoutSequence(
    seq: MermaidDiagram.Sequence,
    p: MermaidPalette,
    measurer: TextMeasurer,
    density: Density,
    fontFamily: FontFamily,
): MeasuredMermaidDiagram {
    val d = density.density
    val actorStyle = TextStyle(color = p.text, fontSize = 13.5f.sp, fontWeight = FontWeight.Medium, fontFamily = fontFamily)
    val msgStyle = TextStyle(color = p.text, fontSize = 12.5f.sp, fontFamily = fontFamily)
    val pad = 16f * d
    val actorLayouts = seq.participants.map {
        measurer.measure(AnnotatedString(it.label), style = actorStyle, constraints = Constraints(maxWidth = (120f * d).roundToInt()))
    }
    val actorWidths = actorLayouts.map { max(68f * d, it.size.width + 24f * d) }
    val actorBoxH = max(36f * d, (actorLayouts.maxOfOrNull { it.size.height } ?: 0) + 16f * d)
    val actorGap = 24f * d
    val actorCentersX = HashMap<String, Float>()
    var cx = pad
    seq.participants.forEachIndexed { idx, part ->
        val w = actorWidths[idx]
        actorCentersX[part.id] = cx + w * 0.5f
        cx += w + actorGap
    }
    val totalW = cx - actorGap + pad

    val stepSpacing = 44f * d
    val msgCount = seq.steps.count { it !is SeqStep.Block }.coerceAtLeast(1)
    val firstStepY = pad + actorBoxH + 26f * d
    val bottomActorsY = firstStepY + msgCount * stepSpacing + 12f * d
    val totalH = bottomActorsY + actorBoxH + pad

    val stepLayouts = seq.steps.map { step ->
        when (step) {
            is SeqStep.Message -> measurer.measure(AnnotatedString(step.text), style = msgStyle)
            is SeqStep.Note -> measurer.measure(AnnotatedString(step.text), style = msgStyle, constraints = Constraints(maxWidth = (140f * d).roundToInt()))
            is SeqStep.Block -> measurer.measure(AnnotatedString(step.label), style = msgStyle)
        }
    }

    return MeasuredMermaidDiagram(totalW, totalH) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f * d, 4f * d), 0f)

        seq.participants.forEach { part ->
            val x = actorCentersX[part.id] ?: return@forEach
            drawLine(
                color = p.actorLine,
                start = Offset(x, pad + actorBoxH),
                end = Offset(x, bottomActorsY),
                strokeWidth = 1.2f * d,
            )
        }

        seq.participants.forEachIndexed { idx, part ->
            val xCenter = actorCentersX[part.id] ?: return@forEachIndexed
            val w = actorWidths[idx]
            val tl = actorLayouts[idx]
            for (topY in listOf(pad, bottomActorsY)) {
                val rect = Rect(xCenter - w * 0.5f, topY, xCenter + w * 0.5f, topY + actorBoxH)
                drawRoundRect(p.nodeFill, rect.topLeft, rect.size, CornerRadius(4f * d, 4f * d))
                drawRoundRect(p.nodeStroke, rect.topLeft, rect.size, CornerRadius(4f * d, 4f * d), style = Stroke(1.2f * d))
                drawText(tl, topLeft = Offset(xCenter - tl.size.width * 0.5f, topY + (actorBoxH - tl.size.height) * 0.5f))
            }
        }

        var row = 0
        seq.steps.forEachIndexed { idx, step ->
            when (step) {
                is SeqStep.Message -> {
                    val y = firstStepY + row * stepSpacing
                    row++
                    val x1 = actorCentersX[step.from] ?: pad
                    val x2 = actorCentersX[step.to] ?: pad
                    val tl = stepLayouts[idx]
                    if (step.from == step.to) {
                        val loop = Path().apply {
                            moveTo(x1, y)
                            lineTo(x1 + 32f * d, y)
                            lineTo(x1 + 32f * d, y + 20f * d)
                            lineTo(x1, y + 20f * d)
                        }
                        drawPath(loop, p.edge, style = Stroke(1.4f * d, pathEffect = if (step.dashed) dash else null))
                        drawArrowHead(Offset(x1, y + 20f * d), Offset(x1 + 20f * d, y + 20f * d), p.edge, 7f * d)
                        drawText(tl, topLeft = Offset(x1 + 36f * d, y + 2f * d))
                    } else {
                        drawLine(
                            color = p.edge,
                            start = Offset(x1, y),
                            end = Offset(x2, y),
                            strokeWidth = 1.4f * d,
                            pathEffect = if (step.dashed) dash else null,
                        )
                        drawArrowHead(Offset(x2, y), Offset(x1, y), p.edge, 7.5f * d)
                        val midX = (x1 + x2) * 0.5f
                        drawText(tl, topLeft = Offset(midX - tl.size.width * 0.5f, y - tl.size.height - 4f * d))
                    }
                }
                is SeqStep.Note -> {
                    val y = firstStepY + row * stepSpacing
                    row++
                    val tl = stepLayouts[idx]
                    val cxNote = step.actors.mapNotNull { actorCentersX[it] }.average().toFloat()
                    val nw = max(72f * d, tl.size.width + 18f * d)
                    val nh = tl.size.height + 12f * d
                    val rect = Rect(cxNote - nw * 0.5f, y - nh * 0.5f, cxNote + nw * 0.5f, y + nh * 0.5f)
                    drawRect(p.noteFill, rect.topLeft, rect.size)
                    drawRect(p.noteStroke, rect.topLeft, rect.size, style = Stroke(1f * d))
                    drawText(tl, topLeft = Offset(cxNote - tl.size.width * 0.5f, rect.top + 6f * d))
                }
                is SeqStep.Block -> Unit
            }
        }
    }
}

private fun layoutPie(
    pie: MermaidDiagram.Pie,
    p: MermaidPalette,
    measurer: TextMeasurer,
    density: Density,
    fontFamily: FontFamily,
): MeasuredMermaidDiagram {
    val d = density.density
    val colors = listOf(
        Color(0xFFECECFF),
        Color(0xFFFFFFDE),
        Color(0xFFE5F6FF),
        Color(0xFFFFE4E1),
        Color(0xFFE8F5E9),
        Color(0xFFF3E5F5),
    )
    val total = pie.slices.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(1f)
    val legendLayouts = pie.slices.map { s ->
        val pct = ((s.value / total) * 100f).roundToInt()
        measurer.measure(AnnotatedString("${s.label} ($pct%)"), TextStyle(color = p.text, fontSize = 12.5f.sp, fontFamily = fontFamily))
    }
    val pad = 16f * d
    val radius = 78f * d
    val legendW = (legendLayouts.maxOfOrNull { it.size.width } ?: 0) + 28f * d
    val legendH = legendLayouts.sumOf { it.size.height + (8f * d).roundToInt() }.toFloat()
    val bodyH = max(radius * 2f, legendH)
    val bodyW = radius * 2 + 24f * d + legendW
    val titleLayout = pie.title?.let {
        measurer.measure(
            AnnotatedString(it),
            TextStyle(color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = fontFamily),
            constraints = Constraints(maxWidth = bodyW.roundToInt()),
        )
    }
    val titleH = titleLayout?.let { it.size.height + 14f * d } ?: 0f
    val totalW = pad * 2 + bodyW
    val totalH = pad * 2 + titleH + bodyH

    return MeasuredMermaidDiagram(totalW, totalH) {
        titleLayout?.let { tl ->
            drawText(tl, topLeft = Offset((totalW - tl.size.width) * 0.5f, pad))
        }
        val center = Offset(pad + radius, pad + titleH + bodyH * 0.5f)
        var startDeg = -90f
        pie.slices.forEachIndexed { idx, slice ->
            val sweep = (slice.value / total) * 360f
            val fill = colors[idx % colors.size]
            drawArc(
                color = fill,
                startAngle = startDeg,
                sweepAngle = sweep,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
            )
            drawArc(
                color = p.nodeStroke,
                startAngle = startDeg,
                sweepAngle = sweep,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(1.2f * d),
            )
            startDeg += sweep
        }
        var ly = pad + titleH + (bodyH - legendH) * 0.5f
        val lx = pad + radius * 2 + 24f * d
        legendLayouts.forEachIndexed { idx, tl ->
            val swatch = colors[idx % colors.size]
            val boxSz = 12f * d
            drawRect(swatch, topLeft = Offset(lx, ly + (tl.size.height - boxSz) * 0.5f), size = Size(boxSz, boxSz))
            drawRect(p.nodeStroke, topLeft = Offset(lx, ly + (tl.size.height - boxSz) * 0.5f), size = Size(boxSz, boxSz), style = Stroke(1f * d))
            drawText(tl, topLeft = Offset(lx + boxSz + 8f * d, ly))
            ly += tl.size.height + 8f * d
        }
    }
}

private fun formatTick(v: Float): String =
    if (v % 1f == 0f) v.toInt().toString() else "%.1f".format(v)

private fun layoutXyChart(
    chart: MermaidDiagram.XyChart,
    p: MermaidPalette,
    measurer: TextMeasurer,
    density: Density,
    fontFamily: FontFamily,
): MeasuredMermaidDiagram {
    val d = density.density
    val pad = 16f * d
    val leftPad = 46f * d
    val rightPad = 12f * d
    val bottomPad = 30f * d
    val plotH = 190f * d

    val nCat = max(
        chart.xLabels.size,
        chart.series.maxOfOrNull { it.values.size } ?: 0,
    ).coerceAtLeast(1)
    val labels = (0 until nCat).map { i ->
        chart.xLabels.getOrNull(i) ?: (i + 1).toString()
    }

    val dataPoints = chart.series.flatMap { it.values }.filterNotNull()
    val dataMin = dataPoints.minOrNull() ?: 0f
    val dataMax = dataPoints.maxOrNull() ?: 1f
    val yMin = chart.yMin ?: minOf(0f, dataMin)
    val yMax = chart.yMax ?: when {
        dataMax > 0f -> (dataMax * 1.15f).coerceAtLeast(dataMax + 1f)
        else -> maxOf(0f, dataMax + 1f)
    }
    val span = (yMax - yMin).coerceAtLeast(0.0001f)

    val titleStyle = TextStyle(color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = fontFamily)
    val axisStyle = TextStyle(color = p.edge, fontSize = 11.sp, fontFamily = fontFamily)
    val labelStyle = TextStyle(color = p.text, fontSize = 11.sp, fontFamily = fontFamily)

    val labelLayouts = labels.map { lab ->
        measurer.measure(AnnotatedString(lab), labelStyle)
    }
    val maxLabelW = (labelLayouts.maxOfOrNull { it.size.width } ?: 0).toFloat()
    val slotW = max(64f * d, maxLabelW + 16f * d)

    val plotW = nCat * slotW
    val baseW = pad * 2 + leftPad + rightPad + plotW
    val titleLayout = chart.title?.let {
        measurer.measure(
            AnnotatedString(it), titleStyle,
            constraints = Constraints(maxWidth = plotW.roundToInt()),
        )
    }

    val legendItems = chart.series.mapIndexedNotNull { idx, s ->
        if (s.name.isNullOrBlank()) null else s.name to idx
    }
    val legendLayouts = legendItems.map { (name, _) ->
        name to measurer.measure(AnnotatedString(name), axisStyle)
    }
    val legendLineH = legendLayouts.maxOfOrNull { it.second.size.height } ?: 0
    val legendRows: List<List<Int>> = buildList {
        var cur = mutableListOf<Int>()
        var curW = 0f
        legendLayouts.forEachIndexed { li, (_, tl) ->
            val itemW = 10f * d + 6f * d + tl.size.width + 16f * d
            if (cur.isNotEmpty() && curW + itemW > plotW) {
                add(cur)
                cur = mutableListOf()
                curW = 0f
            }
            cur.add(li)
            curW += itemW
        }
        if (cur.isNotEmpty()) add(cur)
    }
    val legendH = if (legendRows.isEmpty()) 0f else
        legendRows.size * legendLineH + (legendRows.size - 1) * 6f * d

    val titleH = titleLayout?.let { it.size.height + 10f * d } ?: 0f
    val yLabelH = if (chart.yLabel != null) 16f * d else 0f
    val topPad = titleH + yLabelH + legendH
    val totalW = baseW
    val totalH = pad * 2 + topPad + plotH + bottomPad

    fun yToPy(v: Float): Float = pad + topPad + plotH * (1f - (v - yMin) / span)
    val baselineY = yToPy(0f.coerceIn(yMin, yMax))

    val tickCount = 4
    val tickValues = (0..tickCount).map { yMin + span * it / tickCount }
    val tickLayouts = tickValues.map { v ->
        measurer.measure(AnnotatedString(formatTick(v)), axisStyle)
    }

    val seriesColors = listOf(
        Color(0xFF3E8EF7), Color(0xFF9370DB), Color(0xFF26A69A),
        Color(0xFFF2994A), Color(0xFFE573A8), Color(0xFFC9A227),
        Color(0xFF4CAF50), Color(0xFF5C6BC0),
    )
    val negativeBarColor = Color(0xFFE57373)
    fun seriesColor(i: Int) = seriesColors[i % seriesColors.size]

    val yLabelLayout = chart.yLabel?.let {
        measurer.measure(AnnotatedString(it), axisStyle)
    }

    return MeasuredMermaidDiagram(totalW, totalH) {
        titleLayout?.let { tl ->
            drawText(tl, topLeft = Offset((totalW - tl.size.width) * 0.5f, pad))
        }
        yLabelLayout?.let { ylTl ->
            drawText(ylTl, topLeft = Offset(pad + leftPad, pad + titleH))
        }

        val plotTop = pad + topPad
        val plotLeft = pad + leftPad

        tickValues.forEachIndexed { i, v ->
            val y = yToPy(v)
            drawLine(
                color = p.clusterStroke.copy(alpha = 0.25f),
                start = Offset(plotLeft, y),
                end = Offset(plotLeft + plotW, y),
                strokeWidth = 1f * d,
            )
            val tl = tickLayouts[i]
            drawText(tl, topLeft = Offset(plotLeft - tl.size.width - 6f * d, y - tl.size.height * 0.5f))
        }
        drawLine(
            color = p.edge,
            start = Offset(plotLeft, plotTop + plotH),
            end = Offset(plotLeft + plotW, plotTop + plotH),
            strokeWidth = 1.2f * d,
        )

        val slot = plotW / nCat
        val barIndexed = chart.series.mapIndexedNotNull { idx, s ->
            if (s.type == XySeriesType.BAR) idx to s else null
        }
        val barsPerGroup = barIndexed.size.coerceAtLeast(1)
        val groupPad = slot * 0.14f
        val barW = (slot - groupPad * 2f) / barsPerGroup
        barIndexed.forEachIndexed { si, (idx, series) ->
            val vals = series.values.filterNotNull()
            val bMin = vals.minOrNull() ?: yMin
            val bMax = vals.maxOrNull() ?: yMax
            val squeezed = vals.isNotEmpty() && vals.all { it >= 0f } &&
                yMax > 0f && bMax < yMax * 0.15f && (bMax - bMin) > 0.0001f
            val bSpan = (bMax - bMin).coerceAtLeast(0.0001f)
            fun barToPy(v: Float): Float {
                val y = if (squeezed) {
                    val inner = 0.08f
                    val t = ((v - bMin) / bSpan).coerceIn(0f, 1f)
                    plotTop + plotH * (1f - inner - t * (1f - 2 * inner))
                } else {
                    yToPy(maxOf(v, yMin))
                }
                return y.coerceIn(plotTop, plotTop + plotH)
            }
            series.values.forEachIndexed { ci, v ->
                if (v == null) return@forEachIndexed
                val stroke = when {
                    v < 0f -> negativeBarColor
                    barIndexed.size == 1 -> seriesColors[ci % seriesColors.size]
                    else -> seriesColor(idx)
                }
                val fill = stroke.copy(alpha = 0.25f)
                val cx = plotLeft + slot * ci
                val bx = cx + groupPad + si * barW
                val vPy = barToPy(v)
                val barTop = minOf(vPy, baselineY)
                val barH = (maxOf(vPy, baselineY) - barTop).coerceAtLeast(1f * d)
                drawRect(fill, topLeft = Offset(bx, barTop), size = Size(barW * 0.92f, barH))
                drawRect(stroke, topLeft = Offset(bx, barTop), size = Size(barW * 0.92f, barH), style = Stroke(1f * d))
            }
        }

        val lineIndexed = chart.series.mapIndexedNotNull { idx, s ->
            if (s.type == XySeriesType.LINE) idx to s else null
        }
        lineIndexed.forEachIndexed { _, (idx, series) ->
            val stroke = seriesColor(idx)
            val lineVals = series.values.filterNotNull()
            val overAxis = lineVals.any { it < yMin || it > yMax }
            val lMin = lineVals.minOrNull() ?: yMin
            val lMax = lineVals.maxOrNull() ?: yMax
            val lSpan = (lMax - lMin).coerceAtLeast(0.0001f)
            fun lineToPy(v: Float): Float {
                val y = if (overAxis) {
                    val inner = 0.08f
                    val t = ((v - lMin) / lSpan).coerceIn(0f, 1f)
                    plotTop + plotH * (1f - inner - t * (1f - 2 * inner))
                } else {
                    yToPy(v)
                }
                return y.coerceIn(plotTop, plotTop + plotH)
            }
            val pts = series.values.mapIndexedNotNull { ci, v ->
                if (v == null) null else ci to
                    Offset(plotLeft + slot * ci + slot * 0.5f, lineToPy(v))
            }
            for (k in 1 until pts.size) {
                if (pts[k].first - pts[k - 1].first != 1) continue
                drawLine(
                    color = stroke, start = pts[k - 1].second, end = pts[k].second,
                    strokeWidth = 2f * d, cap = StrokeCap.Round,
                )
            }
            pts.forEach { (_, pt) -> drawCircle(color = stroke, radius = 3.5f * d, center = pt) }
        }

        labelLayouts.forEachIndexed { ci, tl ->
            val cx = plotLeft + slot * ci + slot * 0.5f
            drawText(tl, topLeft = Offset(cx - tl.size.width * 0.5f, plotTop + plotH + 8f * d))
        }

        if (legendRows.isNotEmpty()) {
            var ly = pad + titleH + yLabelH
            legendRows.forEach { row ->
                var lx = plotLeft
                row.forEach { li ->
                    val (name, idx) = legendItems[li]
                    val tl = legendLayouts[li].second
                    val color = seriesColor(idx)
                    val sw = 10f * d
                    drawRect(color, topLeft = Offset(lx, ly + (tl.size.height - sw) * 0.5f), size = Size(sw, sw))
                    drawText(tl, topLeft = Offset(lx + sw + 6f * d, ly))
                    lx += sw + 6f * d + tl.size.width + 16f * d
                }
                ly += legendLineH + 6f * d
            }
        }
    }
}
