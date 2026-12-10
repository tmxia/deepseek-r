package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Citation
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import io.github.lijiahua1024.dsnative.data.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerIncrementalTest {

    private fun text(s: String, vararg urls: String) =
        ReplyBlock.Text(s, urls.map { Citation(url = it) })

    private fun source(index: Int, url: String) =
        Source(index = index, url = url, title = null, siteName = "")

    private fun incremental(
        prevBlocks: List<ReplyBlock>,
        blocks: List<ReplyBlock>,
        sources: List<Source>,
    ): List<ReplyBlock> =
        withCitationMarkersIncremental(
            withCitationMarkers(prevBlocks, sources), prevBlocks, blocks, sources,
        )

    @Test
    fun progressiveAppendMatchesFullMarkers() {
        val sources = listOf(source(1, "u1"), source(2, "u2"))
        val s1 = listOf(text("正文一", "u1"))
        val s2 = s1 + text("正文二", "u2")

        val incr = incremental(s1, s2, sources)
        assertEquals(withCitationMarkers(s2, sources), incr)
        assertEquals("正文一[citation:1]", (incr[0] as ReplyBlock.Text).text)
        assertEquals("正文二[citation:2]", (incr[1] as ReplyBlock.Text).text)
    }

    @Test
    fun prefixRewrittenFallsBackToFull() {
        val sources = listOf(source(1, "u1"))
        val a = listOf(text("正文一", "u1"))
        val b = listOf(text("正文一改", "u1"))
        assertEquals(withCitationMarkers(b, sources), incremental(a, b, sources))
    }

    @Test
    fun shortenedInputFallsBackToFull() {
        val sources = listOf(source(1, "u1"), source(2, "u2"))
        val a = listOf(text("一", "u1"), text("二", "u2"))
        val b = listOf(text("一", "u1"))
        assertEquals(withCitationMarkers(b, sources), incremental(a, b, sources))
    }

    @Test
    fun citationFreeBlockPassesThrough() {
        val sources = listOf(source(1, "u1"))
        val s1 = listOf(text("纯文本"))
        val s2 = s1 + text("带引用", "u1")
        val incr = incremental(s1, s2, sources)
        assertEquals(withCitationMarkers(s2, sources), incr)
        assertEquals("纯文本", (incr[0] as ReplyBlock.Text).text)
        assertEquals("带引用[citation:1]", (incr[1] as ReplyBlock.Text).text)
    }

    @Test
    fun emptySourcesPassThrough() {
        val s1 = listOf(text("甲", "u1"))
        val s2 = s1 + text("乙", "u2")
        val incr = incremental(s1, s2, emptyList())
        assertEquals(withCitationMarkers(s2, emptyList()), incr)
        assertEquals("甲", (incr[0] as ReplyBlock.Text).text)
    }

    @Test
    fun tailMarkersSortedByIndex() {
        // 到达顺序 2、1，标记仍按编号 1、2 升序。
        val sources = listOf(source(2, "u2"), source(1, "u1"))
        val blocks = listOf(text("正文", "u2", "u1"))
        val incr = withCitationMarkersIncremental(emptyList(), emptyList(), blocks, sources)
        assertEquals(withCitationMarkers(blocks, sources), incr)
        assertEquals("正文[citation:1][citation:2]", (incr[0] as ReplyBlock.Text).text)
    }
}
