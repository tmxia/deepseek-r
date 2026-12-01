package io.github.lijiahua1024.dsnative.ui.session

import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.Node
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableDescribeTest {

    private val parser = Parser.builder()
        .extensions(listOf(TablesExtension.create()))
        .build()

    private fun blocksOf(md: String): List<Node> {
        val doc = parser.parse(md)
        val out = ArrayList<Node>()
        var cur = doc.firstChild
        while (cur != null) { out.add(cur); cur = cur.next }
        return out
    }

    @Test
    fun completeTableIsDescribedWithRowsAndCols() {
        val md = """
            | 公司 | 储能 | 毛利 | 逆变 | 逆毛利 | 盈利 |
            |---|---|---|---|---|---|
            | **阳光** | 第2 | 36.5% | 143GW | 34.66% | 高毛利 |
            | **比亚迪** | 第1 | 26.7% | 不适用 | — | 整合 |
        """.trimIndent()
        val summary = describeBlocks(blocksOf(md))
        assertEquals("T[h1b2x6]", summary)
    }

    @Test
    fun degradedPipeLineIsParagraph() {
        val md = "| 企业 | 位次 |\n| 阳光 | 第1 |"
        val summary = describeBlocks(blocksOf(md))
        assertTrue("缺分隔行应退化为段落: $summary", summary.startsWith("P"))
    }
}
