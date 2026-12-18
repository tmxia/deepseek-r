package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.buildHistoryTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun treeUser(id: String, child: String? = null, parent: String? = null) =
    Message.User(id = id, content = "u$id", createdAt = 0, parentId = parent, selectedChildId = child)

private fun treeAssistant(id: String, parent: String? = null, child: String? = null) =
    Message.Assistant(
        id = id, createdAt = 0, status = ReplyStatus.DONE,
        parentId = parent, selectedChildId = child,
    )

class HistoryTreeTest {

    @Test
    fun groupsSingleAndMultiVersionReplies() {
        // 主链 u1 -> a1 -> u2 -> a3；a2 是 u1 下 regenerate 出的未选中分支。
        val msgs = listOf(
            treeUser("u1", child = "a1"),
            treeAssistant("a1", parent = "u1", child = "u2"),
            treeUser("u2", child = "a3", parent = "a1"),
            treeAssistant("a3", parent = "u2"),
            treeAssistant("a2", parent = "u1"),
        )
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs, rootMessageId = "u1")
        val tree = buildHistoryTree(s)

        assertEquals(2, tree.size)

        val q1 = tree[0]
        assertEquals(2, q1.replies.size)
        assertEquals(1, q1.replies[0].branchIndex)
        assertEquals(2, q1.replies[0].branchTotal)
        assertTrue(q1.replies[0].isSelected)
        assertEquals(2, q1.replies[1].branchIndex)
        assertFalse(q1.replies[1].isSelected)

        val q2 = tree[1]
        assertEquals(1, q2.replies.size)
        assertEquals(1, q2.replies[0].branchIndex)
        assertEquals(1, q2.replies[0].branchTotal)
        assertTrue(q2.replies[0].isSelected)
    }

    @Test
    fun emptySessionProducesEmptyTree() {
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0)
        assertTrue(buildHistoryTree(s).isEmpty())
    }
}
