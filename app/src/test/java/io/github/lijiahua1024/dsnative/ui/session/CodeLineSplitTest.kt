package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class CodeLineSplitTest {

    @Test
    fun splitsLinesIncludingEmpty() {
        val src = "a\n\nb"
        val out = AnnotatedString(src).splitCodeLines()
        assertEquals(3, out.size)
        assertEquals("a", out[0].text)
        assertEquals("", out[1].text)
        assertEquals("b", out[2].text)
        assertEquals(src, out.joinToString("\n") { it.text })
    }

    @Test
    fun trailingNewlineYieldsEmptyLastLine() {
        val src = "x\n"
        val out = AnnotatedString(src).splitCodeLines()
        assertEquals(2, out.size)
        assertEquals("x", out[0].text)
        assertEquals("", out[1].text)
    }

    @Test
    fun spansAreClampedAndOffsetPerLine() {
        val src = "hello\nworld"
        val styled = AnnotatedString(
            src,
            spanStyles = listOf(
                AnnotatedString.Range(item = SpanStyle(), start = 3, end = 7),
            ),
        )
        val out = styled.splitCodeLines()
        assertEquals(2, out.size)
        // 第一行 "hello"：起点全局 0，span 原 [3,5) 保持 [3,5)
        val s0 = out[0].spanStyles
        assertEquals(1, s0.size)
        assertEquals(3, s0[0].start)
        assertEquals(5, s0[0].end)
        // 第二行 "world"：起点全局 6，span 原 [6,7) 平移到 [0,1)
        val s1 = out[1].spanStyles
        assertEquals(1, s1.size)
        assertEquals(0, s1[0].start)
        assertEquals(1, s1[0].end)
    }

    @Test
    fun chunksGroupByChunkSizeWithContinuousNumbers() {
        val lines = AnnotatedString((1..20).joinToString("\n")).splitCodeLines()
        val chunks = buildFullscreenCodeChunks(lines, 16)
        assertEquals(2, chunks.size)
        assertEquals((1..16).joinToString("\n"), chunks[0].numbers)
        assertEquals((17..20).joinToString("\n"), chunks[1].numbers)
        assertEquals(16, chunks[0].code.text.split('\n').size)
        assertEquals(4, chunks[1].code.text.split('\n').size)
    }

    @Test
    fun codeTextRejoinsWithNewlinesAndEmptySpace() {
        val lines = AnnotatedString("a\n\nb").splitCodeLines()
        val chunks = buildFullscreenCodeChunks(lines, 16)
        assertEquals(1, chunks.size)
        // 空行占位为单个空格，行间补 \n，与逐行渲染口径一致。
        assertEquals("a\n \nb", chunks[0].code.text)
        assertEquals("1\n2\n3", chunks[0].numbers)
    }

    @Test
    fun spansSurviveChunkMergeWithOffsetShift() {
        val styled = AnnotatedString(
            "hello\nworld",
            spanStyles = listOf(
                AnnotatedString.Range(item = SpanStyle(), start = 3, end = 7),
            ),
        )
        val lines = styled.splitCodeLines()
        val chunks = buildFullscreenCodeChunks(lines, 16)
        assertEquals(1, chunks.size)
        val spans = chunks[0].code.spanStyles
        // 第一行 [3,5) 保持；第二行 [0,1) 经 \n 平移到 [6,7)。
        assertEquals(2, spans.size)
        assertEquals(3, spans[0].start)
        assertEquals(5, spans[0].end)
        assertEquals(6, spans[1].start)
        assertEquals(7, spans[1].end)
    }

    @Test
    fun directChunksMatchTwoStage() {
        val samples = listOf(
            (1..20).joinToString("\n"),
            "a\n\nb",
            "x\n",
            "single",
            "l1\nl2\nl3\nl4\nl5\nl6\nl7\nl8",
        )
        for (src in samples) {
            val twoStage = buildFullscreenCodeChunks(AnnotatedString(src).splitCodeLines(), 16)
            val direct = buildFullscreenCodeChunksDirect(AnnotatedString(src), 16)
            assertEquals(twoStage.size, direct.size)
            twoStage.forEachIndexed { i, expected ->
                assertEquals(expected.numbers, direct[i].numbers)
                assertEquals(expected.code.text, direct[i].code.text)
                assertEquals(
                    expected.code.spanStyles.map { it.start to it.end to it.item },
                    direct[i].code.spanStyles.map { it.start to it.end to it.item },
                )
            }
        }
    }

    @Test
    fun directChunksGroupByChunkSizeWithContinuousNumbers() {
        val chunks = buildFullscreenCodeChunksDirect(
            AnnotatedString((1..20).joinToString("\n")), 16,
        )
        assertEquals(2, chunks.size)
        assertEquals((1..16).joinToString("\n"), chunks[0].numbers)
        assertEquals((17..20).joinToString("\n"), chunks[1].numbers)
        assertEquals(16, chunks[0].code.text.split('\n').size)
        assertEquals(4, chunks[1].code.text.split('\n').size)
    }

    @Test
    fun directEmptyLineReplacedBySpace() {
        val chunks = buildFullscreenCodeChunksDirect(AnnotatedString("a\n\nb"), 16)
        assertEquals(1, chunks.size)
        assertEquals("a\n \nb", chunks[0].code.text)
        assertEquals("1\n2\n3", chunks[0].numbers)
    }
}
