package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.SessionSummary
import io.github.lijiahua1024.dsnative.data.orderSessionsWithinGroup
import io.github.lijiahua1024.dsnative.data.rebuildSessionOrder
import org.junit.Assert.assertEquals
import org.junit.Test

private fun summary(id: String, updatedAt: Long) =
    SessionSummary(id = id, title = id, createdAt = updatedAt, updatedAt = updatedAt)

class SessionOrderTest {

    @Test
    fun `empty order keeps updatedAt descending`() {
        val list = listOf(summary("a", 10), summary("b", 30), summary("c", 20))
        val result = orderSessionsWithinGroup(list, emptyList())
        assertEquals(listOf("b", "c", "a"), result.map { it.id })
    }

    @Test
    fun `fresh sessions precede recorded ones by time`() {
        // c 未纳入自定义顺序（新会话），排在最前；a、b 按自定义顺序在后。
        val list = listOf(summary("a", 10), summary("b", 20), summary("c", 30))
        val result = orderSessionsWithinGroup(list, listOf("b", "a"))
        assertEquals(listOf("c", "b", "a"), result.map { it.id })
    }

    @Test
    fun `recorded sessions follow custom order`() {
        val list = listOf(summary("a", 10), summary("b", 20), summary("c", 30))
        val result = orderSessionsWithinGroup(list, listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), result.map { it.id })
    }

    @Test
    fun `rebuild keeps other groups relative order`() {
        val order = listOf("x", "b", "a", "y")
        val result = rebuildSessionOrder(order, groupIds = setOf("a", "b"), newGroupIds = listOf("a", "b"))
        assertEquals(listOf("x", "y", "a", "b"), result)
    }

    @Test
    fun `rebuild writes dragged group sequence`() {
        val order = listOf("x", "b", "a", "y")
        val result = rebuildSessionOrder(order, groupIds = setOf("a", "b"), newGroupIds = listOf("b", "a"))
        assertEquals(listOf("x", "y", "b", "a"), result)
    }
}
