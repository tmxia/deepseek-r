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
 * 会话历史分支树节点：按 parentId 递归挂接全部消息（含未选中的旁路分叉）。
 * 不区分提问/回复层级：U 与 A 交替嵌套，分叉既可出现在 U 下（重生成多版本），
 * 也可出现在 A 下（从某条回答继续追问）。
 */
data class HistoryNode(
    val msg: Message,
    val children: List<HistoryNode>,
) {
    val id: String get() = msg.id
    val isAssistant: Boolean get() = msg is Message.Assistant
}

/**
 * 由全量消息递归构建分支树：子节点 = parentId 指向该消息的全部消息。
 * 根节点取 parentId 为空的消息；旧线性会话若全为空，取首条兜底。
 */
fun buildMessageTree(session: Session): List<HistoryNode> {
    val normalized = session.normalized()
    val msgs = normalized.messages
    if (msgs.isEmpty()) return emptyList()
    val byParent = msgs.groupBy { it.parentId }
    fun build(msg: Message): HistoryNode =
        HistoryNode(msg, byParent[msg.id].orEmpty().map(::build))
    val roots = msgs.filter { it.parentId == null }.ifEmpty { listOf(msgs.first()) }
    return roots.map(::build)
}

/**
 * 把分支树 DFS 打平为同级全量节点列表：历史树面板据此一行行平铺，
 * 不再按父子层级缩进、也不做折叠隐藏。
 */
fun flattenMessageTree(session: Session): List<HistoryNode> {
    val out = ArrayList<HistoryNode>()
    fun dfs(node: HistoryNode) {
        out.add(node)
        node.children.forEach(::dfs)
    }
    buildMessageTree(session).forEach(::dfs)
    return out
}

/** 当前可见链上的消息 id 集合：面板据此区分链上/旁路着色。 */
fun visibleMessageIdSet(session: Session): Set<String> =
    visibleMessageIds(session.normalized()).toHashSet()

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
