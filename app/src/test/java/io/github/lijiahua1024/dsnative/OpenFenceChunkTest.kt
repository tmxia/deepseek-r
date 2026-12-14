package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.MathTokens
import io.github.lijiahua1024.dsnative.ui.session.splitMarkdownChunks
import io.github.lijiahua1024.dsnative.ui.session.tryBuildOpenFenceChunk
import org.commonmark.node.FencedCodeBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFenceChunkTest {

    private fun longPrefix(): String = buildString {
        append("# 修复后的完整脚本\n\n")
        repeat(3) { append("下面按之前指出的问题逐项给出修复说明，正文用于撑过四百字符阈值避免整体回落。\n\n") }
        append("1. 第一项安装依赖并更新软件源。\n")
        append("2. 第二项配置网关与防火墙规则。\n")
        append("3. 第三项启用相关服务并检查状态。\n")
        append("4. 第四项设置定时任务与日志归档。\n")
        append("5. 第五项验证结果并输出汇总报告。\n")
    }

    @Test
    fun openBacktickBuildsLightweightCodeBlock() {
        val raw = "```bash\necho a\necho b\n"
        val chunk = tryBuildOpenFenceChunk(raw)
        assertTrue("开放围栏应轻量构造代码块", chunk != null)
        val node = chunk!!.blocks.single() as FencedCodeBlock
        assertEquals("bash", node.info)
        assertTrue("literal 保留代码内容", node.literal!!.contains("echo a") && node.literal!!.contains("echo b"))
        assertEquals("轻量块不抽数学 token", MathTokens.Empty, chunk.tokens)
    }

    @Test
    fun openFenceLiteralIsExactBodyKeepingTrailingNewline() {
        val raw = "```bash\necho a\necho b\n"
        val chunk = tryBuildOpenFenceChunk(raw)!!
        val node = chunk.blocks.single() as FencedCodeBlock
        assertEquals("literal 应为去首行后的剩余原文，末尾换行保留", "echo a\necho b\n", node.literal)
    }

    @Test
    fun openFenceNoCodeBodyLiteralIsEmpty() {
        val chunk = tryBuildOpenFenceChunk("```bash")!!
        val node = chunk.blocks.single() as FencedCodeBlock
        assertEquals("仅围栏行无代码体时 literal 为空", "", node.literal)
    }

    @Test
    fun openTildeFenceBuildsCodeBlock() {
        val raw = "~~~python\nprint(1)\n"
        val chunk = tryBuildOpenFenceChunk(raw)
        assertTrue(chunk != null)
        val node = chunk!!.blocks.single() as FencedCodeBlock
        assertEquals("python", node.info)
        assertTrue(node.literal!!.contains("print(1)"))
    }

    @Test
    fun closedFenceReturnsNullFallsBackToParse() {
        val raw = "```bash\necho a\n```\n"
        assertNull("已闭合围栏必须回退完整 parse", tryBuildOpenFenceChunk(raw))
    }

    @Test
    fun nestedOrMultipleFencesReturnNull() {
        val raw = "```bash\n```\n```bash\ncode\n"
        assertNull("多道围栏（嵌套/重开）回退完整 parse", tryBuildOpenFenceChunk(raw))
    }

    @Test
    fun plainParagraphReturnsNull() {
        assertNull("普通段落不介入轻量构造", tryBuildOpenFenceChunk("这是一段普通正文，没有围栏。"))
    }

    @Test
    fun codeContainingBracketColonStillSplitsOpenTail() {
        val code = buildString { repeat(120) { append("opkg install luci-$it && arr[0]:=value\n") } }
        val text = longPrefix() + "\n```bash\n" + code
        val chunks = splitMarkdownChunks(text)
        assertEquals("代码内容含 ]: 不应阻断开放尾片分离", 2, chunks.size)
        assertTrue("末片以围栏起始行开头", chunks[1].trimStart().startsWith("```"))
        assertEquals("切片不得丢字符", text, chunks.joinToString(""))
    }

    @Test
    fun referenceDefinitionDoesNotBlockOpenTailSplit() {
        val code = buildString { repeat(120) { append("echo line $it\n") } }
        val text = longPrefix() + "\n\n[1]: https://example.com/ref\n\n```bash\n" + code
        val chunks = splitMarkdownChunks(text)
        assertEquals("含引用定义时开放尾片仍独立成片", 2, chunks.size)
        assertTrue("末片以围栏起始行开头", chunks[1].trimStart().startsWith("```"))
        assertTrue("引用定义保留在前缀片", chunks[0].contains("https://example.com/ref"))
        assertEquals("切片不得丢字符", text, chunks.joinToString(""))
    }
}
