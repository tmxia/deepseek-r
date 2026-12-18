package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.data.HistoryNode
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.buildMessageTree
import io.github.tmxia.deepseekr.data.groupMessagesByQuestion
import io.github.tmxia.deepseekr.data.visibleMessageIdSet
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

private fun HistoryNode.find(id: String): HistoryNode? =
    if (this.id == id) this else children.firstNotNullOfOrNull { it.find(id) }

class HistoryTreeTest {

    @Test
    fun buildsRecursiveTreeWithRegenAndFollowUpBranches() {
        // 主链 u1 -> a1 -> u2 -> a3。
        // 重生成分叉：u1 下另有未选中版本 a2。
        // 追问分叉：从 a1 继续追问出 u3（A -> 多 U）。
        val msgs = listOf(
            treeUser("u1", child = "a1"),
            treeAssistant("a1", parent = "u1", child = "u2"),
            treeUser("u2", child = "a3", parent = "a1"),
            treeAssistant("a3", parent = "u2"),
            treeAssistant("a2", parent = "u1"),
            treeUser("u3", parent = "a1"),
        )
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs, rootMessageId = "u1")
        val tree = buildMessageTree(s)

        // 单根 u1。
        assertEquals(1, tree.size)
        val root = tree[0]
        assertEquals("u1", root.id)

        // u1 的子节点：a1（选中链）与 a2（重生成旁路）。
        assertEquals(2, root.children.size)
        assertEquals(listOf("a1", "a2"), root.children.map { it.id })

        // a1 下挂追问 u2、u3（A -> 多 U）。
        val a1 = root.find("a1")!!
        assertEquals(listOf("u2", "u3"), a1.children.map { it.id })

        // 重生成旁路 a2 无子；u2 下挂最终回复 a3。
        val a2 = root.find("a2")!!
        assertTrue(a2.children.isEmpty())
        assertEquals(listOf("a3"), root.find("u2")!!.children.map { it.id })
    }

    @Test
    fun visibleIdSetFollowsSelectedChainOnly() {
        val msgs = listOf(
            treeUser("u1", child = "a1"),
            treeAssistant("a1", parent = "u1", child = "u2"),
            treeUser("u2", child = "a3", parent = "a1"),
            treeAssistant("a3", parent = "u2"),
            treeAssistant("a2", parent = "u1"),
            treeUser("u3", parent = "a1"),
        )
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs, rootMessageId = "u1")
        val visible = visibleMessageIdSet(s)

        // 可见链 u1 -> a1 -> u2 -> a3；旁路 a2、u3 不在链上。
        assertTrue(visible.containsAll(listOf("u1", "a1", "u2", "a3")))
        assertFalse(visible.contains("a2"))
        assertFalse(visible.contains("u3"))
    }

    @Test
    fun emptySessionProducesEmptyTree() {
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0)
        assertTrue(buildMessageTree(s).isEmpty())
    }

    @Test
    fun groupsRepliesUnderEachQuestion() {
        // 主链 u1 -> a1 -> u2 -> a3；u1 另有重生旁路 a2；a1 追问出 u3（无回复）。
        val msgs = listOf(
            treeUser("u1", child = "a1"),
            treeAssistant("a1", parent = "u1", child = "u2"),
            treeUser("u2", child = "a3", parent = "a1"),
            treeAssistant("a3", parent = "u2"),
            treeAssistant("a2", parent = "u1"),
            treeUser("u3", parent = "a1"),
        )
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs, rootMessageId = "u1")
        val groups = groupMessagesByQuestion(s)

        // 提问按出现顺序分三组：u1、u2、u3。
        assertEquals(listOf("u1", "u2", "u3"), groups.map { it.question.id })
        // u1 下挂选中链回复 a1 与重生旁路 a2；u2 下挂 a3；追问 u3 暂无回复。
        assertEquals(listOf("a1", "a2"), groups[0].replies.map { it.id })
        assertEquals(listOf("a3"), groups[1].replies.map { it.id })
        assertTrue(groups[2].replies.isEmpty())
    }
}
