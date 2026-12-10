package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Citation
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeIncrementalTest {

    private fun text(s: String, vararg urls: String, template: Boolean = false) =
        ReplyBlock.Text(
            text = s,
            citations = urls.map { Citation(url = it) },
            isTemplate = template,
        )

    private fun incremental(
        prevBlocks: List<ReplyBlock>,
        blocks: List<ReplyBlock>,
    ): List<ReplyBlock> =
        mergeAdjacentTextIncremental(mergeAdjacentText(prevBlocks), prevBlocks, blocks)

    @Test
    fun progressiveAppendMatchesFullMerge() {
        var prev = emptyList<ReplyBlock>()
        var prevOut = emptyList<ReplyBlock>()
        val stages = listOf(
            listOf(text("A")),
            listOf(text("A"), text("B")),
            listOf(text("A"), text("B"), text("C")),
        )
        for (blocks in stages) {
            val incr = mergeAdjacentTextIncremental(prevOut, prev, blocks)
            assertEquals("阶段 [${blocks.size}] 增量与全量不一致", mergeAdjacentText(blocks), incr)
            prev = blocks
            prevOut = incr
        }
        // 三段相邻正文合并为一段，文本与引用顺序保留。
        val merged = prevOut.single() as ReplyBlock.Text
        assertEquals("ABC", merged.text)
    }

    @Test
    fun appendAcrossThinkingBoundaryMatchesFull() {
        val s1 = listOf(text("A"), text("B"))
        val s2 = s1 + ReplyBlock.Thinking("思考") + text("C")
        assertEquals(mergeAdjacentText(s2), incremental(s1, s2))
        val m = mergeAdjacentText(s2)
        assertEquals("AB", (m[0] as ReplyBlock.Text).text)
        assertEquals("C", (m[2] as ReplyBlock.Text).text)
    }

    @Test
    fun templateBoundaryMatchesFull() {
        val s1 = listOf(text("正文甲"))
        val s2 = s1 + text("模板", template = true) + text("正文乙")
        assertEquals(mergeAdjacentText(s2), incremental(s1, s2))
        assertEquals(3, mergeAdjacentText(s2).size)
    }

    @Test
    fun prefixRewrittenFallsBackToFull() {
        val a = listOf(text("A"), text("B"))
        val b = listOf(text("AX"), text("B"))
        assertEquals(mergeAdjacentText(b), incremental(a, b))
    }

    @Test
    fun shortenedInputFallsBackToFull() {
        val a = listOf(text("A"), text("B"), text("C"))
        val b = listOf(text("A"), text("B"))
        assertEquals(mergeAdjacentText(b), incremental(a, b))
    }

    @Test
    fun citationsAccumulateAcrossAppend() {
        val s1 = listOf(text("甲", "u1"))
        val s2 = s1 + text("乙", "u2")
        val incr = incremental(s1, s2)
        assertEquals(mergeAdjacentText(s2), incr)
        val merged = incr.single() as ReplyBlock.Text
        assertEquals(listOf("u1", "u2"), merged.citations.map { it.url })
    }
}
