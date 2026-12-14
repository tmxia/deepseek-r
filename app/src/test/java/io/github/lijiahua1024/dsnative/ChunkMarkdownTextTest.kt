package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.chunkMarkdownText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkMarkdownTextTest {

    @Test
    fun shortTextIsNotChunked() {
        val text = "短回复，不该被切。"
        assertEquals(listOf(text), chunkMarkdownText(text, 4000))
    }

    @Test
    fun longTextIsChunkedUnderBound() {
        val text = buildString {
            repeat(1200) { append("这是第 $it 行正文，用于测试超长正文切段逻辑。\n") }
        }
        val chunks = chunkMarkdownText(text, 4000)
        assertTrue("应切成多段", chunks.size > 1)
        // 每段不应超过目标太多（允许围栏补行带来的少量溢出）
        chunks.forEach { assertTrue("段落过长: ${it.length}", it.length < 4000 + 256) }
    }

    @Test
    fun codeFenceIsKeptWholeEvenWhenVeryLong() {
        // 超长代码块也整体保留在同一段内，不在围栏内部下刀切成多张代码卡片。
        val body = buildString {
            append("```bash\n")
            repeat(600) { append("line$it \"代码内容\"\n") }
            append("```\n")
            append("\n结尾段落。\n")
        }
        val chunks = chunkMarkdownText(body, 2000)
        val anchor = chunks.indexOfFirst { it.contains("line0 ") }
        assertTrue("应存在含代码首行的块", anchor >= 0)
        val anchorChunk = chunks[anchor]
        assertTrue("代码末行应与首行同块: $anchorChunk", anchorChunk.contains("line599 "))
        val fenceCount = anchorChunk.lineSequence().count { it.trimStart().startsWith("```") }
        assertEquals("同一块内只应有一对围栏", 2, fenceCount)
        val rebuilt = chunks.joinToString("\n")
        assertTrue(rebuilt.contains("line0 "))
        assertTrue(rebuilt.contains("line599 "))
    }

    @Test
    fun tildeFenceIsKeptWhole() {
        // 波浪号围栏同样整体保留，不被切段。
        val prefix = "前置正文内容铺垫，用于先把阈值顶到正文段。".repeat(60)
        val code = buildString {
            append("~~~bash\n")
            repeat(120) { append("echo \"t$it 内容\"\n") }
            append("~~~\n")
        }
        val text = "$prefix\n\n$code\n\n结尾段落。\n"
        val chunks = chunkMarkdownText(text, 1000)
        val anchor = chunks.indexOfFirst { it.contains("echo \"t0 ") }
        assertTrue("应存在含代码首行的块", anchor >= 0)
        assertTrue("代码末行应与首行同块: ${chunks[anchor]}", chunks[anchor].contains("echo \"t119 "))
    }

    @Test
    fun codeFenceIsNotSplitBelowOverflow() {
        // 前缀先把切块阈值顶过一次；随后一个中等长度代码块应整体保留在同一块内，
        // 不被从围栏内部切成多张代码卡片。
        val prefix = "前置正文内容铺垫，用于先把阈值顶到正文段。".repeat(60)
        val code = buildString {
            append("```bash\n")
            repeat(120) { append("echo \"step $it 内容\"\n") }
            append("```\n")
        }
        val text = "$prefix\n\n$code\n\n结尾段落。\n"
        val chunks = chunkMarkdownText(text, 1000)
        val anchor = chunks.indexOfFirst { it.contains("echo \"step 0 ") }
        assertTrue("应存在含代码首行的块", anchor >= 0)
        val anchorChunk = chunks[anchor]
        assertTrue("代码末行应与首行同块: $anchorChunk", anchorChunk.contains("echo \"step 119 "))
        val fenceCount = anchorChunk.lineSequence().count { it.trimStart().startsWith("```") }
        assertEquals("同一块内只应有一对围栏", 2, fenceCount)
        // 内容不丢
        val rebuilt = chunks.joinToString("\n")
        assertTrue(rebuilt.contains("echo \"step 0 "))
        assertTrue(rebuilt.contains("echo \"step 119 "))
    }

    @Test
    fun openFenceTailStaysSingleWholeChunk() {
        // 整片就是一道未闭合围栏（流式开放代码尾片）：快路径整体保留单段，内容不丢、不下刀。
        val body = buildString {
            append("```bash\n")
            repeat(600) { append("line$it \"代码内容\"\n") }
        }
        val chunks = chunkMarkdownText(body, 2000)
        assertEquals("开放围栏尾片应整体留在同一段", 1, chunks.size)
        val rebuilt = chunks[0]
        assertTrue(rebuilt.contains("line0 "))
        assertTrue(rebuilt.contains("line599 "))
        assertEquals(body.trim('\n'), rebuilt)
    }

    @Test
    fun chunkContentIsPreserved() {
        val lines = (0 until 900).map { "行$it 内容内容内容内容" }
        val text = lines.joinToString("\n")
        val chunks = chunkMarkdownText(text, 1000)
        val rebuilt = chunks.joinToString("\n")
        lines.forEach { assertTrue("丢失内容: $it", rebuilt.contains(it)) }
    }
}
