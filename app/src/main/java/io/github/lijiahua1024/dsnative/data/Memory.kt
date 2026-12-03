package io.github.lijiahua1024.dsnative.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * 跨会话长期记忆条目：本机持久化，按问题关键词召回后注入系统提示。
 * [roleIds] 为空表示通用记忆，对所有角色生效；非空时仅在匹配角色下召回。
 */
@Immutable
@Serializable
data class MemoryItem(
    val id: String,
    val text: String,
    val tags: List<String> = emptyList(),
    val roleIds: List<String> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
)

const val MEMORY_RECALL_LIMIT = 5
const val MEMORY_MAX_TOTAL_CHARS = 600
const val MEMORY_BACKUP_VERSION = 1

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

/** 记忆条目是否对指定角色生效：通用条目（roleIds 为空）始终生效。 */
fun memoryMatchesRole(item: MemoryItem, roleId: String?): Boolean =
    item.roleIds.isEmpty() || roleId == null || roleId in item.roleIds

/** 统计绑定到指定角色的记忆条目数；通用条目（roleIds 为空）不计入。 */
fun countBoundToRole(items: List<MemoryItem>, roleId: String): Int =
    items.count { roleId in it.roleIds }

/** 按相关度召回；同分按最近更新优先；无查询时按更新时间倒序取最近。可按当前生效角色过滤。 */
fun recallMemory(
    items: List<MemoryItem>,
    query: String,
    roleId: String? = null,
    limit: Int = MEMORY_RECALL_LIMIT,
): List<MemoryItem> {
    if (items.isEmpty()) return emptyList()
    val eligible = items.filter { memoryMatchesRole(it, roleId) }
    if (eligible.isEmpty()) return emptyList()
    val scored = eligible.map { it to scoreMemory(it, query) }
    val sorted = scored.sortedWith(
        compareByDescending<Pair<MemoryItem, Int>> { it.second }
            .thenByDescending { it.first.updatedAt },
    )
    val picked = sorted.filter { it.second > 0 }.ifEmpty { sorted }
    return picked.take(limit).map { it.first }
}

fun serializeMemoryItems(items: List<MemoryItem>): String =
    memoryJson.encodeToString(items)

/** 导出备份：带格式版本号的包装对象。 */
fun wrapMemoryBackup(items: List<MemoryItem>): String =
    buildJsonObject {
        put("format_version", JsonPrimitive(MEMORY_BACKUP_VERSION))
        put("items", memoryJson.encodeToJsonElement(items))
    }.toString()

fun parseMemoryItems(raw: String?): List<MemoryItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val elem = memoryJson.decodeFromString<JsonElement>(raw.trim())
        val arr = when (elem) {
            is JsonArray -> elem
            is JsonObject -> elem["items"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        memoryJson.decodeFromJsonElement<List<MemoryItem>>(arr)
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
