package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Citation
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeAdjacentTextTest {

    private fun text(s: String, vararg urls: String, template: Boolean = false) =
        ReplyBlock.Text(
            text = s,
            citations = urls.map { Citation(url = it) },
            isTemplate = template,
        )

    @Test
    fun adjacentTextsAreMergedWithCitations() {
        val blocks = listOf(text("前一段", "u1"), text("后一段", "u2"))
        val merged = mergeAdjacentText(blocks)
        assertEquals(1, merged.size)
        val t = merged[0] as ReplyBlock.Text
        assertEquals("前一段后一段", t.text)
        assertEquals(listOf("u1", "u2"), t.citations.map { it.url })
    }

    @Test
    fun textSeparatedByThinkingIsNotMerged() {
        val blocks = listOf(
            text("前"),
            ReplyBlock.Thinking(thinking = "思考"),
            text("后"),
        )
        val merged = mergeAdjacentText(blocks)
        assertEquals(3, merged.size)
    }

    @Test
    fun textSeparatedByToolIsNotMerged() {
        val blocks = listOf(
            text("前"),
            ReplyBlock.Tool(buildJsonObject { put("type", "server_tool_use") }),
            text("后"),
        )
        val merged = mergeAdjacentText(blocks)
        assertEquals(3, merged.size)
    }

    @Test
    fun templateTextIsNotMergedWithBody() {
        val a = text("正文甲")
        val tpl = text("模板", template = true)
        assertEquals(2, mergeAdjacentText(listOf(a, tpl)).size)
        assertEquals(2, mergeAdjacentText(listOf(tpl, a)).size)
    }

    @Test
    fun splitTableRejoinsAndParsesComplete() {
        val tableLines = listOf(
            "| 公司 | 储能 | 毛利 | 逆变 | 逆毛利 | 盈利 |",
            "|---|---|---|---|---|---|",
            "| **阳光** | 第2 | 36.5% | 143GW | 34.66% | 高毛利 |",
            "| **比亚迪** | 第1 | 26.7% | 不适用 | — | 整合 |",
            "| **特斯拉** | 第1 | 31.4% | 不适用 | — | 硬件 |",
            "| **华为** | 第5 | 未披露 | 125GW | 未披露 | 架构 |",
            "| **宁德** | 第6 | 24% | 不适用 | — | 电芯 |",
            "| **Fluence** | 第10 | 4.9% | 不适用 | — | 承压 |",
        )
        // 模拟服务端把表格逐行拆进独立 text 块（块文本自带末尾换行）
        val blocks = tableLines.map { text("$it\n") }
        val merged = mergeAdjacentText(blocks)
        assertEquals(1, merged.size)

        val parser = Parser.builder()
            .extensions(listOf(TablesExtension.create()))
            .build()
        val doc = parser.parse((merged[0] as ReplyBlock.Text).text)
        var table: TableBlock? = null
        var cur = doc.firstChild
        while (cur != null) {
            if (cur is TableBlock) table = cur
            cur = cur.next
        }
        assertTrue("合并后必须解析出表格", table != null)

        var head = 0; var body = 0; var cols = 0
        var section = table!!.firstChild
        while (section != null) {
            var row = section.firstChild
            while (row != null) {
                if (row is org.commonmark.ext.gfm.tables.TableRow) {
                    var cells = 0
                    var cell = row.firstChild
                    while (cell != null) {
                        if (cell is org.commonmark.ext.gfm.tables.TableCell) cells++
                        cell = cell.next
                    }
                    cols = maxOf(cols, cells)
                    if (section is org.commonmark.ext.gfm.tables.TableHead) head++ else body++
                }
                row = row.next
            }
            section = section.next
        }
        assertEquals(1, head)
        assertEquals(6, body)
        assertEquals(6, cols)
    }
}
