package io.github.lijiahua1024.dsnative.data

import android.content.Context
import androidx.core.content.edit
import io.github.lijiahua1024.dsnative.api.CustomRole
import io.github.lijiahua1024.dsnative.api.customRoleSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.UUID

/**
 * 自定义角色卡持久化：仿 MemoryStore 的 object 单例，Application 启动时 init。
 * 内置角色在 api 层只读；这里只存用户新增/编辑/删除的自定义角色，变更后同步到 api 快照供解析链路使用。
 */
object RoleStore {
    private const val PREFS = "custom-roles"
    private const val KEY_ROLES = "roles"
    const val MAX_NAME_LENGTH = 20
    const val MAX_DIRECTIVE_LENGTH = 1000

    private var prefs: android.content.SharedPreferences? = null

    private val _items = MutableStateFlow<List<CustomRole>>(emptyList())
    val items: StateFlow<List<CustomRole>> = _items

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _items.value = parse(prefs?.getString(KEY_ROLES, null))
        syncSnapshot()
    }

    private fun persist() {
        prefs?.edit { putString(KEY_ROLES, json.encodeToString(_items.value)) }
        syncSnapshot()
    }

    private fun syncSnapshot() {
        customRoleSnapshot = _items.value
    }

    /** 新增角色；名称为空时返回 null。指令可留空，等同通用助手。 */
    fun add(name: String, directive: String): CustomRole? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val role = CustomRole(
            id = UUID.randomUUID().toString(),
            name = clean.take(MAX_NAME_LENGTH),
            directive = directive.trim().take(MAX_DIRECTIVE_LENGTH),
            createdAt = now,
            updatedAt = now,
        )
        _items.value = _items.value + role
        persist()
        return role
    }

    /** 更新角色名称与指令；名称为空时拒绝更新。 */
    fun update(id: String, name: String, directive: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        _items.value = _items.value.map {
            if (it.id == id) it.copy(
                name = clean.take(MAX_NAME_LENGTH),
                directive = directive.trim().take(MAX_DIRECTIVE_LENGTH),
                updatedAt = now,
            ) else it
        }
        persist()
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        persist()
    }

    private fun parse(raw: String?): List<CustomRole> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val elem = json.decodeFromString<JsonElement>(raw.trim())
            val arr = when (elem) {
                is JsonArray -> elem
                is JsonObject -> elem["roles"] as? JsonArray ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            json.decodeFromJsonElement<List<CustomRole>>(arr)
                .filter { it.name.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
