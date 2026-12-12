package io.github.lijiahua1024.dsnative.api

import io.github.lijiahua1024.dsnative.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit


const val API_ORIGIN: String = BuildConfig.API_ORIGIN


object ApiOrigin {
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: android.content.Context) {
        if (!BuildConfig.DEBUG) return
        prefs = context.applicationContext
            .getSharedPreferences("debug_api", android.content.Context.MODE_PRIVATE)
    }

    fun setOverride(origin: String) {
        prefs?.edit()?.putString("origin", origin)?.apply()
    }

    fun get(): String =
        if (BuildConfig.DEBUG) prefs?.getString("origin", null) ?: API_ORIGIN
        else API_ORIGIN
}






object ApiBase {
    @Volatile
    private var custom: String? = null

    fun setCustomOrigin(raw: String?) {
        custom = normalizeOrigin(raw)
    }

    fun apiOrigin(): String = custom ?: ApiOrigin.get()
}





internal fun normalizeOrigin(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val candidates = if (trimmed.contains("://")) listOf(trimmed) else listOf("https://$trimmed", "http://$trimmed")
    for (candidate in candidates) {
        try {
            val uri = java.net.URI(candidate)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if ((scheme == "http" || scheme == "https") && !host.isNullOrEmpty()) {
                return if (uri.port == -1) "$scheme://$host" else "$scheme://$host:${uri.port}"
            }
        } catch (_: Exception) { }
    }
    return null
}

const val MODEL = "deepseek-flash"
const val MAX_OUTPUT_TOKENS = 393_216


const val SYSTEM_PROMPT = "你是 DeepSeek，由深度求索公司开发的 AI 助手。使用与用户相同的语言作答，回答简洁、准确；涉及代码时用 Markdown 代码块呈现，不编造未提供的信息。需要做数据对比或趋势图时，用 mermaid xychart-beta 代码块：x-axis 写分类标签列表，y-axis 写单位与数值范围，bar 或 line 写对应数值序列；不要用文字字符拼条形图。"


const val SYSTEM_PROMPT_CUSTOM = "你是一名专业的 AI 助手。使用与用户相同的语言作答，回答简洁、准确；涉及代码时用 Markdown 代码块呈现，不编造未提供的信息。需要做数据对比或趋势图时，用 mermaid xychart-beta 代码块：x-axis 写分类标签列表，y-axis 写单位与数值范围，bar 或 line 写对应数值序列；不要用文字字符拼条形图。"


fun systemPromptFor(provider: ProviderId, roleId: String? = null): String {
    val base = when (provider) {
        ProviderId.DEEPSEEK -> SYSTEM_PROMPT
        ProviderId.CUSTOM -> SYSTEM_PROMPT_CUSTOM
    }
    val directive = resolveRole(roleId).directive
    return if (directive.isBlank()) base else "$base\n$directive"
}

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


data class StreamEvent(val type: String, val payload: JSONObject?)

private val client = OkHttpClient.Builder()
    
    .addInterceptor { chain ->
        val req = chain.request().newBuilder()
            .header("Origin", "https://appassets.androidplatform.net")
            .header("Referer", "https://appassets.androidplatform.net/")
            .apply { if (chain.request().header("Accept") == null) header("Accept", "*/*") }
            .build()
        chain.proceed(req)
    }
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.SECONDS) 
    .writeTimeout(60, TimeUnit.SECONDS)
    .build()


private val oneShotClient = client.newBuilder()
    .callTimeout(15, TimeUnit.SECONDS)
    .build()

// 附件上传：响应头/读取给有限超时（大文件写留 120s），避免弱网下挂死在上传阶段。
private val uploadClient = client.newBuilder()
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(120, TimeUnit.SECONDS)
    .build()

// SSE 建连后等待响应头的上限：响应头本应秒级返回；长流事件间隔由上层 idleTimeout 兜底，
// 这里只覆盖「连接已建立但服务端迟迟不回响应头」的挂死窗口。
private const val HEAD_TIMEOUT_MS = 30_000L

/**
 * 各场景等待响应头的上限。当前各场景口径与现状一致（30s），先把场景维度独立出来，
 * 后续如需按 completion / regenerate / continue / resume 分别调阈值，只改这里的映射。
 * 长流事件间隔仍统一由上层 idleTimeout 兜底，不在此处收口。
 */
private val StreamScenario.headTimeoutMs: Long
    get() = HEAD_TIMEOUT_MS

private fun readErrorDetail(body: String, fallback: String): Pair<String, String?> {
    if (body.isEmpty()) return fallback to null
    return try {
        val err = JSONObject(body).optJSONObject("error")
        val msg = err?.optString("message")?.takeIf { it.isNotEmpty() } ?: body
        val code = err?.optString("code")?.takeIf { it.isNotEmpty() }
            ?: err?.optString("type")?.takeIf { it.isNotEmpty() }
        msg to code
    } catch (e: Exception) {
        body to null
    }
}


suspend fun verifyApiKey(apiKey: String, origin: String = ApiBase.apiOrigin()): Unit = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url("$origin/models")
        .header("Authorization", "Bearer $apiKey")
        .get()
        .build()
    try {
        oneShotClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val body = response.body?.string().orEmpty()
                val (msg, code) = readErrorDetail(body, response.message)
                throw ApiError(ApiErrorKind.HTTP, msg, response.code, code)
            }
        }
    } catch (e: ApiError) {
        throw e
    } catch (e: java.io.IOException) {
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }
}





suspend fun fetchAccountBalance(apiKey: String): AccountBalance = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url("${ApiOrigin.get()}/user/balance")
        .header("Authorization", "Bearer $apiKey")
        .get()
        .build()
    try {
        oneShotClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val (msg, code) = readErrorDetail(body, response.message)
                throw ApiError(ApiErrorKind.HTTP, msg, response.code, code)
            }
            parseAccountBalance(body)
        }
    } catch (e: ApiError) {
        throw e
    } catch (e: java.io.IOException) {
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }
}


suspend fun uploadFile(
    apiKey: String,
    file: java.io.File,
    name: String,
    mimeType: String,
    purpose: String?,
): String = withContext(Dispatchers.IO) {
    val multipart = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
    if (purpose != null) {
        multipart.addFormDataPart("purpose", purpose)
    }
    multipart.addFormDataPart(
        "file", name,
        file.asRequestBody((mimeType.ifEmpty { "application/octet-stream" }).toMediaType()),
    )
    val request = Request.Builder()
        .url("${ApiBase.apiOrigin()}/anthropic/v1/files")
        .header("x-api-key", apiKey)
        
        .header("anthropic-beta", FILES_BETA)
        .post(multipart.build())
        .build()
    val response = try {
        uploadClient.newCall(request).execute()
    } catch (e: java.io.IOException) {
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }
    response.use {
        val body = it.body?.string().orEmpty()
        if (!it.isSuccessful) {
            val (msg, code) = readErrorDetail(body, it.message)
            throw ApiError(ApiErrorKind.HTTP, msg, it.code, code)
        }
        try {
            JSONObject(body).getString("id")
        } catch (e: Exception) {
            throw ApiError(ApiErrorKind.PROTOCOL, "missing file id")
        }
    }
}


suspend fun deleteFile(apiKey: String, fileId: String): Unit = withContext(Dispatchers.IO) {
    val shortClient = oneShotClient.newBuilder()
        .callTimeout(4, TimeUnit.SECONDS)
        .build()
    val encoded = java.net.URLEncoder.encode(fileId, "UTF-8").replace("+", "%20")
    val request = Request.Builder()
        .url("${ApiBase.apiOrigin()}/anthropic/v1/files/$encoded")
        .header("x-api-key", apiKey)
        .header("anthropic-beta", FILES_BETA)
        .delete()
        .build()
    try {
        shortClient.newCall(request).execute().use {  }
    } catch (_: Exception) { }
}


const val FILES_BETA = "files-api-2025-04-14"


private fun hasFile(body: JSONObject): Boolean {
    val messages = body.optJSONArray("messages") ?: return false
    for (i in 0 until messages.length()) {
        val content = messages.optJSONObject(i)?.optJSONArray("content") ?: continue
        for (j in 0 until content.length()) {
            val type = content.optJSONObject(j)?.optString("type")
            if (type == "image" || type == "document") return true
        }
    }
    return false
}


internal class SseReader(private val reader: java.io.BufferedReader) {
    private var data = StringBuilder()
    private var hasData = false
    private var eventType = ""

    
    fun nextEvent(): Pair<String, String>? {
        while (true) {
            val line = reader.readLine() ?: run {
                
                return null
            }
            if (line.isEmpty()) {
                if (hasData) {
                    val event = (eventType.ifEmpty { "message" }) to data.toString()
                    data = StringBuilder(); hasData = false; eventType = ""
                    return event
                }
                continue
            }
            if (line.startsWith(":")) continue
            val colon = line.indexOf(':')
            val field = if (colon == -1) line else line.substring(0, colon)
            var value = if (colon == -1) "" else line.substring(colon + 1)
            if (value.startsWith(" ")) value = value.substring(1)
            when (field) {
                "data" -> {
                    if (hasData) data.append('\n')
                    data.append(value)
                    hasData = true
                }
                "event" -> eventType = value
                "id" -> {}
            }
        }
    }
}

class StreamSession(val call: okhttp3.Call, reader: java.io.BufferedReader) {
    private val sse = SseReader(reader)
    fun nextEvent(): Pair<String, String>? = try {
        sse.nextEvent()
    } catch (e: java.io.IOException) {
        // 后台被系统挂起/回收长连接时，读流抛 IOException；归类为 NETWORK，
        // 走网络异常文案与可重试/可续传链路，避免落入 protocol 兜底显示“未知错误”。
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }

    fun close() {
        call.cancel()
    }
}




suspend fun openMessageStreamRaw(
    apiKey: String,
    bodyJson: String,
    hasFiles: Boolean,
    scenario: StreamScenario = StreamScenario.COMPLETION,
): StreamSession = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url("${ApiBase.apiOrigin()}/anthropic/v1/messages")
        .header("x-api-key", apiKey)
        .apply { if (hasFiles) header("anthropic-beta", FILES_BETA) }
        .header("Content-Type", "application/json")
        .header("Accept", "text/event-stream")
        .post(bodyJson.toByteArray().toRequestBody("application/json".toMediaType()))
        .build()
    val call = client.newCall(request)
    val response = try {
        withTimeoutOrNull(scenario.headTimeoutMs) { call.execute() } ?: run {
            call.cancel()
            throw ApiError(ApiErrorKind.NETWORK, "connect_timeout", code = "connect_timeout")
        }
    } catch (e: ApiError) {
        throw e
    } catch (e: java.io.IOException) {
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }
    if (!response.isSuccessful) {
        val retryAfter = if (response.code == 429) {
            response.header("Retry-After")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        } else null
        val bodyText = response.body?.string().orEmpty()
        response.close()
        val (msg, code) = readErrorDetail(bodyText, response.message)
        throw ApiError(ApiErrorKind.HTTP, msg, response.code, code, retryAfter)
    }
    val contentType = response.header("Content-Type") ?: ""
    val responseBody = response.body
    if (responseBody == null || !contentType.contains("text/event-stream")) {
        val text = responseBody?.string().orEmpty()
        response.close()
        val (msg, code) = readErrorDetail(text, "")
        throw ApiError(ApiErrorKind.PROTOCOL, msg, response.code, code)
    }
    StreamSession(call, responseBody.charStream().buffered())
}

/** 场景化流式入口：底层同为 anthropic `/messages`，按场景取独立超时口径。 */
suspend fun openCompletionStream(apiKey: String, bodyJson: String, hasFiles: Boolean) =
    openMessageStreamRaw(apiKey, bodyJson, hasFiles, StreamScenario.COMPLETION)

suspend fun openRegenerateStream(apiKey: String, bodyJson: String, hasFiles: Boolean) =
    openMessageStreamRaw(apiKey, bodyJson, hasFiles, StreamScenario.REGENERATE)

suspend fun openContinueStream(apiKey: String, bodyJson: String, hasFiles: Boolean) =
    openMessageStreamRaw(apiKey, bodyJson, hasFiles, StreamScenario.CONTINUE)

suspend fun openEditStream(apiKey: String, bodyJson: String, hasFiles: Boolean) =
    openMessageStreamRaw(apiKey, bodyJson, hasFiles, StreamScenario.EDIT)

suspend fun openResumeStream(apiKey: String, bodyJson: String, hasFiles: Boolean) =
    openMessageStreamRaw(apiKey, bodyJson, hasFiles, StreamScenario.RESUME)

/** 运行时场景分派：流协程内场景可能在首轮后降级（如断流续传 → RESUME），统一从这里取对应入口。 */
suspend fun openScenarioStream(
    apiKey: String,
    bodyJson: String,
    hasFiles: Boolean,
    scenario: StreamScenario,
): StreamSession = when (scenario) {
    StreamScenario.COMPLETION -> openCompletionStream(apiKey, bodyJson, hasFiles)
    StreamScenario.REGENERATE -> openRegenerateStream(apiKey, bodyJson, hasFiles)
    StreamScenario.CONTINUE -> openContinueStream(apiKey, bodyJson, hasFiles)
    StreamScenario.EDIT -> openEditStream(apiKey, bodyJson, hasFiles)
    StreamScenario.RESUME -> openResumeStream(apiKey, bodyJson, hasFiles)
    // 历史摘要短补全无具名独立入口，直接走底层 raw（SUMMARY 不进用户回复流）。
    StreamScenario.SUMMARY -> openMessageStreamRaw(apiKey, bodyJson, hasFiles, scenario)
}

suspend fun openMessageStream(apiKey: String, body: JSONObject): StreamSession =
    JSONObject(body.toString()).run {
        put("stream", true)
        openCompletionStream(apiKey, toString(), hasFile(this))
    }
