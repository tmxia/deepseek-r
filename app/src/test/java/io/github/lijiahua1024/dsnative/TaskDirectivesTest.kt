package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.Message
import io.github.lijiahua1024.dsnative.data.buildDirectivePrompt
import io.github.lijiahua1024.dsnative.data.extractDirectives
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskDirectivesTest {

    private fun user(index: Int, content: String): Message.User =
        Message.User(id = "u$index", content = content, createdAt = index.toLong())

    @Test
    fun extractsDirectiveLine() {
        val history = listOf(user(0, "只改这个文件，不要动配置"))
        val directives = extractDirectives(history)
        assertEquals(1, directives.size)
        assertTrue(directives.first().contains("只改这个文件"))
    }

    @Test
    fun filtersGreetingAndPlainStatement() {
        val history = listOf(
            user(0, "你好"),
            user(1, "这个函数返回一个列表"),
        )
        assertTrue(extractDirectives(history).isEmpty())
    }

    @Test
    fun dedupeKeepsSingleCopy() {
        val history = listOf(
            user(0, "必须先读目标文件"),
            user(1, "必须先读目标文件"),
        )
        assertEquals(1, extractDirectives(history).size)
    }

    @Test
    fun scansOnlyRecentRounds() {
        val history = (0 until 10).map { index ->
            if (index == 0) user(index, "禁止改动数据库配置") else user(index, "普通提问 $index")
        }
        val directives = extractDirectives(history, scanRounds = 8)
        assertTrue(directives.isEmpty())
    }

    @Test
    fun matchesEnglishDirective() {
        val history = listOf(user(0, "must only read the file and never edit it"))
        assertEquals(1, extractDirectives(history).size)
    }

    @Test
    fun promptEmptyWhenNoDirectives() {
        assertTrue(buildDirectivePrompt(emptyList()).isEmpty())
    }

    @Test
    fun promptIncludesTitleAndItem() {
        val prompt = buildDirectivePrompt(listOf("不要动配置"))
        assertTrue(prompt.contains("【本轮任务约束】"))
        assertTrue(prompt.contains("不要动配置"))
    }

    @Test
    fun promptTruncatesToBudget() {
        val long = "限".repeat(120)
        val directives = (1..6).map { "$long$it" }
        val prompt = buildDirectivePrompt(directives)
        assertFalse(prompt.contains("${long}6"))
    }

    @Test
    fun lineIsTruncatedWithEllipsis() {
        val history = listOf(user(0, "必须" + "详".repeat(130)))
        val directive = extractDirectives(history).first()
        assertTrue(directive.endsWith("…"))
        assertTrue(directive.length <= 120)
    }
}
