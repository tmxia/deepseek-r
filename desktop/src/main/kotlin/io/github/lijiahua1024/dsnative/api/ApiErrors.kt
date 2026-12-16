package io.github.lijiahua1024.dsnative.api

enum class ApiErrorKind { HTTP, STREAM, NETWORK, INTERRUPTED, PROTOCOL, UPLOAD }

/**
 * 消息流发起场景，对齐官方 completion / regenerate / continue / edit / resume 的划分。
 * 后端协议仍是同一个 anthropic `/messages` 端点；场景只用于取该场景的超时口径与归类，
 * 不改变请求体、渲染结果与流式节奏。SUMMARY 为本地历史摘要短补全，不属于用户可见回复。
 */
enum class StreamScenario { COMPLETION, REGENERATE, CONTINUE, EDIT, RESUME, SUMMARY }

class ApiError(
    val kind: ApiErrorKind,
    message: String,
    val status: Int? = null,
    val code: String? = null,

    val retryAfterSec: Int? = null,
) : Exception(message)
