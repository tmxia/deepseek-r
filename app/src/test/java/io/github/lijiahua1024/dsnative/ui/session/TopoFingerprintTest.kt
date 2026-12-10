package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.data.Message
import io.github.lijiahua1024.dsnative.data.ReplyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

private fun u(id: String, parent: String? = null, child: String? = null) =
    Message.User(id = id, content = "u$id", createdAt = 0, parentId = parent, selectedChildId = child)

private fun a(id: String, parent: String? = null, child: String? = null) =
    Message.Assistant(
        id = id, createdAt = 0, status = ReplyStatus.DONE,
        parentId = parent, selectedChildId = child,
    )

/** 拓扑指纹只认结构（id/parentId/selectedChildId/rootMessageId），不认正文与状态。 */
class TopoFingerprintTest {

    private fun sample() = listOf(
        u("u1", child = "a1"),
        a("a1", parent = "u1", child = "u2"),
        u("u2", parent = "a1", child = "a2"),
        a("a2", parent = "u2"),
    )

    @Test
    fun `content and status changes do not alter fingerprint`() {
        val base = sample()
        val mutated = base.map { msg ->
            when (msg) {
                is Message.User -> msg.copy(content = "全新正文 ${msg.id}")
                is Message.Assistant -> msg.copy(status = ReplyStatus.STREAMING)
            }
        }
        assertEquals(sessionTopoFingerprint("u1", base), sessionTopoFingerprint("u1", mutated))
    }

    @Test
    fun `selected child change alters fingerprint`() {
        val base = sample()
        val changed = base.map { if (it.id == "u2") (it as Message.User).copy(selectedChildId = "a9") else it }
        assertNotEquals(sessionTopoFingerprint("u1", base), sessionTopoFingerprint("u1", changed))
    }

    @Test
    fun `parent id change alters fingerprint`() {
        val base = sample()
        val changed = base.map { if (it.id == "a2") (it as Message.Assistant).copy(parentId = "u9") else it }
        assertNotEquals(sessionTopoFingerprint("u1", base), sessionTopoFingerprint("u1", changed))
    }

    @Test
    fun `list order change alters fingerprint`() {
        val base = sample()
        val reversed = base.reversed()
        assertNotEquals(sessionTopoFingerprint("u1", base), sessionTopoFingerprint("u1", reversed))
    }

    @Test
    fun `root message id change alters fingerprint`() {
        val base = sample()
        assertNotEquals(sessionTopoFingerprint("u1", base), sessionTopoFingerprint("u2", base))
    }

    @Test
    fun `empty messages reduce to root id`() {
        assertEquals("u1", sessionTopoFingerprint("u1", null))
        assertEquals("", sessionTopoFingerprint(null, null))
    }
}
