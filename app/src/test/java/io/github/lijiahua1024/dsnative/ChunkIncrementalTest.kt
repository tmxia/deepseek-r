package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.chunkMarkdownText
import io.github.lijiahua1024.dsnative.ui.session.chunkMarkdownTextIncremental
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkIncrementalTest {

    private fun proseLines(n: Int): List<String> =
        (0 until n).map { "这是第 $it 行正文段落，包含若干中文与英文 mixed text 内容。" }

    @Test
    fun incrementalMatchesFullOnProgressiveAppend() {
        val lines = proseLines(900)
        var prevText = ""
        var prevChunks: List<String> = emptyList()
        // 按 60 行一批逐步追加，模拟流式纯追加；每一步增量结果必须与全量切段一致。
        for (end in 60..lines.size step 60) {
            val text = lines.subList(0, end).joinToString("\n")
            val full = chunkMarkdownText(text, 1000)
            val incr = chunkMarkdownTextIncremental(prevChunks, prevText, text, false, 1000).chunks
            assertEquals("第 $end 行增量与全量段数不一致", full.size, incr.size)
            assertEquals("第 $end 行增量与全量逐段不一致", full, incr)
            prevText = text
            prevChunks = incr
        }
    }

    @Test
    fun incrementalKeepsFenceWhole() {
        val prefix = proseLines(120).joinToString("\n")
        val code = buildString {
            append("```yaml\n")
            repeat(180) { append("line$it echo \"artifact-$it\"\n") }
            append("```\n")
        }
        val fullText = "$prefix\n\n$code"
        // 先跑到前缀阶段，再追加代码块。
        val prevChunks = chunkMarkdownText(prefix, 1000)
        val incr = chunkMarkdownTextIncremental(prevChunks, prefix, fullText, false, 1000).chunks
        val full = chunkMarkdownText(fullText, 1000)
        assertEquals(full, incr)
        val anchor = incr.indexOfFirst { it.contains("line0 ") }
        assertTrue(anchor >= 0)
        assertTrue("代码首尾应同块", incr[anchor].contains("line179 "))
    }

    @Test
    fun incrementalDoesNotSplitTable() {
        val prefix = proseLines(120).joinToString("\n")
        val table = buildString {
            append("| 公司 | 出货 | 备注 |\n")
            append("| --- | --- | --- |\n")
            repeat(25) { append("| 公司$it | $it GWh | 表格备注内容较长用于撑宽单元格宽度 |\n") }
        }
        val fullText = "$prefix\n\n$table"
        val prevChunks = chunkMarkdownText(prefix, 1000)
        val incr = chunkMarkdownTextIncremental(prevChunks, prefix, fullText, false, 1000).chunks
        val full = chunkMarkdownText(fullText, 1000)
        assertEquals(full, incr)
        val headerIdx = incr.indexOfFirst { it.contains("| --- |") }
        val tableLines = table.lineSequence().count { it.trimStart().startsWith("|") }
        val inChunk = incr[headerIdx].lineSequence().count { it.trimStart().startsWith("|") }
        assertEquals("表格全部行应在同一块", tableLines, inChunk)
    }

    @Test
    fun fallsBackToFullWhenNotPrefix() {
        val textA = proseLines(200).joinToString("\n")
        val textB = proseLines(200).joinToString("\n").replace("第 50 ", "第 50X ")
        val prevChunks = chunkMarkdownText(textA, 1000)
        val incr = chunkMarkdownTextIncremental(prevChunks, textA, textB, false, 1000).chunks
        assertEquals(chunkMarkdownText(textB, 1000), incr)
    }

    @Test
    fun fallsBackToFullWithSinglePreviousChunk() {
        val textA = proseLines(10).joinToString("\n")
        val textB = proseLines(120).joinToString("\n")
        val prevChunks = chunkMarkdownText(textA, 1000)
        assertEquals(1, prevChunks.size)
        val incr = chunkMarkdownTextIncremental(prevChunks, textA, textB, false, 1000).chunks
        assertEquals(chunkMarkdownText(textB, 1000), incr)
    }

    @Test
    fun incrementalPreservesAllLines() {
        val lines = proseLines(700)
        var prevText = ""
        var prevChunks: List<String> = emptyList()
        var lastText = ""
        for (end in 80..lines.size step 80) {
            val t = lines.subList(0, end).joinToString("\n")
            prevChunks = chunkMarkdownTextIncremental(prevChunks, prevText, t, false, 1000).chunks
            prevText = t
            lastText = t
        }
        val rebuilt = prevChunks.joinToString("\n")
        lastText.lineSequence().forEach { assertTrue("丢失内容: $it", rebuilt.contains(it)) }
    }
}
