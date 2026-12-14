package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.ExtractedMathToken
import io.github.lijiahua1024.dsnative.ui.session.MathTokens
import io.github.lijiahua1024.dsnative.ui.session.MARKDOWN_DEPTH_LIMIT
import io.github.lijiahua1024.dsnative.ui.session.MARKDOWN_NODE_LIMIT
import io.github.lijiahua1024.dsnative.ui.session.countMarkdownNodes
import io.github.lijiahua1024.dsnative.ui.session.markdownNeedsFallback
import io.github.lijiahua1024.dsnative.ui.session.plainTextFallbackChunk
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownGuardFallbackTest {

    private val testParser: Parser = Parser.builder().build()

    // ---- 阈值判定纯函数 ----

    @Test
    fun limitsAtBoundDoNotFallback() {
        assertFalse("节点数等于上限不降级", markdownNeedsFallback(MARKDOWN_NODE_LIMIT, 1))
        assertFalse("深度等于上限不降级", markdownNeedsFallback(1, MARKDOWN_DEPTH_LIMIT))
        assertFalse("空 AST 不降级", markdownNeedsFallback(0, 0))
    }

    @Test
    fun overNodeLimitFallsBack() {
        assertTrue(markdownNeedsFallback(MARKDOWN_NODE_LIMIT + 1, 1))
    }

    @Test
    fun overDepthLimitFallsBack() {
        assertTrue(markdownNeedsFallback(1, MARKDOWN_DEPTH_LIMIT + 1))
    }

    // ---- 迭代计数 ----

    @Test
    fun countPlainParagraphNodes() {
        val doc = testParser.parse("一段普通正文。")
        val (nodes, depth) = countMarkdownNodes(doc)
        assertTrue("段落应含段落节点与文本节点，至少 2 个: $nodes", nodes >= 2)
        assertEquals("段落(1) + 文本叶(2) 深度为 2", 2, depth)
    }

    @Test
    fun countNestedQuoteDeeperThanFlat() {
        val flatDoc = testParser.parse("正文一\n\n正文二")
        val nestedDoc = testParser.parse("> > > 三层引用内的文字")
        val flat = countMarkdownNodes(flatDoc)
        val nested = countMarkdownNodes(nestedDoc)
        assertTrue("嵌套引用深度大于平排段落", nested.second > flat.second)
        assertTrue("三层引用深度至少 3", nested.second >= 3)
    }

    @Test
    fun countManyListItemNodes() {
        val doc = testParser.parse(buildString {
            repeat(50) { append("- 条目 $it\n") }
        })
        val (nodes, depth) = countMarkdownNodes(doc)
        assertTrue("50 个列表项节点数应明显大于 50", nodes > 50)
        assertTrue("列表嵌套深度有限: $depth", depth <= 4)
    }

    // ---- 降级块构造 ----

    @Test
    fun fallbackKeepsRawTextAndNewlines() {
        val raw = "第一段正文\n第二段仍保留换行\n**不解析的标记**"
        val chunk = plainTextFallbackChunk(raw, MathTokens.Empty)
        assertEquals("source 保留原文", raw, chunk.source)
        assertEquals("tokens 透传", MathTokens.Empty, chunk.tokens)
        val block = chunk.blocks.single()
        assertTrue("降级为单段落", block is Paragraph)
        val text = block.firstChild
        assertTrue("段落内为纯文本节点", text is Text)
        assertEquals("文本字面保留原文含换行", raw, (text as Text).literal)
    }

    @Test
    fun fallbackTokensArePassedThrough() {
        val tokens = mapOf(1 to ExtractedMathToken(1, "x", "x", isBlock = false))
        val chunk = plainTextFallbackChunk("x", MathTokens(tokens))
        assertEquals("降级仍携带数学 token", MathTokens(tokens), chunk.tokens)
    }
}
