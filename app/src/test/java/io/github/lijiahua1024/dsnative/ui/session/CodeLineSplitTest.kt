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
    fun rangesMatchWholeSplitTextAndSpans() {
        val src = "hello\nworld\n"
        val styled = AnnotatedString(
            src,
            spanStyles = listOf(
                AnnotatedString.Range(item = SpanStyle(), start = 3, end = 7),
            ),
        )
        val byRange = codeLineRanges(src).map { styled.sliceCodeRange(it.first, it.last) }
        val byWhole = styled.splitCodeLines()
        assertEquals(byWhole.size, byRange.size)
        byWhole.forEachIndexed { i, whole ->
            assertEquals(whole.text, byRange[i].text)
            assertEquals(whole.spanStyles, byRange[i].spanStyles)
        }
        assertEquals(src, byRange.joinToString("\n") { it.text })
    }
}
