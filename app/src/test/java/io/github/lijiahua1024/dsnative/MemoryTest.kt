package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.MemoryItem
import io.github.lijiahua1024.dsnative.data.buildMemoryPrompt
import io.github.lijiahua1024.dsnative.data.countBoundToRole
import io.github.lijiahua1024.dsnative.data.parseMemoryItems
import io.github.lijiahua1024.dsnative.data.recallMemory
import io.github.lijiahua1024.dsnative.data.serializeMemoryItems
import io.github.lijiahua1024.dsnative.data.wrapMemoryBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {

    private fun item(
        id: String,
        text: String,
        updatedAt: Long,
        tags: List<String> = emptyList(),
        roleIds: List<String> = emptyList(),
    ) = MemoryItem(id = id, text = text, tags = tags, roleIds = roleIds, createdAt = updatedAt, updatedAt = updatedAt)

    @Test
    fun serializeParseRoundTrips() {
        val items = listOf(
            item("a", "偏好中文回答", 1000, listOf("语言")),
            item("b", "喜欢代码带注释", 2000),
        )
        val parsed = parseMemoryItems(serializeMemoryItems(items))
        assertEquals(2, parsed.size)
        assertEquals("偏好中文回答", parsed[0].text)
        assertEquals("语言", parsed[0].tags.first())
    }

    @Test
    fun parseHandlesBlankAndCorrupt() {
        assertTrue(parseMemoryItems(null).isEmpty())
        assertTrue(parseMemoryItems("").isEmpty())
        assertTrue(parseMemoryItems("not-json").isEmpty())
        assertTrue(parseMemoryItems("[]").isEmpty())
    }

    @Test
    fun recallScoresMatchingTopic() {
        val items = listOf(
            item("a", "偏好简洁回答", 1000),
            item("b", "喜欢用中文写代码注释", 2000, listOf("代码")),
        )
        val recalled = recallMemory(items, "中文 注释")
        assertEquals("b", recalled.first().id)
    }

    @Test
    fun recallWithoutQueryReturnsMostRecent() {
        val items = listOf(
            item("a", "较早的记忆", 1000),
            item("b", "最近的记忆", 2000),
        )
        val recalled = recallMemory(items, "")
        assertEquals("b", recalled.first().id)
    }

    @Test
    fun recallRespectsLimit() {
        val items = (1..10).map { item("$it", "记忆 $it", it.toLong()) }
        assertEquals(5, recallMemory(items, "记忆", limit = 5).size)
    }

    @Test
    fun recallFiltersByRole() {
        val items = listOf(
            item("general", "偏好中文回答", 1000),
            item("coder", "代码带注释", 2000, roleIds = listOf("coder")),
            item("writer", "文案润色", 3000, roleIds = listOf("writer")),
        )
        val forCoder = recallMemory(items, "注释", roleId = "coder")
        assertEquals(setOf("coder"), forCoder.map { it.id }.toSet())
        assertFalse(forCoder.any { it.id == "writer" })
        val forWriter = recallMemory(items, "文案", roleId = "writer")
        assertEquals(setOf("writer"), forWriter.map { it.id }.toSet())
        assertFalse(forWriter.any { it.id == "coder" })
        // 未指定角色时不做角色隔离，两类专属条目都可参与召回。
        val forAny = recallMemory(items, "注释 文案", roleId = null)
        assertTrue(forAny.any { it.id == "coder" })
        assertTrue(forAny.any { it.id == "writer" })
    }

    @Test
    fun countBoundToRoleCountsOnlyRoleSpecificItems() {
        val items = listOf(
            item("general", "通用偏好", 1000),
            item("coder", "代码规范", 2000, roleIds = listOf("coder")),
            item("writer", "文案润色", 3000, roleIds = listOf("writer")),
            item("coder2", "另一代码规范", 4000, roleIds = listOf("coder")),
        )
        assertEquals(2, countBoundToRole(items, "coder"))
        assertEquals(1, countBoundToRole(items, "writer"))
        assertEquals(0, countBoundToRole(items, "general"))
        assertEquals(0, countBoundToRole(items, "unknown"))
    }

    @Test
    fun backupWrapRoundTripsRoleIds() {
        val items = listOf(
            item("a", "通用偏好", 1000),
            item("b", "代码规范", 2000, roleIds = listOf("coder")),
        )
        val parsed = parseMemoryItems(wrapMemoryBackup(items))
        assertEquals(2, parsed.size)
        assertEquals(emptyList<String>(), parsed.first { it.id == "a" }.roleIds)
        assertEquals(listOf("coder"), parsed.first { it.id == "b" }.roleIds)
    }

    @Test
    fun buildMemoryPromptEmptyWhenNoItems() {
        assertTrue(buildMemoryPrompt(emptyList()).isEmpty())
    }

    @Test
    fun buildMemoryPromptIncludesTextAndTags() {
        val prompt = buildMemoryPrompt(listOf(item("a", "偏好中文", 1, listOf("语言"))))
        assertTrue(prompt.contains("偏好中文"))
        assertTrue(prompt.contains("语言"))
    }

    @Test
    fun buildMemoryPromptTruncatesToBudget() {
        val long = "长".repeat(595)
        val prompt = buildMemoryPrompt(listOf(item("a", long, 1), item("b", "第二条", 2)))
        assertFalse(prompt.contains("第二条"))
    }
}
