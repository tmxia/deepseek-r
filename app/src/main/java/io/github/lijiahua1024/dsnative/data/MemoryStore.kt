package io.github.lijiahua1024.dsnative.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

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

    fun add(text: String, tags: List<String> = emptyList()): MemoryItem? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val item = MemoryItem(
            id = UUID.randomUUID().toString(),
            text = clean.take(MAX_TEXT_LENGTH),
            tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5),
            createdAt = now,
            updatedAt = now,
        )
        _items.value = _items.value + item
        persist()
        return item
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        persist()
    }

    fun clear() {
        _items.value = emptyList()
        persist()
    }

    /** 供发送链路召回：开关关闭或无记忆时返回空。 */
    fun recall(query: String, limit: Int = MEMORY_RECALL_LIMIT): List<MemoryItem> {
        if (!_enabled.value) return emptyList()
        return recallMemory(_items.value, query, limit)
    }
}
