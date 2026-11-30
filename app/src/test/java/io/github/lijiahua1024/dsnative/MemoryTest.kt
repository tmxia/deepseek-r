package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.MemoryItem
import io.github.lijiahua1024.dsnative.data.buildMemoryPrompt
import io.github.lijiahua1024.dsnative.data.parseMemoryItems
import io.github.lijiahua1024.dsnative.data.recallMemory
import io.github.lijiahua1024.dsnative.data.serializeMemoryItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTest {

    private fun item(id: String, text: String, updatedAt: Long, tags: List<String> = emptyList()) =
        MemoryItem(id = id, text = text, tags = tags, createdAt = updatedAt, updatedAt = updatedAt)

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
        assertEquals(5, recallMemory(items, "记忆", 5).size)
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
