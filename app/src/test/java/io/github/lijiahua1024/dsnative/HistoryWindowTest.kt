package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.ui.session.historyWindowStart
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryWindowTest {
    @Test
    fun `短会话全量装载，起点为零`() {
        assertEquals(0, historyWindowStart(total = 30, loaded = 80))
        assertEquals(0, historyWindowStart(total = 80, loaded = 80))
    }

    @Test
    fun `长会话只留最近一页`() {
        assertEquals(920, historyWindowStart(total = 1000, loaded = 80))
    }

    @Test
    fun `补页后窗口向上扩张`() {
        assertEquals(760, historyWindowStart(total = 1000, loaded = 240))
        assertEquals(0, historyWindowStart(total = 1000, loaded = 5000))
    }

    @Test
    fun `空会话不出现负起点`() {
        assertEquals(0, historyWindowStart(total = 0, loaded = 80))
        assertEquals(0, historyWindowStart(total = 0, loaded = 0))
    }
}
