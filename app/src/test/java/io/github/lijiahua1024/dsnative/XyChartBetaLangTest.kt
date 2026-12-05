package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.XySpecType
import io.github.lijiahua1024.dsnative.ui.session.parseXyChartSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class XyChartBetaLangTest {

    // 围栏头被模型标成 xychart-beta、正文首行直接是 title 的样例（真机截图）。
    private val revenueLines = listOf(
        "title \"2026 Q3 总营收（亿元）\"",
        "x-axis [\"蔚来\", \"理想\", \"小鹏\"]",
        "y-axis \"亿元\" 0 --> 400",
        "bar [339.55, 288.34, 242.8]",
    )

    private val deliveryLines = listOf(
        "title \"2026 Q3 交付量（万辆）\"",
        "x-axis [\"蔚来\", \"理想\", \"小鹏\"]",
        "y-axis \"万辆\" 0 --> 14",
        "bar [10.92, 9.9964, 11.84]",
    )

    @Test
    fun revenueSpecParsed() {
        val spec = parseXyChartSpec(revenueLines)
        assertNotNull(spec)
        spec!!
        assertEquals("2026 Q3 总营收（亿元）", spec.title)
        assertEquals(listOf("蔚来", "理想", "小鹏"), spec.xLabels)
        assertEquals("亿元", spec.yLabel)
        assertEquals(0f, spec.yMin!!, 0.001f)
        assertEquals(400f, spec.yMax!!, 0.001f)
        assertEquals(1, spec.series.size)
        assertEquals(XySpecType.BAR, spec.series[0].type)
        assertEquals(listOf(339.55f, 288.34f, 242.8f), spec.series[0].values)
    }

    @Test
    fun deliverySpecParsed() {
        val spec = parseXyChartSpec(deliveryLines)
        assertNotNull(spec)
        spec!!
        assertEquals("2026 Q3 交付量（万辆）", spec.title)
        assertEquals(listOf("蔚来", "理想", "小鹏"), spec.xLabels)
        assertEquals("万辆", spec.yLabel)
        assertEquals(14f, spec.yMax!!, 0.001f)
        assertEquals(XySpecType.BAR, spec.series[0].type)
        assertEquals(listOf(10.92f, 9.9964f, 11.84f), spec.series[0].values)
    }
}
