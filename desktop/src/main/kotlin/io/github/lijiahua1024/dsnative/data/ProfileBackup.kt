package io.github.lijiahua1024.dsnative.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement

/** 角色与记忆合并备份的恢复结果：分别统计角色、记忆的新增与更新条数。 */
data class ProfileBackupResult(
    val rolesAdded: Int,
    val rolesMerged: Int,
    val memoryAdded: Int,
    val memoryMerged: Int,
) {
    val totalAdded: Int get() = rolesAdded + memoryAdded
    val totalMerged: Int get() = rolesMerged + memoryMerged
    val isEmpty: Boolean get() = totalAdded + totalMerged == 0
}

/**
 * 角色与长期记忆的合并备份/恢复：两者高度关联，统一打包成一个 JSON，
 * 在数据管理页一次性备份与恢复；不再提供各自独立的备份恢复入口。
 */
object ProfileBackup {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun backupJson(): String = buildJsonObject {
        put("format_version", JsonPrimitive(VERSION))
        put("roles", json.encodeToJsonElement(RoleStore.items.value))
        put("memories", json.encodeToJsonElement(MemoryStore.items.value))
    }.toString()

    /**
     * 解析合并备份包；兼容旧的纯角色包（roles）与纯记忆包（items），缺哪部分就跳过哪部分。
     * 解析失败返回全零结果，由调用方提示格式无法识别。
     */
    fun restoreJson(raw: String?): ProfileBackupResult {
        if (raw.isNullOrBlank()) return ProfileBackupResult(0, 0, 0, 0)
        val root = try {
            json.decodeFromString<JsonElement>(raw.trim())
        } catch (_: Exception) {
            return ProfileBackupResult(0, 0, 0, 0)
        }
        val obj = root as? JsonObject ?: return ProfileBackupResult(0, 0, 0, 0)

        var rolesAdded = 0
        var rolesMerged = 0
        var memoryAdded = 0
        var memoryMerged = 0

        obj["roles"]?.let { rolesEl ->
            val r = RoleStore.restoreJson(rolesEl.toString())
            rolesAdded = r.added
            rolesMerged = r.merged
        }
        val memEl = obj["memories"] ?: obj["items"]
        memEl?.let { el ->
            val m = MemoryStore.restoreJson(el.toString())
            memoryAdded = m.added
            memoryMerged = m.merged
        }

        return ProfileBackupResult(rolesAdded, rolesMerged, memoryAdded, memoryMerged)
    }
}
