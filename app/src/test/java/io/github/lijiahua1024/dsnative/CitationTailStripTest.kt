package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.stripCitationMarkup
import org.junit.Assert.assertEquals
import org.junit.Test

class CitationTailStripTest {

    // 真机日志里抓到的全部 rawTail 残骸样例，清洗后都不应残留 citation 骨架。
    private val debrisSamples = listOf(
        "1][citation:33][citation:20]",
        "20][citation:40]",
        "2][citation:54][citation:56]",
        ":33][citation:20]",
        ":42][citation:54][citation:56]",
        "42][citation:54][citation:56]",
        ":54][citation:56]",
        "54][citation:56]",
        "ation:20][citation:40][citation:42]",
        "ation:42][citation:54][citation:56]",
        "ation:54][citation:56]",
        "][citation:20]",
        "][citation:33][citation:20]",
        "[citation:40][citation:42]",
        "][citation:40][citation:42]",
        "[citation:54][citation:56]",
        "citation:54][citation:56]",
        "[citation:56]",
        "ion:20][citation:40]",
        "ion:33][citation:20][citation:40]",
        "ion:40][citation:42][citation:54][citation:56]",
        "ion:54][citation:56]",
        "itation:1][citation:33][citation:20]",
        "itation:20][citation:40]",
        "itation:40][citation:42][citation:54][citation:56]",
        "itation:54][citation:56]",
        "itation:56]",
        "n:33][citation:20][citation:40][citation:42]",
        "n:54][citation:56]",
        "on:40][citation:42]",
        "on:42][citation:54][citation:56]",
        "on:54][citation:56]",
        "on:56]",
        "tation:33][citation:20]",
        "tation:42]",
        "tation:54][citation:56]",
        "tion:1][citation:33][citation:20]",
        "tion:42][citation:54][citation:56]",
        "tion:54][citation:56]",
        "tion:56]",
    )

    @Test
    fun debrisSamplesStripToEmpty() {
        for (sample in debrisSamples) {
            val out = stripCitationMarkup(sample)
            assertEquals("残骸未清净: <<$sample>> -> <<$out>>", "", out)
        }
    }

    @Test
    fun keepsLeadingProse() {
        assertEquals("晴天电源储能毛利率居前", stripCitationMarkup("晴天电源储能毛利率居前[citation:3][citation:5]"))
        assertEquals("连续五年第一", stripCitationMarkup("连续五年第一itation:70][citation:31]"))
    }

    @Test
    fun plainTextUntouched() {
        assertEquals("普通正文没有任何标记", stripCitationMarkup("普通正文没有任何标记"))
        assertEquals("正文末尾年份2024", stripCitationMarkup("正文末尾年份2024"))
    }
}
