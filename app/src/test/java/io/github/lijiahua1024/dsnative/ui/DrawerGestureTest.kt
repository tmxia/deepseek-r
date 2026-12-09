package io.github.lijiahua1024.dsnative.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 抽屉手势让位判定回归：可横滚内容（宽图表 / 公式 / 代码 / 表格）登记为排除区后，
 * 仅在「抽屉关闭态 + 起手不在左边缘窄条内」时才让位给内容横滚；边缘内起手唤抽屉、
 * 抽屉打开后右滑关闭，仍由抽屉手势接管。
 */
class DrawerGestureTest {

    private fun expect(
        label: String,
        excluded: Boolean,
        closedAtRest: Boolean,
        onEdge: Boolean,
        skip: Boolean,
    ) {
        assertEquals(label, skip, drawerSkipContentGesture(excluded, closedAtRest, onEdge))
    }

    @Test
    fun `非排除区始终交给抽屉手势`() {
        expect("非排除·关闭·边缘", excluded = false, closedAtRest = true, onEdge = true, skip = false)
        expect("非排除·关闭·非边缘", excluded = false, closedAtRest = true, onEdge = false, skip = false)
        expect("非排除·打开·非边缘", excluded = false, closedAtRest = false, onEdge = false, skip = false)
    }

    @Test
    fun `排除区关闭态仅边缘外让位内容`() {
        expect("排除·关闭·边缘 → 归抽屉", excluded = true, closedAtRest = true, onEdge = true, skip = false)
        expect("排除·关闭·非边缘 → 归内容横滚", excluded = true, closedAtRest = true, onEdge = false, skip = true)
    }

    @Test
    fun `排除区打开态不让位右滑关闭`() {
        expect("排除·打开·非边缘 → 归抽屉关闭", excluded = true, closedAtRest = false, onEdge = false, skip = false)
        expect("排除·打开·边缘 → 归抽屉关闭", excluded = true, closedAtRest = false, onEdge = true, skip = false)
    }
}
