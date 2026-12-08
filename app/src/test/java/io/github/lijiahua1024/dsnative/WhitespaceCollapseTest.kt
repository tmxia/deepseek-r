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
    fun leadingSpacesCollapsed() = assertEquals(" abc", stripProjectName("   abc"))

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
}
