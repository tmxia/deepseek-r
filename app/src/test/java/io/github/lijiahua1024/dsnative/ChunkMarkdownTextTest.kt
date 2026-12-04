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
    fun codeFenceIsClosedAndReopened() {
        val body = buildString {
            append("```kotlin\n")
            repeat(600) { append("val v$it = \"第 $it 行代码内容\"\n") }
            append("```\n")
            append("\n结尾段落。\n")
        }
        val chunks = chunkMarkdownText(body, 2000)
        assertTrue(chunks.size > 1)
        chunks.forEach { chunk ->
            val fenceCount = chunk.lineSequence().count { it.trimStart().startsWith("```") }
            assertEquals("每段围栏必须成对: $chunk", 0, fenceCount % 2)
        }
        // 内容不丢：所有原始代码行都能在某个段落中找到
        val joined = chunks.joinToString("\n")
        assertTrue(joined.contains("val v0 = "))
        assertTrue(joined.contains("val v599 = "))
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
    fun chunkContentIsPreserved() {
        val lines = (0 until 900).map { "行$it 内容内容内容内容" }
        val text = lines.joinToString("\n")
        val chunks = chunkMarkdownText(text, 1000)
        val rebuilt = chunks.joinToString("\n")
        lines.forEach { assertTrue("丢失内容: $it", rebuilt.contains(it)) }
    }
}
