package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.chunkMarkdownText
import org.junit.Assert.assertTrue
import org.junit.Test

class TableChunkProtectTest {

    private fun tableRow(name: String): String =
        "| $name | 143GW，S&P Global 全球第一，市占率 25.2% | 43GWh；Wood Mackenzie 集成商第2，Benchmark第3（9%） | 36.5%（同比-0.2pct）；15.1%（归母净利率） | 纯集成商中储能毛利率最高，但Q4骤降至拉低全年，备注内容较长用于撑满单元格宽度 |"

    @Test
    fun longTableIsNotSplitAcrossChunks() {
        val prefix = "前置正文铺垫内容，用于把切块阈值顶到表格中段。".repeat(120)
        val table = buildString {
            append("| 公司 | 逆变器出货/地位 | 储能系统出货/市占率 | 净利率 | 备注 |\n")
            append("| --- | --- | --- | --- | --- |\n")
            repeat(20) { append(tableRow("公司$it")).append('\n') }
        }
        val suffix = "结尾段落，补充说明。".repeat(40)
        val text = "$prefix\n\n$table\n\n$suffix"

        val chunks = chunkMarkdownText(text)
        println("chunks=${chunks.size}")
        chunks.forEachIndexed { i, c ->
            val tableLines = c.lineSequence().count { it.trimStart().startsWith("|") }
            println("chunk$i len=${c.length} tableLines=$tableLines")
        }

        val headerIdx = chunks.indexOfFirst { it.contains("| --- |") }
        assertTrue("应存在含表头分隔行的块", headerIdx >= 0)
        val headerChunk = chunks[headerIdx]
        val totalTableLines = table.lineSequence().count { it.trimStart().startsWith("|") }
        val inHeaderChunk = headerChunk.lineSequence().count { it.trimStart().startsWith("|") }
        assertTrue(
            "表格全部行应在含表头的同一块内：期望 $totalTableLines，实际 $inHeaderChunk",
            inHeaderChunk == totalTableLines,
        )
    }
}
