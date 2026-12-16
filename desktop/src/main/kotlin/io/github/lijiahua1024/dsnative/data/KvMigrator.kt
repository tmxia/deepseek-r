package io.github.lijiahua1024.dsnative.data

/**
 * 旧版 SharedPreferences → MMKV 一次性迁移。桌面端无 SP/MMKV 旧数据，
 * 全新安装无需迁移；保留对象与方法签名以对齐调用契约，方法体为空。
 */
internal object KvMigrator {
    fun migrateLegacySp(context: Any?) {
        // 桌面无遗留 SharedPreferences/MMKV，无需回填。
    }
}
