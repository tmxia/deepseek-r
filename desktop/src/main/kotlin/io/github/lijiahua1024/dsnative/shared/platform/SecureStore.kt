package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 敏感凭据加密存储抽象（API Key）。
 * Android 端依托 AndroidKeyStore 硬件密钥；desktop 端无硬件 Keystore，用 JVM 通用 AES，
 * 密钥派生并保存在用户目录私有文件中。写入空值表示清除。
 */
interface SecureStore {
    fun read(): String?
    fun write(value: String?): Boolean
}
