package io.github.lijiahua1024.dsnative.ui.session

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 代码块默认折叠口径回归校验（与语言、高亮引擎无关，只按轮次 / 状态 / 行数判定）。
 *
 * 口径：主动轮仅「流式生成中且超过超长阈值」才默认折叠；其余主动轮代码（已结束、
 * 或未达超长阈值）一律展开，不被强制收起。历史轮维持既有默认折叠减负口径。
 */
class CodeBlockFoldDefaultTest {

    private fun case(
        name: String,
        fresh: Boolean,
        streaming: Boolean,
        longCode: Boolean,
        expected: Boolean,
    ) {
        assertEquals(name, expected, defaultCodeBlockCollapsed(fresh, streaming, longCode))
    }

    @Test
    fun `主动轮仅超长且生成中才默认折叠`() {
        case("主动轮·生成中·超长 → 折叠", fresh = true, streaming = true, longCode = true, expected = true)
        case("主动轮·生成中·未超长 → 展开", fresh = true, streaming = true, longCode = false, expected = false)
        case("主动轮·已结束·超长 → 展开", fresh = true, streaming = false, longCode = true, expected = false)
        case("主动轮·已结束·未超长 → 展开", fresh = true, streaming = false, longCode = false, expected = false)
    }

    @Test
    fun `历史轮维持默认折叠减负口径`() {
        case("历史轮·生成中·超长 → 折叠", fresh = false, streaming = true, longCode = true, expected = true)
        case("历史轮·生成中·未超长 → 折叠", fresh = false, streaming = true, longCode = false, expected = true)
        case("历史轮·已结束·超长 → 折叠", fresh = false, streaming = false, longCode = true, expected = true)
        case("历史轮·已结束·未超长 → 折叠", fresh = false, streaming = false, longCode = false, expected = true)
    }
}
