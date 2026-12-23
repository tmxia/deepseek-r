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

/** 冷启动加载：先修复父子链，再把进程崩溃前未结束的流式回复降级为可续写状态。 */
fun recoverLoadedSessions(decoded: Map<String, Session>): Map<String, Session> =
    decoded.mapValues { (_, session) -> recoverInterruptedReplies(session.normalized()) }

/**
 * 进程重启后，上次未完成的流式回复已无协程在跑：降级为可续写的 STOPPED，
 * 避免界面卡在永久转圈；回前台时可由 recoverInterruptedStreams 自动续写。
 * PENDING（首事件到达前被杀）同样纳入：否则磁盘上的空占位会永久三点等待，
 * 且既不进续写闸门也没有错误提示。
 */
fun recoverInterruptedReplies(session: Session): Session {
    val needsRecover = session.messages.any {
        it is Message.Assistant &&
            (it.status == ReplyStatus.STREAMING || it.status == ReplyStatus.PENDING)
    }
    if (!needsRecover) return session
    return session.copy(
        messages = session.messages.map { message ->
            if (message is Message.Assistant &&
                (message.status == ReplyStatus.STREAMING || message.status == ReplyStatus.PENDING)
            ) {
                message.copy(status = ReplyStatus.STOPPED, error = null)
            } else message
        },
    )
}

/**
 * 启动加载后是否需要把结果回写磁盘。只有规范化修复或中断恢复实际改变了会话才返回 true；
 * 旧 JSON 缺失的新字段在解码时已填入默认值，结构相等，不构成重写理由，
 * 避免每次冷启动都对所有大会话重新序列化并 fsync。
 */
fun startupSessionNeedsPersist(original: Session, loaded: Session): Boolean =
    original != loaded

/**
 * 启动全量结果与启动前内存状态合并：
 * 已存在的会话（例如启动期间产生的重命名、草稿或消息）保持更新，
 * 启动扫描期间已删除的 id 不允许被旧磁盘快照重新加入。
 */
fun mergeStartupSessions(
    current: Map<String, Session>,
    decoded: Map<String, Session>,
    removedIds: Set<String>,
): Map<String, Session> =
    current + decoded.filterKeys { it !in current && it !in removedIds }

/** 侧栏摘要只追加当前尚未出现且未被删除的会话，顺序仍由调用方统一排序。 */
fun mergeStartupSummaries(
    current: List<SessionSummary>,
    added: List<SessionSummary>,
    removedIds: Set<String>,
): List<SessionSummary> {
    val existingIds = current.mapTo(HashSet()) { it.id }
    return current + added.filter { it.id !in existingIds && it.id !in removedIds }
}

/** 启动恢复草稿时，丢弃已删除会话的文本与附件；null 是未绑定会话的全局草稿。 */
fun <V> retainSessionScopedEntries(
    entries: Map<String?, V>,
    validSessionIds: Set<String>,
): Map<String?, V> =
    entries.filterKeys { it == null || it in validSessionIds }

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
