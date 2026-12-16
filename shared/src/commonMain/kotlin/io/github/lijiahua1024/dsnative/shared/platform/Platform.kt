package io.github.lijiahua1024.dsnative.shared.platform

/**
 * 跨平台服务入口单例。宿主启动时先调用 [attachContext] 注入平台句柄
 * （Android 传 `Context`，desktop 传 `null`），随后各端 actual 提供目录、KV、加密、
 * 剪贴板、外链与轻提示能力。UI 与数据层只依赖本对象，不直接触碰 android.* API。
 */
expect object Platform {
    val paths: PlatformPaths
    val fsStore: FsStore

    fun kvStore(id: String): KVStore
    fun secureStore(): SecureStore

    fun openUrl(url: String)
    fun copyToClipboard(text: String)
    fun toast(message: String)

    /** 当前 epoch 毫秒；common 层不直接调 System.currentTimeMillis。 */
    fun currentTimeMillis(): Long

    /** 生成一个 RFC4122 风格 UUID 字符串；common 层不直接调 java.util.UUID。 */
    fun newUuid(): String

    /** 调试日志时间戳（MM-dd HH:mm:ss.SSS，Locale.US）；日期格式化下沉平台。 */
    fun formatStamp(millis: Long): String

    /** 系统当前小时（0..23）；时段问候用。 */
    fun currentHour(): Int

    /** 系统默认语言是否为中文；语言判断下沉平台。 */
    fun systemLanguageIsZh(): Boolean

    /** 当地时区当天零点毫秒（会话历史按今天/昨天/近7天/近30天分组用）。 */
    fun startOfDay(millis: Long): Long

    /** "yyyy-MM" 月份标签（早于 30 天的会话分组标题）；日期格式化下沉平台。 */
    fun monthLabel(millis: Long): String

    /** 文本 NFC 归一化；Unicode 规范化下沉平台。 */
    fun normalizeNfc(text: String): String

    fun attachContext(handle: Any?)
}
