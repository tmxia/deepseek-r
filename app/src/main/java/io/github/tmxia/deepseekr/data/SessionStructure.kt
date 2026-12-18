package io.github.tmxia.deepseekr.data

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

/**
 * 会话历史分支树节点：提问节点下挂其全部回复版本（含未选中的历史分支）。
 * [ReplyNode.isSelected] 标记该回复是否在当前可见链路上；[branchIndex]/[branchTotal] 用于多版本序号展示。
 */
sealed interface HistoryTreeNode {
    val id: String
    val createdAt: Long

    data class QuestionNode(
        val msg: Message.User,
        val replies: List<HistoryTreeNode.ReplyNode>,
    ) : HistoryTreeNode {
        override val id: String get() = msg.id
        override val createdAt: Long get() = msg.createdAt
    }

    data class ReplyNode(
        val msg: Message.Assistant,
        val isSelected: Boolean,
        val branchIndex: Int,
        val branchTotal: Int,
    ) : HistoryTreeNode {
        override val id: String get() = msg.id
        override val createdAt: Long get() = msg.createdAt
    }
}

/**
 * 由全量消息构建分支树：以用户提问为节点，其下挂 parentId 指向该提问的全部助手回复版本。
 * 未选中分支也纳入树，便于在导航面板里查看并切换到历史版本。
 */
fun buildHistoryTree(session: Session): List<HistoryTreeNode.QuestionNode> {
    // 先归一化回填父子关系：旧线性/导入会话若 parentId 缺失，直接按原始消息分组会
    // 把同一提问的多版本回复拆散、误判成单版本。normalized 对已规范会话为原样返回。
    val normalized = session.normalized()
    val messages = normalized.messages
    if (messages.isEmpty()) return emptyList()
    val selectedIds = visibleMessageIds(normalized).toHashSet()
    val repliesByParent = messages.filterIsInstance<Message.Assistant>()
        .groupBy { it.parentId }
    val questions = messages.filterIsInstance<Message.User>()
    return questions.map { user ->
        val branchList = repliesByParent[user.id].orEmpty()
        val total = branchList.size
        val replies = branchList
            .mapIndexed { index, reply ->
                HistoryTreeNode.ReplyNode(
                    msg = reply,
                    isSelected = reply.id in selectedIds,
                    branchIndex = index + 1,
                    branchTotal = total,
                )
            }
        HistoryTreeNode.QuestionNode(msg = user, replies = replies)
    }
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
