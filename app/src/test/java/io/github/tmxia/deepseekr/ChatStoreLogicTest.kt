package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.data.DraftAttachment
import io.github.tmxia.deepseekr.data.FileAttachment
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.SessionSummary
import io.github.tmxia.deepseekr.data.groupSessions
import io.github.tmxia.deepseekr.data.mergeReplyKeepTerminal
import io.github.tmxia.deepseekr.data.orphanAttachmentPaths
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.data.toAssistantMessageParam
import io.github.tmxia.deepseekr.data.visibleMessageIds
import io.github.tmxia.deepseekr.data.visibleMessages
import io.github.tmxia.deepseekr.ui.input.NormalizedCrop
import io.github.tmxia.deepseekr.ui.session.clampMenuTopPx
import io.github.tmxia.deepseekr.ui.session.defaultThinkingExpanded
import io.github.tmxia.deepseekr.ui.session.replyGrowthKey
import io.github.tmxia.deepseekr.ui.session.shouldAutoReadOnDone
import io.github.tmxia.deepseekr.ui.session.thinkingDurationSeconds
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private fun user(id: String, child: String? = null, parent: String? = null) =
    Message.User(id = id, content = "u$id", createdAt = 0, parentId = parent, selectedChildId = child)

private fun assistant(id: String, child: String? = null, parent: String? = null) =
    Message.Assistant(id = id, createdAt = 0, status = ReplyStatus.DONE, parentId = parent, selectedChildId = child)

class VisibleMessagesTest {

    @Test
    fun emptySessionHasNoVisibleMessages() {
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0)
        assertTrue(visibleMessages(s).isEmpty())
    }

    @Test
    fun linearSessionReturnsAllMessages() {
        val msgs = listOf(user("a"), assistant("b"), user("c"))
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs)
        assertEquals(msgs, visibleMessages(s))
    }

    @Test
    fun branchedSessionFollowsSelectedChildChain() {
        // root u1 -> a1; regenerate produced u1 -> a2; a2 selected
        val msgs = listOf(
            user("u1", child = "a1"),
            assistant("a1", parent = "u1"),
            assistant("a2", parent = "u1"),
        )
        // select a2 as u1's child
        val sel = msgs.map { if (it.id == "u1") user("u1", child = "a2") else it }
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = sel, rootMessageId = "u1")
        assertEquals(listOf("u1", "a2"), visibleMessages(s).map { it.id })
    }

    @Test
    fun visibleMessageIdsMatchesVisibleMessages() {
        val msgs = listOf(
            user("u1", child = "a1"),
            assistant("a1", parent = "u1"),
            assistant("a2", parent = "u1"),
        )
        val sel = msgs.map { if (it.id == "u1") user("u1", child = "a2") else it }
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = sel, rootMessageId = "u1")
        assertEquals(visibleMessages(s).map { it.id }, visibleMessageIds(s))
    }

    @Test
    fun visibleMessageIdsFlatOrderForRootlessSession() {
        val msgs = listOf(user("a"), assistant("b"), user("c"))
        val s = Session(id = "s", title = "", createdAt = 0, updatedAt = 0, messages = msgs)
        assertEquals(listOf("a", "b", "c"), visibleMessageIds(s))
    }

    @Test
    fun visibleMessageIdsEmptyForEmptySession() {
        assertTrue(visibleMessageIds(Session(id = "s", title = "", createdAt = 0, updatedAt = 0)).isEmpty())
    }
}

class ReplyTextTest {

    @Test
    fun concatenatesTextBlocksOnly() {
        val reply = Message.Assistant(
            id = "r", createdAt = 0, status = ReplyStatus.DONE,
            blocks = listOf(
                ReplyBlock.Thinking("think"),
                ReplyBlock.Text("hello "),
                ReplyBlock.Text("world"),
            ),
        )
        assertEquals("hello world", replyText(reply))
    }
}

class GroupSessionsTest {

    @Test
    fun groupsByRecency() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val sessions = listOf(
            SessionSummary("1", "", 0, now),
            SessionSummary("2", "", 0, now - day),
            SessionSummary("3", "", 0, now - 10 * day),
        )
        val groups = groupSessions(sessions, now)
        assertEquals(
            listOf("sessionHistoryTimelineLabelToday",
                "sessionHistoryTimelineLabelYesterday",
                "sessionHistoryTimelineLabel30days"),
            groups.map { it.first },
        )
    }
}

class ThinkingDurationTest {

    @Test
    fun prefersElapsedSecondsWhenPresentAndStartedAtMissing() {
        val block = ReplyBlock.Thinking(thinking = "t", elapsedSeconds = 12L, startedAt = null, endedAt = null)
        assertEquals(12L, thinkingDurationSeconds(block, now = 1_795_000_000_000L))
    }

    @Test
    fun clampsElapsedSecondsBelowOneToOne() {
        val block = ReplyBlock.Thinking(thinking = "t", elapsedSeconds = 0L)
        assertEquals(1L, thinkingDurationSeconds(block, now = 1_795_000_000_000L))
    }

    @Test
    fun usesTimestampsWhenElapsedSecondsAbsent() {
        val block = ReplyBlock.Thinking(thinking = "t", startedAt = 10_000L, endedAt = 14_400L)
        assertEquals(4L, thinkingDurationSeconds(block, now = 99_999L))
    }

    @Test
    fun returnsNullWhenBothElapsedSecondsAndStartedAtMissing() {
        val block = ReplyBlock.Thinking(thinking = "t", startedAt = null, endedAt = null)
        assertNull(thinkingDurationSeconds(block, now = 1_795_000_000_000L))
    }
}

class AssistantParamSerializationTest {

    @Test
    fun concatenatesConsecutiveTextBlocksInSingleJsonBlock() {
        val msg = Message.Assistant(
            id = "a1",
            createdAt = 0,
            status = ReplyStatus.DONE,
            blocks = listOf(
                ReplyBlock.Thinking("hmm"),
                ReplyBlock.Text("hello "),
                ReplyBlock.Text("world"),
                ReplyBlock.Text("!"),
            ),
        )
        val param = toAssistantMessageParam(msg)
        val content = param["content"]!!.jsonArray
        assertEquals(1, content.size)
        val first = content[0].jsonObject
        assertEquals("text", first["type"]!!.jsonPrimitive.content)
        assertEquals("hello world!", first["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun skipsTemplateBlocksAndPreservesSignedReadLink() {
        val signedUse = ReplyBlock.Tool(buildJsonObject {
            put("type", "server_tool_use")
            put("id", "tu1")
            put("kind", "read_link")
            put("name", "read_link")
            putJsonObject("input") { put("url", "https://example.com") }
        })
        val signedRes = ReplyBlock.Tool(buildJsonObject {
            put("type", "web_fetch_tool_result")
            put("tool_use_id", "tu1")
            put("kind", "read_link")
            put("signature", "sig-ok")
            putJsonObject("content") { put("type", "web_fetch_result") }
        })
        val unsignedUse = ReplyBlock.Tool(buildJsonObject {
            put("type", "server_tool_use")
            put("id", "tu2")
            put("kind", "read_link")
            put("name", "read_link")
            putJsonObject("input") { put("url", "https://unsigned.com") }
        })
        val unsignedRes = ReplyBlock.Tool(buildJsonObject {
            put("type", "web_fetch_tool_result")
            put("tool_use_id", "tu2")
            put("kind", "read_link")
            putJsonObject("content") { put("type", "web_fetch_result") }
        })
        val msg = Message.Assistant(
            id = "a2",
            createdAt = 0,
            status = ReplyStatus.DONE,
            blocks = listOf(
                ReplyBlock.Text("tpl", isTemplate = true),
                ReplyBlock.Text("part1"),
                signedUse,
                signedRes,
                unsignedUse,
                unsignedRes,
                ReplyBlock.Text("part2"),
            ),
        )
        val content = toAssistantMessageParam(msg)["content"]!!.jsonArray
        assertEquals(4, content.size)
        assertEquals("part1", content[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("tu1", content[1].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("tu1", content[2].jsonObject["tool_use_id"]!!.jsonPrimitive.content)
        assertEquals("part2", content[3].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun trimsLongHistoryToolResultButKeepsCurrentRound() {
        val longText = "x".repeat(2000)
        val use = ReplyBlock.Tool(buildJsonObject {
            put("type", "server_tool_use")
            put("id", "tu1")
            put("kind", "read_link")
            putJsonObject("input") { put("url", "https://example.com") }
        })
        val res = ReplyBlock.Tool(buildJsonObject {
            put("type", "web_fetch_tool_result")
            put("tool_use_id", "tu1")
            put("kind", "read_link")
            put("signature", "sig-ok")
            putJsonObject("content") {
                put("type", "web_fetch_result")
                putJsonObject("content") { put("text", longText) }
            }
        })
        val msg = Message.Assistant(
            id = "a3", createdAt = 0, status = ReplyStatus.DONE, blocks = listOf(use, res),
        )

        fun extracted(trim: Boolean): String {
            val content = toAssistantMessageParam(msg, trimLongToolResults = trim)["content"]!!.jsonArray
            val resBlock = content.first {
                it.jsonObject["tool_use_id"]?.jsonPrimitive?.content == "tu1"
            }
            return resBlock.jsonObject["content"]!!.jsonObject["content"]!!
                .jsonObject["text"]!!.jsonPrimitive.content
        }

        val trimmed = extracted(true)
        assertTrue(trimmed.length < longText.length)
        assertTrue(trimmed.contains("已截断"))
        assertEquals(longText, extracted(false))
    }
}

class ReplyGrowthKeyTest {

    @Test
    fun keyIncreasesOnThinkingAndTextDeltas() {
        val t1 = Message.Assistant(
            id = "a", createdAt = 0, status = ReplyStatus.STREAMING,
            blocks = listOf(ReplyBlock.Thinking("step 1")),
        )
        val t2 = t1.copy(blocks = listOf(ReplyBlock.Thinking("step 1, step 2")))
        val t3 = t2.copy(blocks = t2.blocks + ReplyBlock.Text("answer"))
        assertTrue(replyGrowthKey(t2) > replyGrowthKey(t1))
        assertTrue(replyGrowthKey(t3) > replyGrowthKey(t2))
    }
}

class OrphanAttachmentPathsTest {

    @Test
    fun deletesUnsharedFilesAndPreservesSharedOnes() {
        val f1 = FileAttachment(id = "f1", name = "a.png", size = 100L, isImage = true, localPath = "/app/files/attaches/a.png")
        val shared = FileAttachment(id = "f2", name = "s.png", size = 200L, isImage = true, localPath = "/app/files/attaches/s.png")
        val draftOnly = DraftAttachment(id = "d1", name = "d.png", mimeType = "image/png", isImage = true, localPath = "/app/files/attaches/d.png")
        val removed = Session(
            id = "s1", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(Message.User(id = "u1", content = "hi", files = listOf(f1, shared), createdAt = 0)),
        )
        val kept = Session(
            id = "s2", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(Message.User(id = "u2", content = "keep", files = listOf(shared), createdAt = 0)),
        )
        val orphans = orphanAttachmentPaths(
            removed = removed,
            removedDrafts = listOf(draftOnly),
            remainingSessions = listOf(kept),
            remainingDrafts = emptyList(),
        )
        assertEquals(setOf("/app/files/attaches/a.png", "/app/files/attaches/d.png"), orphans)
    }
}

class AutoReadAndFoldThinkingTest {

    @Test
    fun triggersAutoReadOnlyOnEndTurnDoneWithTextAfterStreaming() {
        val doneMsg = Message.Assistant(
            id = "a1", createdAt = 0, status = ReplyStatus.DONE, stopReason = "end_turn",
            blocks = listOf(ReplyBlock.Text("hello")),
        )
        assertTrue(shouldAutoReadOnDone(wasStreaming = true, isLast = true, msg = doneMsg, autoRead = true))
        assertTrue(!shouldAutoReadOnDone(wasStreaming = false, isLast = true, msg = doneMsg, autoRead = true))
        assertTrue(!shouldAutoReadOnDone(wasStreaming = true, isLast = true, msg = doneMsg, autoRead = false))
        assertTrue(!shouldAutoReadOnDone(wasStreaming = true, isLast = false, msg = doneMsg, autoRead = true))
        assertTrue(!shouldAutoReadOnDone(wasStreaming = true, isLast = true, msg = doneMsg.copy(stopReason = "refusal"), autoRead = true))
        assertTrue(!shouldAutoReadOnDone(wasStreaming = true, isLast = true, msg = doneMsg.copy(blocks = emptyList()), autoRead = true))
    }

    @Test
    fun thinkingRespectsFoldSettingAfterResponseArrives() {
        assertTrue(defaultThinkingExpanded(foldThinking = true, hasResponse = false))
        assertTrue(!defaultThinkingExpanded(foldThinking = true, hasResponse = true))
        assertTrue(defaultThinkingExpanded(foldThinking = false, hasResponse = false))
        assertTrue(defaultThinkingExpanded(foldThinking = false, hasResponse = true))
    }
}

class BubbleMenuClampingTest {

    @Test
    fun clampsOverflowingBottomPositionAboveNavigationInset() {
        val clamped = clampMenuTopPx(
            rawTopPx = 2050f,
            containerHeightPx = 2160,
            menuHeightPx = 240,
            bottomInsetPx = 64f,
            marginPx = 16f,
        )
        assertEquals(2160f - 64f - 240f - 16f, clamped, 0.01f)
    }

    @Test
    fun preservesNormalPositionWithinBounds() {
        val clamped = clampMenuTopPx(
            rawTopPx = 500f,
            containerHeightPx = 2160,
            menuHeightPx = 240,
            bottomInsetPx = 64f,
            marginPx = 16f,
        )
        assertEquals(500f, clamped, 0.01f)
    }
}

class NormalizedCropTest {

    @Test
    fun rotate90FourTimesRestoresOriginalCropRect() {
        val original = NormalizedCrop(turns = 0, left = 0.1f, top = 0.2f, right = 0.6f, bottom = 0.5f)
        val r1 = original.rotated90Ccw()
        assertEquals(1, r1.turns)
        assertEquals(0.2f, r1.left, 0.001f)
        assertEquals(0.4f, r1.top, 0.001f)
        assertEquals(0.5f, r1.right, 0.001f)
        assertEquals(0.9f, r1.bottom, 0.001f)
        val r4 = r1.rotated90Ccw().rotated90Ccw().rotated90Ccw()
        assertEquals(0, r4.turns)
        assertEquals(original.left, r4.left, 0.001f)
        assertEquals(original.top, r4.top, 0.001f)
        assertEquals(original.right, r4.right, 0.001f)
        assertEquals(original.bottom, r4.bottom, 0.001f)
    }

    @Test
    fun resizeAndMoveClampWithinUnitBoundsAndMinSize() {
        val moved = NormalizedCrop(0, 0.2f, 0.2f, 0.6f, 0.6f).resizeOrMove(0, 0, 0.8f, -0.5f)
        assertEquals(0.6f, moved.left, 0.001f)
        assertEquals(1.0f, moved.right, 0.001f)
        assertEquals(0.0f, moved.top, 0.001f)
        assertEquals(0.4f, moved.bottom, 0.001f)

        val resized = NormalizedCrop(0, 0.2f, 0.2f, 0.8f, 0.8f).resizeOrMove(-1, -1, 0.9f, 0.9f, minSize = 0.1f)
        assertEquals(0.7f, resized.left, 0.001f)
        assertEquals(0.7f, resized.top, 0.001f)
    }
}

class ReplyTerminalGuardTest {
    private fun assistant(status: ReplyStatus) =
        Message.Assistant(id = "r1", createdAt = 0, status = status, parentId = "q1")

    @Test
    fun doneNotRevertedByStreamingSnapshot() {
        val done = assistant(ReplyStatus.DONE)
        val streaming = assistant(ReplyStatus.STREAMING)
        assertSame(done, mergeReplyKeepTerminal(done, streaming))
    }

    @Test
    fun errorNotRevertedByPendingSnapshot() {
        val err = assistant(ReplyStatus.ERROR)
        val pending = assistant(ReplyStatus.PENDING)
        assertSame(err, mergeReplyKeepTerminal(err, pending))
    }

    @Test
    fun stoppedNotRevertedByStreamingSnapshot() {
        val stopped = assistant(ReplyStatus.STOPPED)
        val streaming = assistant(ReplyStatus.STREAMING)
        assertSame(stopped, mergeReplyKeepTerminal(stopped, streaming))
    }

    @Test
    fun activeSnapshotAdoptedWhenPrevStillActive() {
        val prev = assistant(ReplyStatus.PENDING)
        val next = assistant(ReplyStatus.STREAMING)
        val merged = mergeReplyKeepTerminal(prev, next)
        assertEquals(ReplyStatus.STREAMING, merged.status)
        assertEquals("q1", merged.parentId)
    }

    @Test
    fun terminalSnapshotAdoptedWhenNextTerminal() {
        val prev = assistant(ReplyStatus.STREAMING)
        val next = assistant(ReplyStatus.DONE)
        val merged = mergeReplyKeepTerminal(prev, next)
        assertEquals(ReplyStatus.DONE, merged.status)
    }
}
