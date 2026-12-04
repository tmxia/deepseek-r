package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Citation
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import io.github.lijiahua1024.dsnative.data.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationMarkerTest {

    private fun text(s: String, vararg urls: String) =
        ReplyBlock.Text(text = s, citations = urls.map { Citation(url = it) })

    private fun source(index: Int, url: String) =
        Source(index = index, url = url, title = null, siteName = "")

    @Test
    fun markersAreSortedByIndexNotArrivalOrder() {
        // 到达顺序对应编号 53、1、9，映射后必须按编号升序 1、9、53 输出
        val blocks = listOf(text("正文", "u53", "u1", "u9"))
        val sources = listOf(source(53, "u53"), source(1, "u1"), source(9, "u9"))

        val out = withCitationMarkers(blocks, sources)
        val t = out[0] as ReplyBlock.Text
        assertEquals("正文[citation:1][citation:9][citation:53]", t.text)
    }

    @Test
    fun markersStayWithTheirOwnBlockWhenMergedAfterMarking() {
        // 先逐块挂角标、再合并相邻文本：甲块的角标留在“甲”句尾，不得被堆到末句乙之后。
        val blocks = listOf(text("甲", "u53"), text("乙", "u3"))
        val sources = listOf(source(53, "u53"), source(3, "u3"))

        val marked = withCitationMarkers(blocks, sources)
        val merged = mergeAdjacentText(marked)
        val t = merged[0] as ReplyBlock.Text
        assertEquals("甲[citation:53]乙[citation:3]", t.text)
    }
}
