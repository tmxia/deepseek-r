package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.stripProjectName
import org.junit.Assert.assertEquals
import org.junit.Test

class WhitespaceCollapseTest {

    @Test
    fun singleSpaceKept() = assertEquals("a b", stripProjectName("a b"))

    @Test
    fun singleTabKept() = assertEquals("a\tb", stripProjectName("a\tb"))

    @Test
    fun doubleSpaceCollapsed() = assertEquals("a b", stripProjectName("a  b"))

    @Test
    fun spaceAndTabRunCollapsed() = assertEquals("a b", stripProjectName("a \t b"))

    @Test
    fun leadingSpacesKept() = assertEquals("   abc", stripProjectName("   abc"))

    @Test
    fun trailingSpacesCollapsed() = assertEquals("abc ", stripProjectName("abc   "))

    @Test
    fun threeOrMoreCollapsed() = assertEquals("a b", stripProjectName("a   b"))

    @Test
    fun mixedRunsPreserveSeparate() = assertEquals("a b c", stripProjectName("a  b   c"))

    @Test
    fun chineseTextSpacesCollapsed() = assertEquals("中文 词", stripProjectName("中文  词"))

    @Test
    fun noWhitespaceUntouched() = assertEquals("abcd", stripProjectName("abcd"))

    @Test
    fun tabAndSpaceAtBoundary() {
        assertEquals("x y", stripProjectName("x\t  y"))
        assertEquals("x y", stripProjectName("x \t\t y"))
    }

    @Test
    fun fencedCodeIndentsPreserved() {
        val src = "```yaml\non:\n  watch:\n    types: started\n      deep: 6\n```"
        assertEquals(src, stripProjectName(src))
    }

    @Test
    fun proseOutsideFenceStillCollapsedCodeInsideKept() {
        val src = "a  b\n```\n  x  y\n    z\n```"
        assertEquals("a b\n```\n  x  y\n    z\n```", stripProjectName(src))
    }

    @Test
    fun projectNameInsideFenceKept() {
        val src = "```\ncd ~/deepseek-r\n```"
        assertEquals(src, stripProjectName(src))
    }

    @Test
    fun tildeFencePreserved() {
        val src = "~~~\n  indented  code\n~~~"
        assertEquals(src, stripProjectName(src))
    }

    @Test
    fun openFenceKeepsRemainingLines() {
        val src = "a  b\n```\n  watch:\n    types: started"
        assertEquals("a b\n```\n  watch:\n    types: started", stripProjectName(src))
    }

    @Test
    fun emptyStringUntouched() {
        assertEquals("", stripProjectName(""))
    }

    @Test
    fun trailingNewlineKept() {
        assertEquals("a b\n", stripProjectName("a  b\n"))
    }

    @Test
    fun consecutiveBlankLinesKept() {
        assertEquals("a\n\nb", stripProjectName("a\n\nb"))
    }

    @Test
    fun carriageReturnPreserved() {
        // 分隔只认 '\n'，'\r' 不是分隔符，必须原样留在行内。
        assertEquals("a\r\nb", stripProjectName("a\r\nb"))
    }

    @Test
    fun multiLineFencedBodyPreserved() {
        val src = "```\n  x  y\n    z\n  w  q\n```"
        assertEquals(src, stripProjectName(src))
    }
}
