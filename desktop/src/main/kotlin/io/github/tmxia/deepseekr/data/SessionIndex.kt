package io.github.tmxia.deepseekr.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 会话列表的轻量索引。它只是可重建的缓存：正文仍以各会话 JSON 为准，
 * 索引损坏、版本不符或文件缺失时直接丢弃并从会话文件扫描重建。
 */
@Serializable
data class SessionIndex(
    val version: Int = SESSION_INDEX_VERSION,
    val generatedAt: Long = 0L,
    val sessions: List<SessionIndexEntry> = emptyList(),
)

@Serializable
data class SessionIndexEntry(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messageCount: Int = 0,
    val hasRecoverableReply: Boolean = false,
    val fileBytes: Long = 0L,
    val fileModifiedAt: Long = 0L,
) {
    fun toSummary(): SessionSummary =
        SessionSummary(id = id, title = title, createdAt = createdAt, updatedAt = updatedAt)
}

const val SESSION_INDEX_VERSION = 1
const val SESSION_INDEX_FILE_NAME = "session-index.json"

internal val sessionIndexJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** 从正文生成索引项；文件大小/修改时间由存储层在确有需要时补充。 */
fun Session.toIndexEntry(
    fileBytes: Long = 0L,
    fileModifiedAt: Long = 0L,
): SessionIndexEntry = SessionIndexEntry(
    id = id,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
    messageCount = messages.size,
    hasRecoverableReply = messages.any { message ->
        message is Message.Assistant &&
            (message.status == ReplyStatus.STREAMING || message.status == ReplyStatus.PENDING)
    },
    fileBytes = fileBytes,
    fileModifiedAt = fileModifiedAt,
)

/** 按 id 覆盖更新并保持与侧栏一致的更新时间倒序。 */
fun upsertSessionIndexEntry(
    entries: List<SessionIndexEntry>,
    entry: SessionIndexEntry,
): List<SessionIndexEntry> =
    (entries.filterNot { it.id == entry.id } + entry)
        .sortedByDescending { it.updatedAt }

/** 删除磁盘上已不存在的会话索引项。 */
fun pruneSessionIndexEntries(
    entries: List<SessionIndexEntry>,
    existingIds: Set<String>,
): List<SessionIndexEntry> = entries.filter { it.id in existingIds }

/** 仅接受当前版本且能完整解析的索引；任何损坏都回退为 null。 */
fun parseSessionIndex(raw: String?): SessionIndex? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val index = sessionIndexJson.decodeFromString<SessionIndex>(raw)
        if (index.version != SESSION_INDEX_VERSION) null else index
    }.getOrNull()
}

fun encodeSessionIndex(index: SessionIndex): String =
    sessionIndexJson.encodeToString(SessionIndex.serializer(), index)
