package io.github.lijiahua1024.dsnative.ui.session

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 代码块默认折叠口径回归校验（与语言、高亮引擎无关，只按轮次 / 状态 / 行数判定）。
 *
 * 口径：
 * - 行数 ≤ 20：短代码一律不主动折叠，主动轮、历史轮一致。
 * - 主动轮：超过门槛后，仅「流式生成中且超过超长阈值」才默认折叠；其余主动轮代码展开。
 * - 历史轮：超过门槛后维持既有默认折叠减负口径。
 */
class CodeBlockFoldDefaultTest {

    private fun case(
        name: String,
        fresh: Boolean,
        streaming: Boolean,
        lineCount: Int,
        expected: Boolean,
    ) {
        assertEquals(name, expected, defaultCodeBlockCollapsed(fresh, streaming, lineCount))
    }

    @Test
    fun `短代码不主动折叠，两轮一致`() {
        case("主动轮·生成中·短(10) → 展开", fresh = true, streaming = true, lineCount = 10, expected = false)
        case("主动轮·已结束·短(10) → 展开", fresh = true, streaming = false, lineCount = 10, expected = false)
        case("历史轮·生成中·短(10) → 展开", fresh = false, streaming = true, lineCount = 10, expected = false)
        case("历史轮·已结束·短(10) → 展开", fresh = false, streaming = false, lineCount = 10, expected = false)
        // 20 行整仍属不折叠门槛内
        case("历史轮·已结束·20 行 → 展开", fresh = false, streaming = false, lineCount = 20, expected = false)
    }

    @Test
    fun `主动轮仅超长且生成中才默认折叠`() {
        case("主动轮·生成中·超长(120) → 折叠", fresh = true, streaming = true, lineCount = 120, expected = true)
        case("主动轮·生成中·中等(40) → 展开", fresh = true, streaming = true, lineCount = 40, expected = false)
        case("主动轮·已结束·超长(120) → 展开", fresh = true, streaming = false, lineCount = 120, expected = false)
        case("主动轮·已结束·中等(40) → 展开", fresh = true, streaming = false, lineCount = 40, expected = false)
    }

    @Test
    fun `历史轮超过门槛默认折叠减负`() {
        case("历史轮·生成中·超长(120) → 折叠", fresh = false, streaming = true, lineCount = 120, expected = true)
        case("历史轮·生成中·中等(40) → 折叠", fresh = false, streaming = true, lineCount = 40, expected = true)
        case("历史轮·已结束·超长(120) → 折叠", fresh = false, streaming = false, lineCount = 120, expected = true)
        case("历史轮·已结束·中等(40) → 折叠", fresh = false, streaming = false, lineCount = 40, expected = true)
    }
}
