package io.github.lijiahua1024.dsnative.data

import android.content.Context
import com.tencent.mmkv.MMKV

/**
 * 旧版 SharedPreferences → MMKV 一次性迁移。
 *
 * 在 [MMKV.initialize] 之后、各 Store 构造之前调用；按原 SP 文件名作为 MMKV 实例 ID，
 * 键名与取值类型保持不变。仅回填 MMKV 中尚不存在的键，避免覆盖新写入；旧 SP 保留只读兜底，
 * 待后续版本确认无回退需求后再清理。
 */
internal object KvMigrator {

    private const val SP_CREDENTIALS = "credentials"
    private const val SP_SETTINGS = "settings"
    private const val SP_LONG_MEMORY = "long-memory"
    private const val SP_CUSTOM_ROLES = "custom-roles"

    private val legacyNames = listOf(SP_CREDENTIALS, SP_SETTINGS, SP_LONG_MEMORY, SP_CUSTOM_ROLES)

    fun migrateLegacySp(context: Context) {
        for (name in legacyNames) {
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val legacy = sp.all
            if (legacy.isEmpty()) continue
            val mmkv: MMKV = MMKV.mmkvWithID(name)!!
            for ((key, value) in legacy) {
                if (key == null || mmkv.containsKey(key)) continue
                when (value) {
                    is String -> mmkv.encode(key, value)
                    is Boolean -> mmkv.encode(key, value)
                    is Int -> mmkv.encode(key, value)
                    is Long -> mmkv.encode(key, value)
                    is Float -> mmkv.encode(key, value)
                    is Double -> mmkv.encode(key, value)
                    else -> mmkv.encode(key, value.toString())
                }
            }
        }
    }
}
