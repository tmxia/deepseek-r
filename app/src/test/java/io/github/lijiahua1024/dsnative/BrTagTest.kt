package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.breakBrTags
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
}
