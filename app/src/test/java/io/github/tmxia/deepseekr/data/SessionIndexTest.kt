package io.github.tmxia.deepseekr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionIndexTest {

    private fun user(id: String) =
        Message.User(id = id, content = "u$id", createdAt = 0)

    private fun assistant(id: String, status: ReplyStatus = ReplyStatus.DONE) =
        Message.Assistant(id = id, createdAt = 0, status = status)

    @Test
    fun indexRoundTripsWithDefaults() {
        val index = SessionIndex(
            generatedAt = 123L,
            sessions = listOf(
                SessionIndexEntry(
                    id = "s1",
                    title = "title",
                    createdAt = 1L,
                    updatedAt = 2L,
                ),
            ),
        )

        val decoded = parseSessionIndex(encodeSessionIndex(index))

        assertEquals(index, decoded)
        assertEquals(SESSION_INDEX_VERSION, decoded?.version)
        assertEquals(0, decoded?.sessions?.first()?.messageCount)
        assertFalse(decoded?.sessions?.first()?.hasRecoverableReply ?: true)
    }

    @Test
    fun corruptOrUnsupportedIndexReturnsNull() {
        assertNull(parseSessionIndex(null))
        assertNull(parseSessionIndex(""))
        assertNull(parseSessionIndex("{not json"))
        assertNull(
            parseSessionIndex(
                """{"version":999,"generatedAt":0,"sessions":[]}""",
            ),
        )
    }

    @Test
    fun upsertReplacesByIdAndKeepsUpdatedAtOrder() {
        val old = listOf(
            SessionIndexEntry("a", "A", 0L, 10L),
            SessionIndexEntry("b", "B", 0L, 20L),
        )
        val updated = SessionIndexEntry("a", "A2", 0L, 30L)

        val result = upsertSessionIndexEntry(old, updated)

        assertEquals(listOf("a", "b"), result.map { it.id })
        assertEquals("A2", result.first().title)
        assertEquals(2, result.size)
    }

    @Test
    fun pruneRemovesMissingFiles() {
        val entries = listOf(
            SessionIndexEntry("a", "", 0L, 0L),
            SessionIndexEntry("b", "", 0L, 0L),
            SessionIndexEntry("c", "", 0L, 0L),
        )

        val result = pruneSessionIndexEntries(entries, setOf("a", "c"))

        assertEquals(listOf("a", "c"), result.map { it.id })
    }

    @Test
    fun entryCountsMessagesAndFlagsInterruptedReplies() {
        val completed = Session(
            id = "done",
            title = "",
            createdAt = 0L,
            updatedAt = 0L,
            messages = listOf(user("u1"), assistant("a1")),
        )
        val streaming = Session(
            id = "streaming",
            title = "",
            createdAt = 0L,
            updatedAt = 0L,
            messages = listOf(
                user("u2"),
                assistant("a2", ReplyStatus.STREAMING),
                assistant("a3", ReplyStatus.PENDING),
            ),
        )

        val doneEntry = completed.toIndexEntry(fileBytes = 100L, fileModifiedAt = 5L)
        val streamingEntry = streaming.toIndexEntry()

        assertEquals(2, doneEntry.messageCount)
        assertFalse(doneEntry.hasRecoverableReply)
        assertEquals(100L, doneEntry.fileBytes)
        assertEquals(5L, doneEntry.fileModifiedAt)

        assertEquals(3, streamingEntry.messageCount)
        assertTrue(streamingEntry.hasRecoverableReply)
    }
}
