package io.github.tmxia.deepseekr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSessionMergeTest {
    private fun session(id: String, title: String = id): Session =
        Session(id = id, title = title, createdAt = 1L, updatedAt = 1L, messages = emptyList())

    private fun summary(id: String, title: String = id): SessionSummary =
        SessionSummary(id = id, title = title, createdAt = 1L, updatedAt = 1L)

    @Test
    fun keepsInMemoryChangesAndAppendsNewSessions() {
        val current = mapOf("a" to session("a", "新标题"))
        val decoded = mapOf(
            "a" to session("a", "旧标题"),
            "b" to session("b"),
        )

        val merged = mergeStartupSessions(current, decoded, emptySet())

        assertEquals("新标题", merged.getValue("a").title)
        assertTrue(merged.containsKey("b"))
    }

    @Test
    fun doesNotReviveSessionsDeletedWhileScanning() {
        val current = mapOf("a" to session("a"))
        val decoded = mapOf(
            "a" to session("a"),
            "deleted" to session("deleted"),
            "b" to session("b"),
        )

        val merged = mergeStartupSessions(current, decoded, setOf("deleted"))

        assertTrue(merged.containsKey("a"))
        assertTrue(merged.containsKey("b"))
        assertFalse(merged.containsKey("deleted"))
    }

    @Test
    fun mergesSummariesWithoutDuplicatesOrDeletedIds() {
        val current = listOf(summary("a", "当前标题"))
        val added = listOf(
            summary("a", "磁盘旧标题"),
            summary("deleted"),
            summary("b"),
        )

        val merged = mergeStartupSummaries(current, added, setOf("deleted"))

        assertEquals(listOf("a", "b"), merged.map { it.id })
        assertEquals("当前标题", merged.first { it.id == "a" }.title)
    }

    @Test
    fun retainsGlobalDraftsAndDropsDraftsForDeletedSessions() {
        val drafts = mapOf(
            null to "全局草稿",
            "keep" to "保留草稿",
            "deleted" to "已删会话草稿",
        )

        val retained = retainSessionScopedEntries(drafts, setOf("keep"))

        assertEquals(setOf(null, "keep"), retained.keys)
        assertEquals("全局草稿", retained[null])
        assertEquals("保留草稿", retained["keep"])
    }
}
