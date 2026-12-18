package io.github.tmxia.deepseekr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 归档导入合并（mergeArchiveSession）后不得产生悬挂引用：
 *  graft 子树新分配 id 并显式映射 parentId / selectedChildId，匹配本地节点不引入 incoming 边，
 *  本地 checkpoint 的 replyId 不得悬空。 */
class ArchiveMergeTest {

    private fun u(id: String, child: String? = null, parent: String? = null) =
        Message.User(id = id, content = "u$id", createdAt = 0, parentId = parent, selectedChildId = child)

    private fun a(id: String, child: String? = null, parent: String? = null) =
        Message.Assistant(id = id, createdAt = 0, status = ReplyStatus.DONE, parentId = parent, selectedChildId = child)

    @Test
    fun `merge incoming branch produces no dangling references`() {
        // 本地：u1 -> a1 -> u2 -> a2
        val local = Session(
            id = "s", title = "t", createdAt = 0, updatedAt = 10,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", parent = "u2"),
            ),
            rootMessageId = "u1",
            contextCheckpoints = listOf(ContextCheckpoint(replyId = "a2", summary = "cp")),
        )
        // incoming：前两轮匹配本地；u2 下多一个重生版本 a2b；a2 下多追问 u3 -> a3。
        val incoming = Session(
            id = "s", title = "t", createdAt = 0, updatedAt = 20,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2b", parent = "a1"),
                a("a2", parent = "u2"),
                a("a2b", parent = "u2"),
                u("u3", child = "a3", parent = "a2"),
                a("a3", parent = "u3"),
            ),
            rootMessageId = "u1",
        )

        val result = mergeArchiveSession(local, incoming)
        val merged = result.session
        val kept = merged.messages.map { it.id }.toSet()

        assertTrue("合并后应新增消息", result.addedMessages > 0)
        // 无悬挂 parentId / selectedChildId。
        merged.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 指向已删节点", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue(
                "selectedChildId ${m.selectedChildId} 指向已删节点",
                m.selectedChildId in kept,
            )
        }
        // rootMessageId 必须落在保留集合内。
        assertTrue("rootMessageId ${merged.rootMessageId} 悬挂", merged.rootMessageId in kept)
        // 本地 checkpoint replyId 不得悬空。
        merged.contextCheckpoints.forEach { cp ->
            assertTrue("checkpoint ${cp.replyId} 悬挂", cp.replyId in kept)
        }
        // 本地主链节点全部保留。
        listOf("u1", "a1", "u2", "a2").forEach { assertTrue("$it 应保留", it in kept) }
        // 可见链连续无断链。
        val visible = visibleMessages(merged).map { it.id }
        assertEquals(merged.rootMessageId, visible.firstOrNull())
    }
}
