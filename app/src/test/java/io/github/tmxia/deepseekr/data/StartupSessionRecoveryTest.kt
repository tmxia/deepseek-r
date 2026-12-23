package io.github.tmxia.deepseekr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private fun startupUser(id: String, parent: String? = null, child: String? = null) =
    Message.User(
        id = id,
        content = "u$id",
        createdAt = 0,
        parentId = parent,
        selectedChildId = child,
    )

private fun startupAssistant(
    id: String,
    status: ReplyStatus = ReplyStatus.DONE,
    parent: String? = null,
    child: String? = null,
    error: ReplyError? = null,
) = Message.Assistant(
    id = id,
    createdAt = 0,
    status = status,
    parentId = parent,
    selectedChildId = child,
    error = error,
)

class StartupSessionRecoveryTest {

    @Test
    fun intactCompletedSessionIsNotRewritten() {
        val session = Session(
            id = "clean",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            rootMessageId = "u1",
            messages = listOf(
                startupUser("u1", child = "a1"),
                startupAssistant("a1", parent = "u1"),
            ),
        )

        val recovered = recoverLoadedSessions(mapOf("clean" to session))["clean"]!!

        // root 已存在且无中断回复时，规范化与恢复都不应改动对象。
        assertSame(session, recovered)
        assertFalse(startupSessionNeedsPersist(session, recovered))
    }

    @Test
    fun emptyRootlessSessionDoesNotProduceAStructuralRewrite() {
        val session = Session(
            id = "empty",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            messages = emptyList(),
        )

        val recovered = recoverLoadedSessions(mapOf("empty" to session))["empty"]!!

        // rootMessageId 为 null 且消息为空时，规范化只显式写回 null，结构相等。
        assertEquals(session, recovered)
        assertFalse(startupSessionNeedsPersist(session, recovered))
    }

    @Test
    fun streamingAndPendingRepliesAreDowngradedAndMarkedForPersist() {
        val original = Session(
            id = "interrupted",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            rootMessageId = "u1",
            messages = listOf(
                startupUser("u1", child = "a1"),
                startupAssistant(
                    "a1",
                    status = ReplyStatus.STREAMING,
                    parent = "u1",
                    error = ReplyError("network", "connection lost"),
                ),
                startupAssistant(
                    "a2",
                    status = ReplyStatus.PENDING,
                    parent = "u1",
                ),
                startupAssistant("a3", status = ReplyStatus.DONE, parent = "u1"),
            ),
        )

        val recovered = recoverLoadedSessions(mapOf("interrupted" to original))["interrupted"]!!
        val byId = recovered.messages.associateBy { it.id }

        assertEquals(ReplyStatus.STOPPED, (byId.getValue("a1") as Message.Assistant).status)
        assertEquals(null, (byId.getValue("a1") as Message.Assistant).error)
        assertEquals(ReplyStatus.STOPPED, (byId.getValue("a2") as Message.Assistant).status)
        assertEquals(ReplyStatus.DONE, (byId.getValue("a3") as Message.Assistant).status)

        assertNotEquals(original, recovered)
        assertTrue(startupSessionNeedsPersist(original, recovered))
    }

    @Test
    fun repairedParentChainIsMarkedForPersist() {
        val original = Session(
            id = "broken-chain",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            rootMessageId = null,
            messages = listOf(
                startupUser("u1"),
                startupAssistant("a1"),
            ),
        )

        val recovered = recoverLoadedSessions(mapOf("broken-chain" to original))["broken-chain"]!!
        val user = recovered.messages.first() as Message.User
        val assistant = recovered.messages.last() as Message.Assistant

        assertEquals("u1", recovered.rootMessageId)
        assertEquals("a1", user.selectedChildId)
        assertEquals("u1", assistant.parentId)
        assertNotEquals(original, recovered)
        assertTrue(startupSessionNeedsPersist(original, recovered))
    }

    @Test
    fun startupPersistSetContainsOnlyActuallyChangedSessions() {
        val clean = Session(
            id = "clean",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            rootMessageId = "u1",
            messages = listOf(
                startupUser("u1", child = "a1"),
                startupAssistant("a1", parent = "u1"),
            ),
        )
        val interrupted = Session(
            id = "interrupted",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            rootMessageId = "u2",
            messages = listOf(
                startupUser("u2", child = "a2"),
                startupAssistant("a2", status = ReplyStatus.PENDING, parent = "u2"),
            ),
        )
        val brokenChain = Session(
            id = "broken",
            title = "",
            createdAt = 0,
            updatedAt = 0,
            messages = listOf(startupUser("u3"), startupAssistant("a3")),
        )
        val decoded = mapOf(
            "clean" to clean,
            "interrupted" to interrupted,
            "broken" to brokenChain,
        )

        val recovered = recoverLoadedSessions(decoded)
        val dirty = decoded.keys.filter { id ->
            startupSessionNeedsPersist(decoded.getValue(id), recovered.getValue(id))
        }.toSet()

        assertEquals(setOf("interrupted", "broken"), dirty)
    }
}
