package io.github.lijiahua1024.dsnative.data

/**
 * 可见链上的消息 id 序列：从 [Session.rootMessageId] 沿 [Message.selectedChildId] 链路取；
 * 无根节点时平铺全部消息 id。纯结构结果（只依赖父子/选中关系），可按拓扑指纹跨帧记忆，
 * 元素再从最新 [Session.messages] 解析取对象引用。
 */
fun visibleMessageIds(session: Session): List<String> {
    if (session.rootMessageId == null && session.messages.isEmpty()) return emptyList()
    val byId = session.messages.associateBy { it.id }
    val path = mutableListOf<String>()
    var id = session.rootMessageId
    while (id != null) {
        val message = byId[id] ?: break
        path.add(message.id)
        id = message.selectedChildId
    }
    if (path.isEmpty() && session.rootMessageId == null) return session.messages.map { it.id }
    return path
}

fun visibleMessages(session: Session): List<Message> {
    val ids = visibleMessageIds(session)
    if (ids.isEmpty()) return emptyList()
    val byId = session.messages.associateBy { it.id }
    return ids.mapNotNull { byId[it] }
}

fun orphanAttachmentPaths(
    removed: Session?,
    removedDrafts: List<DraftAttachment>,
    remainingSessions: Collection<Session>,
    remainingDrafts: Collection<List<DraftAttachment>>,
): Set<String> {
    val candidates = buildSet {
        removed?.messages?.forEach { m ->
            if (m is Message.User) m.files.mapNotNullTo(this) { it.localPath }
        }
        removedDrafts.forEach { add(it.localPath) }
    }
    if (candidates.isEmpty()) return emptySet()
    val referenced = buildSet {
        remainingSessions.forEach { s ->
            s.messages.forEach { m ->
                if (m is Message.User) m.files.mapNotNullTo(this) { it.localPath }
            }
        }
        remainingDrafts.forEach { list ->
            list.forEach { add(it.localPath) }
        }
    }
    return candidates - referenced
}
