package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.FALLBACK_BOLD_EMPHASIS_RE
import io.github.lijiahua1024.dsnative.ui.session.FALLBACK_ITALIC_EMPHASIS_RE
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CommonMark flanking 规则会把紧贴标点开头/结尾的加粗（`**75%**`、`**-0.8**`、`**(备注)**`）判为不可闭合，
 * 整段降为普通 Text；文本层容错正则需二次闭合这些漏网标记，避免字面星号裸露。
 */
class FallbackBoldEmphasisTest {

    private val parser = Parser.builder().build()

    @Test
    fun punctuationWrappedBoldIsFallbackClosed() {
        // 图1样本：闭前是标点 %、后接汉字，commonmark 判不可闭合，整段降为普通 Text。
        val doc = parser.parse("DS部门以约**75%**的营收占比")
        val text = doc.firstChild?.firstChild as? Text
        requireNotNull(text) { "应降级为单个普通 Text 节点" }
        assertTrue("literal 应残留裸 **", text.literal.contains("**"))

        val m = FALLBACK_BOLD_EMPHASIS_RE.find(text.literal)
        requireNotNull(m) { "容错正则应命中漏网加粗" }
        assertEquals("75%", m.groupValues[1])
        val stripped = FALLBACK_BOLD_EMPHASIS_RE.replace(text.literal, "$1")
        assertFalse("去标记后不应残留 **", stripped.contains("**"))
        assertEquals("DS部门以约75%的营收占比", stripped)
    }

    @Test
    fun fallbackCoversDashAndParen() {
        assertEquals("-0.8", FALLBACK_BOLD_EMPHASIS_RE.find("失败**-0.8**亿")!!.groupValues[1])
        assertEquals("(内部)", FALLBACK_BOLD_EMPHASIS_RE.find("备注**(内部)**信息")!!.groupValues[1])
        assertEquals("106.5", FALLBACK_BOLD_EMPHASIS_RE.find("利润**106.5**亿")!!.groupValues[1])
    }

    @Test
    fun doesNotMatchPlainAsteriskAsMultiplication() {
        // 两侧带空格的单星号是乘号，不是强调；正则不得命中。
        assertFalse(FALLBACK_BOLD_EMPHASIS_RE.containsMatchIn("a * b 乘号与 100% 普通文本"))
        assertFalse(FALLBACK_BOLD_EMPHASIS_RE.containsMatchIn("没有星号的普通一段文字"))
    }

    @Test
    fun multiplePairsAreEachClosed() {
        val groups = FALLBACK_BOLD_EMPHASIS_RE.findAll("**A**和**B**两对").map { it.groupValues[1] }.toList()
        assertEquals(listOf("A", "B"), groups)
    }

    @Test
    fun normalBoldIsParsedByAstAndDoesNotReachFallback() {
        // 数字/汉字结尾的加粗 commonmark 正常识别为 StrongEmphasis，不进入文本兜底路径。
        val doc = parser.parse("价格**99元**起")
        var strong: StrongEmphasis? = null
        var child = doc.firstChild?.firstChild
        while (child != null) {
            if (child is StrongEmphasis) strong = child
            child = child.next
        }
        requireNotNull(strong) { "应被 AST 识别为 StrongEmphasis" }
        assertEquals("99元", (strong.firstChild as Text).literal)
        assertNull(FALLBACK_BOLD_EMPHASIS_RE.find("价格99元起"))
    }

    @Test
    fun italicFallbackClosesPunctuationWrapped() {
        assertEquals("75%", FALLBACK_ITALIC_EMPHASIS_RE.find("占比*75%*而已")!!.groupValues[1])
        assertEquals("(内部)", FALLBACK_ITALIC_EMPHASIS_RE.find("备注*(内部)*信息")!!.groupValues[1])
        assertEquals("2026-12-16", FALLBACK_ITALIC_EMPHASIS_RE.find("日期*2026-12-16*记录")!!.groupValues[1])
        assertEquals("好", FALLBACK_ITALIC_EMPHASIS_RE.find("他说*好*的")!!.groupValues[1])
    }

    @Test
    fun italicDoesNotMatchMultiplication() {
        // 两侧带空格的单星号是乘号，不是强调；正则不得命中。
        assertFalse(FALLBACK_ITALIC_EMPHASIS_RE.containsMatchIn("a * b 乘号"))
        assertFalse(FALLBACK_ITALIC_EMPHASIS_RE.containsMatchIn("3 * 4 * 5 连乘"))
        assertFalse(FALLBACK_ITALIC_EMPHASIS_RE.containsMatchIn("100% * 折扣"))
    }

    @Test
    fun italicDoesNotTouchDoubleAsterisk() {
        // `**` 两半由粗体正则先切走；单星正则后顾/前瞻不应误命中。
        assertFalse(FALLBACK_ITALIC_EMPHASIS_RE.containsMatchIn("***粗***"))
    }

    @Test
    fun boldCoversRemainingPunctuationEdges() {
        assertEquals("OK?", FALLBACK_BOLD_EMPHASIS_RE.find("问号**OK?**尾")!!.groupValues[1])
        assertEquals("note:", FALLBACK_BOLD_EMPHASIS_RE.find("冒号**note:**尾")!!.groupValues[1])
        assertEquals("a,b", FALLBACK_BOLD_EMPHASIS_RE.find("逗号**a,b**尾")!!.groupValues[1])
        assertEquals("x/", FALLBACK_BOLD_EMPHASIS_RE.find("结尾**x/**斜")!!.groupValues[1])
        assertEquals("(x)", FALLBACK_BOLD_EMPHASIS_RE.find("括号**(x)**头")!!.groupValues[1])
        assertEquals("-x", FALLBACK_BOLD_EMPHASIS_RE.find("负号**-x**尾")!!.groupValues[1])
    }
}
