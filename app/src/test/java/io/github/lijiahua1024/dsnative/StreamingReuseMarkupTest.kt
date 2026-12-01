package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.addedHasNewMarkup
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingReuseMarkupTest {

    @Test
    fun plainTextContinuationIsReusable() {
        val prev = "前面一段已经写了不少正文内容，用来把前缀长度顶到复用阈值以上，避免短文本被特殊处理。"
        val next = prev + "这里只是接着上一段继续补充一句普通文字，没有出现新的 markdown 结构。"
        assertFalse("纯文字延续不应视为新结构", addedHasNewMarkup(prev, next))
    }

    @Test
    fun appendedTableRowForcesReparse() {
        val prev = "前面一段已经写了不少正文内容，用来把前缀长度顶到复用阈值以上，避免短文本被特殊处理。"
        val next = prev + "\n| 企业 | 位次 | 量级 | 毛利率 | 模式 |"
        assertTrue("追加表格行必须放弃复用", addedHasNewMarkup(prev, next))
    }

    @Test
    fun appendedHeadingFenceDividerListForceReparse() {
        val prev = "前面一段已经写了不少正文内容，用来把前缀长度顶到复用阈值以上。"
        assertTrue("追加标题必须放弃复用", addedHasNewMarkup(prev, prev + "\n### 小标题"))
        assertTrue("追加围栏必须放弃复用", addedHasNewMarkup(prev, prev + "\n```kotlin"))
        assertTrue("追加分隔线必须放弃复用", addedHasNewMarkup(prev, prev + "\n---"))
        assertTrue("追加无序列表必须放弃复用", addedHasNewMarkup(prev, prev + "- 列表项"))
        assertTrue("追加有序列表必须放弃复用", addedHasNewMarkup(prev, prev + "1. 列表项"))
    }

    // 复刻流式复用链：前缀段落先行，逐帧追加表格；复用判定必须放行重解析，
    // 否则上一版段落 AST 会被一直复用，表格退化成裸露 | 竖线文本。
    @Test
    fun streamingTableIsNotStuckAsParagraph() {
        val parser = Parser.builder()
            .extensions(listOf(TablesExtension.create(), StrikethroughExtension.create(), AutolinkExtension.create()))
            .build()

        data class Parsed(val source: String, val hasTable: Boolean)
        val cache = LinkedHashMap<String, Parsed>()
        var lastChunk: Pair<String, Parsed>? = null

        fun parse(raw: String, streaming: Boolean): Parsed {
            cache[raw]?.let { return it }
            if (streaming) {
                lastChunk?.let { (prevText, prevParsed) ->
                    if (prevText.length >= 64 &&
                        raw.length > prevText.length &&
                        raw.startsWith(prevText) &&
                        !addedHasNewMarkup(prevText, raw)
                    ) {
                        return prevParsed
                    }
                }
            }
            val doc = parser.parse(raw)
            var hasTable = false
            var cur = doc.firstChild
            while (cur != null) {
                if (cur is TableBlock) hasTable = true
                cur = cur.next
            }
            return Parsed(raw, hasTable).also { lastChunk = raw to it; cache[raw] = it }
        }

        val prefix = "行业出货与盈利能力的对比，不能只看一张出货量排名表，因为出货规模与盈利能力在2026年发生了明显的背离。"
        val table = listOf(
            "| 企业 | 位次 | 量级 | 毛利率 | 模式 |",
            "| --- | --- | --- | --- | --- |",
            "| **阳光电源** | **第1** | 41GWh | **21%** | 纯集成商 |",
        )
        var acc = prefix + "\n\n"
        parse(acc, streaming = true)
        for (line in table) {
            acc = "$acc$line\n"
            val p = parse(acc, streaming = true)
            if (line.startsWith("| **阳光")) {
                assertTrue("表格成形后 AST 必须含 TableBlock，实际: $acc", p.hasTable)
            }
        }
    }
}
