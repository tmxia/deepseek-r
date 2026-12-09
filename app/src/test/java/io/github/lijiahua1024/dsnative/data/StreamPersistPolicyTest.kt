package io.github.lijiahua1024.dsnative.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 流式期节流落盘口径：有已生成内容且距上次落盘超过周期才落盘；
 * 空回复不重复写盘；恰好等于间隔不触发（严格大于）。
 */
class StreamPersistPolicyTest {

    private val interval = 2000L

    @Test
    fun `有内容且超过周期才落盘`() {
        assertEquals(true, shouldPersistStreamSnapshot(now = 3000L, lastPersist = 0L, hasContent = true, intervalMs = interval))
    }

    @Test
    fun `有内容但未到间隔不落盘`() {
        assertEquals(false, shouldPersistStreamSnapshot(now = 1000L, lastPersist = 0L, hasContent = true, intervalMs = interval))
    }

    @Test
    fun `空内容即使超过间隔也不落盘`() {
        assertEquals(false, shouldPersistStreamSnapshot(now = 9000L, lastPersist = 0L, hasContent = false, intervalMs = interval))
    }

    @Test
    fun `恰好等于间隔不触发`() {
        assertEquals(false, shouldPersistStreamSnapshot(now = 2000L, lastPersist = 0L, hasContent = true, intervalMs = interval))
    }
}
