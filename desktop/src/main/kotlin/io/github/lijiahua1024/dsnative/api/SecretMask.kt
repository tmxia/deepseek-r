package io.github.lijiahua1024.dsnative.api

/**
 * 落盘/展示侧凭据脱敏：在写入调试日志、崩溃记录、历史导出前屏蔽常见密钥形态。
 *
 * 仅作用于本地留存与展示文本；发送给模型的对话正文保持原样，不在这里改写。
 * 纯函数、无 Android 依赖，便于单元测试。
 */

// scheme://user:pass@host → scheme://***:***@
private val URL_CREDENTIALS = Regex("""[A-Za-z][A-Za-z0-9+.-]*://[^/\s:@]+:[^/\s@]+@""")

// Bearer <token>
private val BEARER = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")

// 常见前缀令牌：sk-… / ghp_… / xox… / pat… 等
private val TOKEN_PREFIX = Regex(
    """(?i)\b(?:sk|ghp|gho|ghu|ghs|ghr|ghu|xox[a-z]?|pat)[-_]?[A-Za-z0-9._-]{8,}"""
)

// 键值对中的敏感字段：api_key=… / token: … / password: … 等（authorization 由 Bearer 规则覆盖）
private val KEY_VALUE_SECRET = Regex(
    """(?i)\b(api[_-]?key|token|secret|password|passwd)\s*[:=]\s*["']?[^\s"&,;]+"""
)

private val SECRET_MASK = "***"

fun redactSecrets(text: String?): String {
    if (text.isNullOrEmpty()) return ""
    return KEY_VALUE_SECRET.replace(
        TOKEN_PREFIX.replace(
            BEARER.replace(
                URL_CREDENTIALS.replace(text) { m ->
                    val scheme = m.value.substringBefore("://")
                    "$scheme://***:***@"
                },
                "Bearer $SECRET_MASK",
            ),
            SECRET_MASK,
        ),
        "$1=$SECRET_MASK",
    )
}
