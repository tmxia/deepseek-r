package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.data.FileAttachment
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.sessionMatchesQuery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSearchTest {

    @Test
    fun matchesTitleUserMessageAssistantTextThinkingSourcesAndAttachmentNames() {
        val session = Session(
            id = "s1",
            title = "Quantum Mechanics Notes",
            createdAt = 1L,
            updatedAt = 2L,
            messages = listOf(
                Message.User(
                    id = "u1",
                    content = "Explain Schrödinger wave equation briefly.",
                    createdAt = 1L,
                    files = listOf(FileAttachment(id = "f1", name = "lecture_appendix.pdf", size = 100L, isImage = false)),
                ),
                Message.Assistant(
                    id = "a1",
                    createdAt = 2L,
                    status = ReplyStatus.DONE,
                    blocks = listOf(
                        ReplyBlock.Thinking("Recall Hamiltonian eigenvalue formulation"),
                        ReplyBlock.Text("Time-dependent form uses iℏ ∂ψ/∂t."),
                    ),
                ),
            ),
        )

        assertTrue(sessionMatchesQuery(session, ""))
        assertTrue(sessionMatchesQuery(session, "   "))
        assertTrue(sessionMatchesQuery(session, "mechanics"))
        assertTrue(sessionMatchesQuery(session, "schrödinger"))
        assertTrue(sessionMatchesQuery(session, "lecture_appendix"))
        assertTrue(sessionMatchesQuery(session, "Hamiltonian"))
        assertTrue(sessionMatchesQuery(session, "Time-dependent"))
        assertFalse(sessionMatchesQuery(session, "nonexistent keyword"))
    }
}
