package io.github.tmxia.deepseekr.data

import io.github.tmxia.deepseekr.api.isRecoverableReplyErrorKind
import kotlinx.serialization.json.JsonPrimitive

/** 流式期是否到达一次节流落盘：有已生成内容且距上次落盘超过周期才落，空回复不重复写盘。 */
fun shouldPersistStreamSnapshot(
    now: Long,
    lastPersist: Long,
    hasContent: Boolean,
    intervalMs: Long,
): Boolean = hasContent && now - lastPersist > intervalMs

fun Session.normalized(): Session {
    if (rootMessageId != null || messages.isEmpty()) {
        return if (rootMessageId != null) this
        else copy(rootMessageId = null)
    }
    return copy(
        rootMessageId = messages.first().id,
        messages = messages.mapIndexed { index, message ->
            when (message) {
                is Message.User -> message.copy(
                    parentId = messages.getOrNull(index - 1)?.id,
                    selectedChildId = messages.getOrNull(index + 1)?.id,
                )
                is Message.Assistant -> message.copy(
                    parentId = messages.getOrNull(index - 1)?.id,
                    selectedChildId = messages.getOrNull(index + 1)?.id,
                )
            }
        },
    )
}

fun appendBranch(session: Session, parentId: String?, newMessages: List<Message>): Session {
    val normalized = session.normalized()
    val first = newMessages.first()
    val appended = newMessages.mapIndexed { index, message ->
        val parent = if (index == 0) parentId else newMessages[index - 1].id
        val child = newMessages.getOrNull(index + 1)?.id
        when (message) {
            is Message.User -> message.copy(parentId = parent, selectedChildId = child)
            is Message.Assistant -> message.copy(parentId = parent, selectedChildId = child)
        }
    }
    return normalized.copy(
        rootMessageId = if (parentId == null) first.id else normalized.rootMessageId,
        messages = normalized.messages.map { message ->
            if (message.id == parentId) {
                when (message) {
                    is Message.User -> message.copy(selectedChildId = first.id)
                    is Message.Assistant -> message.copy(selectedChildId = first.id)
                }
            } else message
        } + appended,
    )
}

/** 收集 [rootId] 及其全部后代消息 id（沿 parentId 向下遍历），用于编辑重提时彻底裁掉旧子树。 */
fun collectSubtreeIds(messages: List<Message>, rootId: String): Set<String> {
    val byParent = messages.groupBy { it.parentId }
    val stack = ArrayDeque<String>().apply { add(rootId) }
    val collected = HashSet<String>()
    while (stack.isNotEmpty()) {
        val cur = stack.removeLast()
        if (!collected.add(cur)) continue
        byParent[cur].orEmpty().forEach { stack.add(it.id) }
    }
    return collected
}

/**
 * 收集指定提问之下全部旧回答版本及其整条下游子树的消息 id。
 * 用于重新生成：同一提问下的旧回答（含历史重生的兄弟版本）及其下追问旁路全部移除，
 * 仅保留该提问本身，由新回答替换挂接。
 */
fun collectReplyPruneIds(messages: List<Message>, questionId: String): Set<String> {
    val prune = HashSet<String>()
    messages.filter { it.parentId == questionId && it is Message.Assistant }
        .forEach { prune += collectSubtreeIds(messages, it.id) }
    return prune
}

/**
 * 收集目标消息自身及其同父所有兄弟分支的整条子树 id。
 * 用于编辑重建：提交后父节点下的旧提问分叉、旧回答版本及其下游全部清除，
 * 只保留父节点本身，由新问答链全新挂接；父为 null（根）时清空全部旧根树。
 */
fun collectSiblingSubtreeIds(messages: List<Message>, messageId: String): Set<String> {
    val target = messages.find { it.id == messageId }
    val parentId = target?.parentId
    val prune = HashSet<String>()
    messages.filter { it.parentId == parentId }.forEach { sibling ->
        prune += collectSubtreeIds(messages, sibling.id)
    }
    return prune
}

fun selectVersion(session: Session, messageId: String): Session {
    val normalized = session.normalized()
    val message = normalized.messages.find { it.id == messageId } ?: return normalized
    val visible = visibleMessages(normalized)
    if (visible.none { it.parentId == message.parentId }) return normalized
    return normalized.copy(
        rootMessageId = if (message.parentId == null) message.id else normalized.rootMessageId,
        messages = normalized.messages.map { item ->
            if (item.id == message.parentId) {
                when (item) {
                    is Message.User -> item.copy(selectedChildId = message.id)
                    is Message.Assistant -> item.copy(selectedChildId = message.id)
                }
            } else item
        },
    )
}

fun isUsableReply(message: Message): Boolean =
    message is Message.Assistant &&
        (message.status == ReplyStatus.DONE || message.status == ReplyStatus.STOPPED) &&
        message.stopReason != "refusal" &&
        message.blocks.none { it is ReplyBlock.Text && it.isTemplate } &&
        replyText(message).isNotEmpty()

/**
 * 组内排序：未纳入自定义顺序的会话（新会话）按更新时间倒序排在前；
 * 已纳入的按自定义顺序排在后。
 */
fun orderSessionsWithinGroup(
    list: List<SessionSummary>,
    order: List<String>,
): List<SessionSummary> {
    if (order.isEmpty()) return list.sortedByDescending { it.updatedAt }
    val rank = order.withIndex().associate { it.value to it.index }
    val fresh = list.filter { it.id !in rank }.sortedByDescending { it.updatedAt }
    val recorded = list.filter { it.id in rank }.sortedBy { rank[it.id]!! }
    return fresh + recorded
}

/**
 * 拖拽后重建全局自定义顺序：保留其他组会话在 order 中的相对位置，
 * 本组按拖拽后的新 id 序列写入。
 */
fun rebuildSessionOrder(
    order: List<String>,
    groupIds: Set<String>,
    newGroupIds: List<String>,
): List<String> {
    val rest = order.filter { it !in groupIds }
    return rest + newGroupIds
}

fun sessionMatchesQuery(session: Session, rawQuery: String): Boolean =
    findSessionMatchSnippet(session, rawQuery) != null

fun findSessionMatchSnippet(session: Session, rawQuery: String): String? {
    val q = rawQuery.trim()
    if (q.isEmpty()) return ""
    fun extractSnippet(raw: String): String? {
        val pos = raw.indexOf(q, ignoreCase = true)
        if (pos < 0) return null
        val start = maxOf(0, pos - 16)
        val end = minOf(raw.length, pos + q.length + 52)
        val excerpt = raw.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return if (start > 0) "…$excerpt" else excerpt
    }
    for (msg in session.messages) {
        when (msg) {
            is Message.User -> {
                extractSnippet(msg.content)?.let { return it }
                msg.files.firstNotNullOfOrNull { extractSnippet(it.name) }?.let { return it }
            }
            is Message.Assistant -> {
                for (block in msg.blocks) {
                    val snip = when (block) {
                        is ReplyBlock.Text -> extractSnippet(stripProjectName(block.text))
                        is ReplyBlock.Thinking -> extractSnippet(stripProjectName(block.thinking))
                        is ReplyBlock.Tool -> null
                    }
                    if (snip != null) return snip
                }
            }
        }
    }
    return if (session.title.contains(q, ignoreCase = true)) "" else null
}

/** ref canContinueReply：被停止或到输出上限的回复可续写。 */
fun canContinueReply(reply: Message.Assistant): Boolean {
    if (!reply.prefix || reply.stopReason == "refusal" || reply.stopReason == "tool_use" ||
        reply.blocks.any { block ->
            when (block) {
                is ReplyBlock.Text -> block.isTemplate
                is ReplyBlock.Tool -> {
                    val t = (block.payload["type"] as? JsonPrimitive)?.content
                    t == "server_tool_use" || t == "web_search_tool_result" ||
                        t == "web_fetch_tool_result"
                }
                else -> false
            }
        }) {
        return false
    }
    return reply.status == ReplyStatus.STOPPED ||
        (reply.status == ReplyStatus.DONE && reply.stopReason == "max_tokens") ||
        (reply.status == ReplyStatus.ERROR && isRecoverableReplyError(reply))
}

/** 中断错误是否属于可带前缀续写的可恢复类型；鉴权/余额等不可自动续写。 */
private fun isRecoverableReplyError(reply: Message.Assistant): Boolean {
    val err = reply.error ?: return false
    return isRecoverableReplyErrorKind(err.kind, err.status)
}
