package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 跨平台键值存储抽象。Android 端由 MMKV 实现，desktop 端由用户目录 JSON/properties 文件实现。
 * 仅暴露现有业务实际用到的标量类型；未命中键返回 [default]。
 */
interface KVStore {
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getString(key: String, default: String?): String?

    fun putBoolean(key: String, value: Boolean)
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun putString(key: String, value: String?)

    fun remove(key: String)
    fun allKeys(): Set<String>
    fun clear()
}
