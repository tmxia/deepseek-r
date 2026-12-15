package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 跨平台服务入口单例。宿主启动时先调用 [attachContext] 注入平台句柄
 * （Android 传 `Context`，desktop 传 `null`），随后各端 actual 提供目录、KV、加密、
 * 剪贴板、外链与轻提示能力。UI 与数据层只依赖本对象，不直接触碰 android.* API。
 */
expect object Platform {
    val paths: PlatformPaths

    fun kvStore(id: String): KVStore
    fun secureStore(): SecureStore

    fun openUrl(url: String)
    fun copyToClipboard(text: String)
    fun toast(message: String)

    /** 当前 epoch 毫秒；common 层不直接调 System.currentTimeMillis。 */
    fun currentTimeMillis(): Long

    /** 生成一个 RFC4122 风格 UUID 字符串；common 层不直接调 java.util.UUID。 */
    fun newUuid(): String

    fun attachContext(handle: Any?)
}
