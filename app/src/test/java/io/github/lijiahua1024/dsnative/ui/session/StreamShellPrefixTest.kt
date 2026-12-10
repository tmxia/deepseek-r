package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Citation
import io.github.lijiahua1024.dsnative.data.ReplyBlock
import io.github.lijiahua1024.dsnative.data.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 壳层派生（来源检索 / 角标标记 / 相邻正文合并）在流式渐进追加下的前缀不变量基准。
 *
 * 这些测试不依赖尚未落地的增量缓存；它们锁定「全量函数在逐步追加的输入下，先产出的前缀
 * 结果保持稳定」这一性质，作为未来若做前缀增量复用必须满足的回归约束：
 * 先到源的编号不被后到源挤位、前缀块的角标编号不变、分界前的合并正文不被后续追加改写。
 */
class StreamShellPrefixTest {

    private fun text(s: String, vararg urls: String) =
        ReplyBlock.Text(s, urls.map { Citation(it) })

    private fun sourceIndex(sources: List<Source>, url: String) =
        sources.first { it.url == url }.index

    @Test
    fun sourceIndexStableUnderProgressiveAppend() {
        val step1 = listOf(text("甲", "u1"))
        val step2 = step1 + text("乙", "u2")
        val s1 = searchSources(step1)
        val s2 = searchSources(step2)

        assertEquals(1, sourceIndex(s1, "u1"))
        assertEquals("先到源编号不应被后到源挤位", 1, sourceIndex(s2, "u1"))
        assertEquals(2, sourceIndex(s2, "u2"))
    }

    @Test
    fun prefixCitationMarkersKeepIndexAfterNewSource() {
        val step1 = listOf(text("正文一", "u1"))
        val step2 = step1 + text("正文二", "u2")

        val m1 = withCitationMarkers(step1, searchSources(step1))
        val m2 = withCitationMarkers(step2, searchSources(step2))

        assertEquals("正文一[citation:1]", (m1[0] as ReplyBlock.Text).text)
        assertEquals("追加新源后前缀块角标编号必须不变", "正文一[citation:1]", (m2[0] as ReplyBlock.Text).text)
        assertEquals("正文二[citation:2]", (m2[1] as ReplyBlock.Text).text)
    }

    @Test
    fun mergedPrefixStaysStableAcrossBoundaryAndAppend() {
        // 相邻正文先合并为一段。
        val m1 = mergeAdjacentText(listOf(text("A"), text("B")))
        assertEquals("AB", (m1[0] as ReplyBlock.Text).text)

        // 插入思考块作为分界：分界前的 AB 保持不变，分界后 C 独立成块。
        val withBoundary = listOf(
            text("A"), text("B"),
            ReplyBlock.Thinking("思考"),
            text("C"),
        )
        val m2 = mergeAdjacentText(withBoundary)
        assertEquals(3, m2.size)
        assertEquals("AB", (m2[0] as ReplyBlock.Text).text)
        assertTrue(m2[1] is ReplyBlock.Thinking)
        assertEquals("C", (m2[2] as ReplyBlock.Text).text)

        // 分界后再追加相邻正文：只合并末尾段，分界前的 AB 不被改写。
        val m3 = mergeAdjacentText(withBoundary + text("D"))
        assertEquals(3, m3.size)
        assertEquals("AB", (m3[0] as ReplyBlock.Text).text)
        assertEquals("CD", (m3[2] as ReplyBlock.Text).text)
    }
}
