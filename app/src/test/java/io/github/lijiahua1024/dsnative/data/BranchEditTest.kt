package io.github.lijiahua1024.dsnative.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun u(id: String, child: String? = null, parent: String? = null) =
    Message.User(id = id, content = "u$id", createdAt = 0, parentId = parent, selectedChildId = child)

private fun a(id: String, child: String? = null, parent: String? = null) =
    Message.Assistant(id = id, createdAt = 0, status = ReplyStatus.DONE, parentId = parent, selectedChildId = child)

/** 编辑 / 重生成后，被替换的旧分支不应再出现在可见链上。 */
class BranchEditTest {

    // 线性树：u1 -> a1 -> u2 -> a2
    private fun linearSession(): Session = Session(
        id = "s", title = "", createdAt = 0, updatedAt = 0,
        messages = listOf(
            u("u1", child = "a1"),
            a("a1", child = "u2", parent = "u1"),
            u("u2", child = "a2", parent = "a1"),
            a("a2", parent = "u2"),
        ),
        rootMessageId = "u1",
    )

    @Test
    fun `edit middle message swaps branch off old user and old reply`() {
        // 编辑 u2 重提：新 u2' -> a2' 挂到父节点 a1 之下
        val edited = appendBranch(
            linearSession(), "a1",
            listOf(u("u2n", parent = "a1", child = "a2n"), a("a2n", parent = "u2n")),
        )
        val visible = visibleMessages(edited).map { it.id }
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visible)
        assertTrue("旧 u2 不应在可见链", "u2" !in visible)
        assertTrue("旧 a2 不应在可见链", "a2" !in visible)
    }

    @Test
    fun `edit root message replaces whole prior chain`() {
        val edited = appendBranch(
            linearSession(), null,
            listOf(u("u1n", parent = null, child = "a1n"), a("a1n", parent = "u1n")),
        )
        val visible = visibleMessages(edited).map { it.id }
        assertEquals(listOf("u1n", "a1n"), visible)
        assertTrue("旧根链不应残留", "u1" !in visible && "a1" !in visible)
    }

    @Test
    fun `regenerate reply leaves old reply out of visible chain`() {
        val regen = appendBranch(
            linearSession(), "u2",
            listOf(a("a2n", parent = "u2")),
        )
        val visible = visibleMessages(regen).map { it.id }
        assertEquals(listOf("u1", "a1", "u2", "a2n"), visible)
        assertTrue("旧 a2 不应在可见链", "a2" !in visible)
    }

    /** 未规范化的旧线性会话（rootMessageId=null、parentId/child 未回填）编辑中间轮：
     *  父节点应按规范化后的链定位到 a1，保留前文 u1/a1，旧 u2/a2 退出可见链。 */
    @Test
    fun `edit middle message on unnormalized linear session keeps prior turns`() {
        val raw = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            // 旧线性消息：parentId/selectedChildId 均为默认 null
            messages = listOf(
                Message.User(id = "u1", content = "u1", createdAt = 0),
                Message.Assistant(id = "a1", createdAt = 0, status = ReplyStatus.DONE),
                Message.User(id = "u2", content = "u2", createdAt = 0),
                Message.Assistant(id = "a2", createdAt = 0, status = ReplyStatus.DONE),
            ),
        )
        // 复刻 editMessage 新逻辑：先规范化会话，再在可见链上定位 original 取其 parentId
        val normalized = raw.normalized()
        val path = visibleMessages(normalized)
        val index = path.indexOfFirst { it.id == "u2" }
        val original = path[index] as Message.User
        val edited = appendBranch(raw, original.parentId, listOf(
            Message.User(id = "u2n", content = "u2n", createdAt = 0),
            Message.Assistant(id = "a2n", createdAt = 0, status = ReplyStatus.DONE),
        ))
        val visible = visibleMessages(edited).map { it.id }
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visible)
        assertTrue("旧 u2 不应在可见链", "u2" !in visible)
        assertTrue("旧 a2 不应在可见链", "a2" !in visible)
    }
}
