package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.splitMarkdownChunks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitOpenChunkTest {

    @Test
    fun openFenceTailIsSeparateChunk() {
        val prefix = "前置正文内容用于撑过四百字符阈值，避免整体回落成单一片段。".repeat(20)
        val openCode = "```bash\n" + "echo line\n".repeat(40)
        val text = "$prefix\n\n$openCode"
        val chunks = splitMarkdownChunks(text)
        assertEquals("未闭合围栏应把开放尾部独立成末片", 2, chunks.size)
        assertTrue("前缀片保留闭合正文", chunks[0].contains("前置正文"))
        assertTrue("末片以围栏起始行开头", chunks[1].trimStart().startsWith("```"))
        assertEquals("切片不得丢字符", text, chunks.joinToString(""))
    }

    @Test
    fun closedFenceStaysInSingleChunk() {
        val prefix = "前置正文铺垫内容，用于把切块阈值顶到围栏之前。".repeat(30)
        val code = "```bash\necho hi\n```\n"
        val suffix = "结尾段落补充说明内容，接续在闭合围栏之后。".repeat(20)
        val text = "$prefix\n\n$code\n$suffix"
        val chunks = splitMarkdownChunks(text)
        val fenceChunks = chunks.filter { it.contains("```") }
        assertEquals("闭合围栏的起止标记必须留在同一片内", 1, fenceChunks.size)
        assertEquals("切片不得丢字符", text, chunks.joinToString(""))
    }

    @Test
    fun openMathTailIsSeparateChunk() {
        val prefix = "正文铺垫内容用于越过短文整体回落阈值。".repeat(30)
        val math = "$$\n" + "x + y\n".repeat(20)
        val text = "$prefix\n\n$math"
        val chunks = splitMarkdownChunks(text)
        assertEquals("未闭合公式应独立成末片", 2, chunks.size)
        assertTrue("末片以公式起始行开头", chunks[1].trimStart().startsWith("$$"))
        assertEquals("切片不得丢字符", text, chunks.joinToString(""))
    }
}
