package io.github.lijiahua1024.dsnative.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** 记忆恢复结果：added 为新增条数，merged 为覆盖更新条数。 */
data class MemoryRestoreResult(val added: Int, val merged: Int)

/**
 * 长期记忆持久化：仿 DebugLog/CrashLog 的 object 单例，Application 启动时 init。
 * 按本机单账号隔离；开关关闭时不召回、不注入。
 */
object MemoryStore {
    private const val PREFS = "long-memory"
    private const val KEY_ITEMS = "items"
    private const val KEY_ENABLED = "memory-enabled"
    private const val MAX_TEXT_LENGTH = 500

    private var prefs: android.content.SharedPreferences? = null

    private val _items = MutableStateFlow<List<MemoryItem>>(emptyList())
    val items: StateFlow<List<MemoryItem>> = _items

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs?.getBoolean(KEY_ENABLED, true) ?: true
        _items.value = parseMemoryItems(prefs?.getString(KEY_ITEMS, null))
    }

    private fun persist() {
        prefs?.edit { putString(KEY_ITEMS, serializeMemoryItems(_items.value)) }
    }

    fun setEnabled(value: Boolean) {
        prefs?.edit { putBoolean(KEY_ENABLED, value) }
        _enabled.value = value
    }

    fun add(text: String, tags: List<String> = emptyList(), roleIds: List<String> = emptyList()): MemoryItem? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val safeRoles = roleIds.filter { io.github.lijiahua1024.dsnative.api.isKnownRoleId(it) }.distinct()
        val item = MemoryItem(
            id = UUID.randomUUID().toString(),
            text = clean.take(MAX_TEXT_LENGTH),
            tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5),
            roleIds = safeRoles,
            createdAt = now,
            updatedAt = now,
        )
        _items.value = _items.value + item
        persist()
        return item
    }

    /** 更新记忆正文与适用角色；正文为空时拒绝更新。 */
    fun updateEntry(id: String, text: String, roleIds: List<String>) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        val safeRoles = roleIds.filter { io.github.lijiahua1024.dsnative.api.isKnownRoleId(it) }.distinct()
        _items.value = _items.value.map {
            if (it.id == id) it.copy(
                text = clean.take(MAX_TEXT_LENGTH),
                roleIds = safeRoles,
                updatedAt = now,
            ) else it
        }
        persist()
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        persist()
    }

    fun clear() {
        _items.value = emptyList()
        persist()
    }

    /** 导出全部记忆为带版本号的备份 JSON。 */
    fun backupJson(): String = wrapMemoryBackup(_items.value)

    /** 从备份 JSON 合并恢复：同 id 覆盖更新，其余追加；本地独有条目保留。 */
    fun restoreJson(raw: String?): MemoryRestoreResult {
        val incoming = parseMemoryItems(raw)
        if (incoming.isEmpty()) return MemoryRestoreResult(0, 0)
        val existingIds = _items.value.map { it.id }.toSet()
        val next = _items.value.toMutableList()
        var added = 0
        var merged = 0
        val now = System.currentTimeMillis()
        for (inc in incoming) {
            if (inc.id in existingIds) {
                val idx = next.indexOfFirst { it.id == inc.id }
                if (idx >= 0) next[idx] = inc.copy(updatedAt = now)
                merged++
            } else {
                next.add(inc)
                added++
            }
        }
        _items.value = next
        persist()
        return MemoryRestoreResult(added, merged)
    }

    /** 供发送链路召回：开关关闭或无记忆时返回空。 */
    fun recall(query: String, roleId: String? = null, limit: Int = MEMORY_RECALL_LIMIT): List<MemoryItem> {
        if (!_enabled.value) return emptyList()
        return recallMemory(_items.value, query, roleId, limit)
    }

    /** 统计绑定到指定角色的记忆条目数；供角色删除前守卫，已绑定的角色不允许删除。 */
    fun countBoundToRole(roleId: String): Int =
        countBoundToRole(_items.value, roleId)
}
