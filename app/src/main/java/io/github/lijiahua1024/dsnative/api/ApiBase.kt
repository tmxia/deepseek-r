package io.github.lijiahua1024.dsnative.api

/**
 * API 原点全局状态。自定义原点优先；未设置时回落宿主注入的 [originProvider]
 * （Android 端接 debug 覆盖 + BuildConfig 默认原点；desktop 端接默认配置）。
 * common 层不直接触碰 SharedPreferences / BuildConfig。
 */
object ApiBase {
    @Volatile
    private var custom: String? = null

    /** 宿主启动时注入默认/调试原点取值；返回 null 表示无可用回落。 */
    @Volatile
    var originProvider: (() -> String?)? = null

    fun setCustomOrigin(raw: String?) {
        custom = normalizeOrigin(raw)
    }

    fun apiOrigin(): String = custom ?: originProvider?.invoke().orEmpty()
}

/** 归一化用户填写的服务原点；仅接受 http/https，剥离路径/query/userinfo。非法返回 null。 */
fun normalizeOrigin(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val candidates = if (trimmed.contains("://")) listOf(trimmed) else listOf("https://$trimmed", "http://$trimmed")
    for (candidate in candidates) {
        val sep = candidate.indexOf("://")
        if (sep < 0) continue
        val scheme = candidate.substring(0, sep).lowercase()
        if (scheme != "http" && scheme != "https") continue
        val rest = candidate.substring(sep + 3)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringBefore('@').substringAfter('@')
        val host = hostPort.substringBefore(':').lowercase()
        if (host.isEmpty()) continue
        val port = hostPort.substringAfter(':', "")
        return if (port.isEmpty()) "$scheme://$host" else "$scheme://$host:$port"
    }
    return null
}
