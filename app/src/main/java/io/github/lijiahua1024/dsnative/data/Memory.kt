package io.github.lijiahua1024.dsnative.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 跨会话长期记忆条目：本机持久化，按问题关键词召回后注入系统提示。
 */
@Immutable
@Serializable
data class MemoryItem(
    val id: String,
    val text: String,
    val tags: List<String> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
)

const val MEMORY_RECALL_LIMIT = 5
const val MEMORY_MAX_TOTAL_CHARS = 600

private val memoryJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun tokenize(query: String): List<String> =
    query.lowercase()
        .split(Regex("[\\s,，。.;；、/\\|]+"))
        .filter { it.length >= 2 }

/** 单条记忆与查询的相关度打分；无查询时返回 0，交由时间序兜底。 */
fun scoreMemory(item: MemoryItem, query: String): Int {
    if (query.isBlank()) return 0
    val haystack = (item.text + " " + item.tags.joinToString(" ")).lowercase()
    var score = 0
    if (haystack.contains(query.lowercase().trim())) score += 3
    for (token in tokenize(query)) {
        if (haystack.contains(token)) score += 1
    }
    return score
}

/** 按相关度召回；同分按最近更新优先；无查询时按更新时间倒序取最近。 */
fun recallMemory(
    items: List<MemoryItem>,
    query: String,
    limit: Int = MEMORY_RECALL_LIMIT,
): List<MemoryItem> {
    if (items.isEmpty()) return emptyList()
    val scored = items.map { it to scoreMemory(it, query) }
    val sorted = scored.sortedWith(
        compareByDescending<Pair<MemoryItem, Int>> { it.second }
            .thenByDescending { it.first.updatedAt },
    )
    val picked = sorted.filter { it.second > 0 }.ifEmpty { sorted }
    return picked.take(limit).map { it.first }
}

fun serializeMemoryItems(items: List<MemoryItem>): String =
    memoryJson.encodeToString(items)

fun parseMemoryItems(raw: String?): List<MemoryItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        memoryJson.decodeFromString<List<MemoryItem>>(raw)
            .filter { it.text.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

/** 把召回记忆拼成系统提示片段；无可用记忆时返回空串。 */
fun buildMemoryPrompt(items: List<MemoryItem>): String {
    if (items.isEmpty()) return ""
    val lines = buildList {
        var total = 0
        for (item in items) {
            val tagPart = if (item.tags.isEmpty()) "" else "（${item.tags.joinToString("、")}）"
            val line = "- ${item.text}$tagPart"
            if (total + line.length > MEMORY_MAX_TOTAL_CHARS) break
            add(line)
            total += line.length
        }
    }
    if (lines.isEmpty()) return ""
    return "【长期记忆】以下是需要长期记住的用户偏好与事实，回答时保持一致：\n" + lines.joinToString("\n")
}
