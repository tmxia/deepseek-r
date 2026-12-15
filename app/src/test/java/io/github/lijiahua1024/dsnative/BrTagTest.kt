package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.breakBrTags
import io.github.lijiahua1024.dsnative.ui.session.inlineHtmlToText
import org.junit.Assert.assertEquals
import org.junit.Test

class BrTagTest {

    @Test
    fun brTagsConvertToNewline() {
        assertEquals("a\nb", breakBrTags("a<br>b"))
        assertEquals("a\nb", breakBrTags("a<br/>b"))
        assertEquals("a\nb", breakBrTags("a<br />b"))
        assertEquals("a\nb", breakBrTags("a<BR>b"))
        assertEquals("x\ny\nz", breakBrTags("x<br>y<br/>z"))
    }

    @Test
    fun otherHtmlTagsAndPlainTextAreKept() {
        assertEquals("<b>x</b>", breakBrTags("<b>x</b>"))
        assertEquals("plain text", breakBrTags("plain text"))
    }

    @Test
    fun inlineHtmlStrippedExceptBrNewline() {
        // 非 br 行内标签（开闭 span、加粗等）剥离，不裸露成正文
        assertEquals("", inlineHtmlToText("</span>"))
        assertEquals("", inlineHtmlToText("<span style=\"color:red\">"))
        assertEquals("", inlineHtmlToText("<b>"))
        assertEquals("", inlineHtmlToText("</b>"))
        // br 系列转换行，含可选属性与大写
        assertEquals("\n", inlineHtmlToText("<br>"))
        assertEquals("\n", inlineHtmlToText("<br/>"))
        assertEquals("\n", inlineHtmlToText("<br />"))
        assertEquals("\n", inlineHtmlToText("<BR>"))
        assertEquals("\n", inlineHtmlToText("<br class=\"x\"/>"))
        // 防御：整段标签包文本时剥离标签、保留文本
        assertEquals("x", inlineHtmlToText("<b>x</b>"))
    }
}
