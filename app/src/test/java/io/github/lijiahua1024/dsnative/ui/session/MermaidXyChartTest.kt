package io.github.lijiahua1024.dsnative.ui.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MermaidXyChartTest {

    private fun lines(raw: String) = raw.trimIndent().lines().map { it.trim() }

    @Test
    fun parsesBarChartWithAxis() {
        val spec = parseXyChartSpec(lines(
            """
            xychart-beta
            title "Sales Revenue"
            x-axis [jan, feb, mar]
            y-axis "Revenue" 0 --> 100
            bar [10, 20.5, 30]
            """
        ))!!
        assertEquals("Sales Revenue", spec.title)
        assertEquals(listOf("jan", "feb", "mar"), spec.xLabels)
        assertEquals("Revenue", spec.yLabel)
        assertEquals(0f, spec.yMin!!, 1e-6f)
        assertEquals(100f, spec.yMax!!, 1e-6f)
        assertEquals(1, spec.series.size)
        val s = spec.series[0]
        assertEquals(XySpecType.BAR, s.type)
        assertNull(s.name)
        assertEquals(listOf(10f, 20.5f, 30f), s.values)
    }

    @Test
    fun parsesNamedLineSeriesAndDecimals() {
        val spec = parseXyChartSpec(lines(
            """
            xychart
            title "Trend"
            x-axis ["Week 1", "Week 2"]
            y-axis "Seconds"
            line "avg" [2.3, -.34]
            """
        ))!!
        assertEquals("Trend", spec.title)
        assertEquals(listOf("Week 1", "Week 2"), spec.xLabels)
        assertEquals(XySpecType.LINE, spec.series[0].type)
        assertEquals("avg", spec.series[0].name)
        assertEquals(2.3f, spec.series[0].values[0]!!, 1e-6f)
        assertEquals(-0.34f, spec.series[0].values[1]!!, 1e-6f)
        assertNull(spec.yMin)
        assertNull(spec.yMax)
    }

    @Test
    fun acceptsDashRangeAndQuotedLabels() {
        val spec = parseXyChartSpec(lines(
            """
            xychart-beta
            x-axis ["Cold Brew", Mocha]
            y-axis "Cups" 0 -- 120
            bar [95, 45]
            """
        ))!!
        assertEquals(0f, spec.yMin!!, 1e-6f)
        assertEquals(120f, spec.yMax!!, 1e-6f)
        assertEquals(listOf("Cold Brew", "Mocha"), spec.xLabels)
    }

    @Test
    fun emptySeriesReturnsNull() {
        val spec = parseXyChartSpec(lines(
            """
            xychart-beta
            title "Empty"
            x-axis [a, b]
            """
        ))
        assertNull(spec)
    }

    @Test
    fun parsesBarSeriesWithNegativeValues() {
        val spec = parseXyChartSpec(lines(
            """
            xychart-beta
            title "Margin"
            x-axis [A, B, C]
            y-axis "%" -20 --> 40
            bar [12.5, -5.2, -18]
            """
        ))!!
        assertEquals(XySpecType.BAR, spec.series[0].type)
        assertEquals(listOf(12.5f, -5.2f, -18f), spec.series[0].values)
    }
}
