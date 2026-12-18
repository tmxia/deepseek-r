package io.github.tmxia.deepseekr.data

import kotlinx.serialization.json.Json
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

    /** 三轮会话：编辑中间轮 u2，其后整条旧子树（旧 a2 及第三轮 u3/a3）都应退出可见链。 */
    @Test
    fun `edit middle prunes entire old subtree after the edited turn`() {
        val threeTurn = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", child = "u3", parent = "u2"),
                u("u3", child = "a3", parent = "a2"),
                a("a3", parent = "u3"),
            ),
            rootMessageId = "u1",
        )
        val edited = appendBranch(
            threeTurn, "a1",
            listOf(u("u2n", parent = "a1", child = "a2n"), a("a2n", parent = "u2n")),
        )
        val visible = visibleMessages(edited).map { it.id }
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visible)
        listOf("u2", "a2", "u3", "a3").forEach {
            assertTrue("旧子树 $it 不应在可见链", it !in visible)
        }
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

    /** 编辑中间轮时，旧提问及其后整条旧子树必须从 messages 物理移除（不可切回），
     *  而不只是退出可见链。 */
    @Test
    fun `edit middle turn physically removes old subtree from messages`() {
        val threeTurn = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", child = "u3", parent = "u2"),
                u("u3", child = "a3", parent = "a2"),
                a("a3", parent = "u3"),
            ),
            rootMessageId = "u1",
        )
        // 复刻 editMessage：先裁掉 u2 整棵子树，再挂新提问 + 新回答。
        val pruneIds = collectSubtreeIds(threeTurn.messages, "u2")
        val pruned = threeTurn.copy(messages = threeTurn.messages.filter { it.id !in pruneIds })
        val edited = appendBranch(
            pruned, "a1",
            listOf(u("u2n", parent = "a1", child = "a2n"), a("a2n", parent = "u2n")),
        )
        val visible = visibleMessages(edited).map { it.id }
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visible)
        val remaining = edited.messages.map { it.id }.toSet()
        listOf("u2", "a2", "u3", "a3").forEach {
            assertTrue("旧子树 $it 必须物理移除", it !in remaining)
        }
        // 前文不得被误删
        listOf("u1", "a1").forEach { assertTrue("前文 $it 应保留", it in remaining) }
    }

    @Test
    fun `branch tree survives JSON round trip keeping selected chain`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; classDiscriminator = "type" }
        val branch = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2p", parent = "a1"),
                a("a2", parent = "u2"),
                a("a2p", parent = "u2"),
            ),
            rootMessageId = "u1",
        )
        val restored = json.decodeFromString(
            Session.serializer(), json.encodeToString(Session.serializer(), branch),
        )
        val visible = visibleMessages(restored).map { it.id }
        assertEquals(listOf("u1", "a1", "u2", "a2p"), visible)
        assertTrue("旧回答 a2 不应在可见链", "a2" !in visible)
    }

    /** 双向分叉会话编辑中间轮：被编辑提问自身子树连同同父并列分叉全部物理移除，
     *  保留消息不得有指向已删节点的悬挂 parentId / selectedChildId，可见链连续不断。 */
    @Test
    fun `edit turn on branching tree leaves no dangling references`() {
        // 主链 u1-a1-u2-a2-u3-a3；旁路：a1->u2b（并列提问分叉）、u2->a2b（重生版本）、a2->u3b（追问）。
        val sess = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", child = "u3", parent = "u2"),
                u("u3", child = "a3", parent = "a2"),
                a("a3", parent = "u3"),
                u("u2b", parent = "a1"),
                a("a2b", parent = "u2"),
                u("u3b", parent = "a2"),
            ),
            rootMessageId = "u1",
            contextCheckpoints = listOf(
                ContextCheckpoint(replyId = "a2", summary = "cp-a2"),
                ContextCheckpoint(replyId = "a3", summary = "cp-a3"),
            ),
        )
        // 复刻 editMessage：规范化 → 定位 original → 裁同父全部兄弟分支 → 挂新提问+新回答。
        val normalized = sess.normalized()
        val original = normalized.messages.first { it.id == "u2" }
        val pruneIds = collectSiblingSubtreeIds(normalized.messages, original.id)
        val pruned = normalized.copy(
            messages = normalized.messages.filter { it.id !in pruneIds },
            contextCheckpoints = normalized.contextCheckpoints.filter { it.replyId !in pruneIds },
        )
        val question = Message.User(id = "u2n", content = "new", createdAt = 0)
        val reply = Message.Assistant(id = "a2n", createdAt = 0, status = ReplyStatus.DONE)
        val edited = appendBranch(pruned, original.parentId, listOf(question, reply))

        val kept = edited.messages.map { it.id }.toSet()
        // 无悬挂引用：parentId / selectedChildId 必须仍指向保留节点。
        edited.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 指向已删节点", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue("selectedChildId ${m.selectedChildId} 指向已删节点", m.selectedChildId in kept)
        }
        // 被删子树连同同父并列分叉物理移除（含其下旁路版本/追问）。
        listOf("u2", "a2", "u3", "a3", "a2b", "u3b", "u2b").forEach {
            assertTrue("$it 必须物理移除", it !in kept)
        }
        // 前文与新链保留。
        listOf("u1", "a1", "u2n", "a2n").forEach {
            assertTrue("$it 应保留", it in kept)
        }
        // 可见链连续，无断链/悬空。
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visibleMessages(edited).map { it.id })
        // 被删回复的 checkpoint 一并清理，无悬挂 replyId。
        edited.contextCheckpoints.forEach { cp -> assertTrue("checkpoint ${cp.replyId} 悬挂", cp.replyId in kept) }
    }

    /** 编辑根提问：整棵旧链清空重建，不得残留悬挂引用。 */
    @Test
    fun `edit root rebuilds whole session without dangling refs`() {
        val sess = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", parent = "u2"),
                a("a2b", parent = "u2"),
            ),
            rootMessageId = "u1",
            contextCheckpoints = listOf(ContextCheckpoint(replyId = "a2", summary = "cp")),
        )
        val normalized = sess.normalized()
        val original = normalized.messages.first { it.id == "u1" }
        val pruneIds = collectSubtreeIds(normalized.messages, original.id)
        val pruned = normalized.copy(
            messages = normalized.messages.filter { it.id !in pruneIds },
            contextCheckpoints = normalized.contextCheckpoints.filter { it.replyId !in pruneIds },
        )
        val question = Message.User(id = "u1n", content = "new root", createdAt = 0)
        val reply = Message.Assistant(id = "a1n", createdAt = 0, status = ReplyStatus.DONE)
        val edited = appendBranch(pruned, original.parentId, listOf(question, reply))

        val kept = edited.messages.map { it.id }.toSet()
        edited.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 悬挂", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue("selectedChildId ${m.selectedChildId} 悬挂", m.selectedChildId in kept)
        }
        listOf("u1", "a1", "u2", "a2", "a2b").forEach { assertTrue("$it 必须移除", it !in kept) }
        assertEquals(listOf("u1n", "a1n"), visibleMessages(edited).map { it.id })
        assertTrue("根编辑后无残留 checkpoint", edited.contextCheckpoints.isEmpty())
    }

    /** 未归一化旧线性会话（parentId 未回填）编辑中间轮：必须先归一化再裁子树，
     *  否则沿原始 messages 收集只能拿到被编辑提问自身，后续旧回答残留。 */
    @Test
    fun `edit middle on unnormalized session prunes later turns via normalized tree`() {
        val raw = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                Message.User(id = "u1", content = "u1", createdAt = 0),
                Message.Assistant(id = "a1", createdAt = 0, status = ReplyStatus.DONE),
                Message.User(id = "u2", content = "u2", createdAt = 0),
                Message.Assistant(id = "a2", createdAt = 0, status = ReplyStatus.DONE),
            ),
        )
        // 复刻加固后 editMessage：base = it.normalized()，裁剪作用于归一化树。
        val base = raw.normalized()
        val original = base.messages.first { it.id == "u2" }
        val pruneIds = collectSubtreeIds(base.messages, original.id)
        val pruned = base.copy(messages = base.messages.filter { it.id !in pruneIds })
        val question = Message.User(id = "u2n", content = "edited", createdAt = 0)
        val reply = Message.Assistant(id = "a2n", createdAt = 0, status = ReplyStatus.DONE)
        val edited = appendBranch(pruned, original.parentId, listOf(question, reply))

        val kept = edited.messages.map { it.id }.toSet()
        assertTrue("旧 u2 必须物理移除", "u2" !in kept)
        assertTrue("旧 a2 必须物理移除（未归一化兜底）", "a2" !in kept)
        assertTrue("前文 u1 保留", "u1" in kept)
        assertTrue("前文 a1 保留", "a1" in kept)
        edited.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 悬挂", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue("selectedChildId ${m.selectedChildId} 悬挂", m.selectedChildId in kept)
        }
        assertEquals(listOf("u1", "a1", "u2n", "a2n"), visibleMessages(edited).map { it.id })
    }

    /** 重新生成（不改提问）：同一提问下全部旧回答版本及各自下游追问旁路必须物理移除，
     *  只保留提问本身，挂新回答；保留消息不得有指向已删节点的悬挂引用。 */
    @Test
    fun `regenerate prunes all old reply versions and their subtrees`() {
        // 主链 u1-a1-u2-a2-u3-a3；u2 旁路旧版本 a2b；a2 下追问 u3；a2b 下旁路追问 u3b。
        val sess = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", child = "u3", parent = "u2"),
                u("u3", child = "a3", parent = "a2"),
                a("a3", parent = "u3"),
                a("a2b", parent = "u2"),
                u("u3b", parent = "a2b"),
                a("a3b", parent = "u3b"),
            ),
            rootMessageId = "u1",
            contextCheckpoints = listOf(
                ContextCheckpoint(replyId = "a2", summary = "cp-a2"),
                ContextCheckpoint(replyId = "a3", summary = "cp-a3"),
                ContextCheckpoint(replyId = "a3b", summary = "cp-a3b"),
            ),
        )
        // 复刻 regenerateReply：归一化 → 裁提问下全部旧回答子树 → 挂新回答。
        val base = sess.normalized()
        val questionId = "u2"
        val pruneIds = collectReplyPruneIds(base.messages, questionId)
        val pruned = base.copy(
            messages = base.messages.filter { it.id !in pruneIds },
            contextCheckpoints = base.contextCheckpoints.filter { it.replyId !in pruneIds },
        )
        val fresh = Message.Assistant(id = "a2n", createdAt = 0, status = ReplyStatus.DONE)
        val edited = appendBranch(pruned, questionId, listOf(fresh))

        val kept = edited.messages.map { it.id }.toSet()
        // 旧回答版本及其下游追问全部移除。
        listOf("a2", "u3", "a3", "a2b", "u3b", "a3b").forEach {
            assertTrue("$it 必须物理移除", it !in kept)
        }
        // 提问与前文保留。
        listOf("u1", "a1", "u2", "a2n").forEach {
            assertTrue("$it 应保留", it in kept)
        }
        // 无悬挂引用。
        edited.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 指向已删节点", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue("selectedChildId ${m.selectedChildId} 指向已删节点", m.selectedChildId in kept)
        }
        assertEquals(listOf("u1", "a1", "u2", "a2n"), visibleMessages(edited).map { it.id })
        // 被删回复的 checkpoint 一并清理，无悬挂 replyId。
        edited.contextCheckpoints.forEach { cp -> assertTrue("checkpoint ${cp.replyId} 悬挂", cp.replyId in kept) }
    }

    /** 连续两次重新生成：上一轮刚生成的回答也应被下一轮裁掉，旧版本不累积、不残留。 */
    @Test
    fun `consecutive regenerations do not accumulate old reply versions`() {
        var sess = Session(
            id = "s", title = "", createdAt = 0, updatedAt = 0,
            messages = listOf(
                u("u1", child = "a1"),
                a("a1", child = "u2", parent = "u1"),
                u("u2", child = "a2", parent = "a1"),
                a("a2", parent = "u2"),
            ),
            rootMessageId = "u1",
        )
        // 第一次重生：裁旧 a2，挂 a2n。
        val prune1 = collectReplyPruneIds(sess.messages, "u2")
        val pruned1 = sess.copy(messages = sess.messages.filter { it.id !in prune1 })
        sess = appendBranch(pruned1, "u2", listOf(a("a2n", parent = "u2")))
        // 第二次重生：裁掉 a2n，挂 a2n2。
        val prune2 = collectReplyPruneIds(sess.messages, "u2")
        val pruned2 = sess.copy(messages = sess.messages.filter { it.id !in prune2 })
        sess = appendBranch(pruned2, "u2", listOf(a("a2n2", parent = "u2")))

        val kept = sess.messages.map { it.id }.toSet()
        assertTrue("首轮旧回答 a2 必须移除", "a2" !in kept)
        assertTrue("上一轮回答 a2n 必须移除", "a2n" !in kept)
        assertTrue("最新回答 a2n2 保留", "a2n2" in kept)
        assertEquals(listOf("u1", "a1", "u2", "a2n2"), visibleMessages(sess).map { it.id })
        sess.messages.forEach { m ->
            if (m.parentId != null) assertTrue("parentId ${m.parentId} 悬挂", m.parentId in kept)
            if (m.selectedChildId != null) assertTrue("selectedChildId ${m.selectedChildId} 悬挂", m.selectedChildId in kept)
        }
    }
}
