package io.github.tmxia.deepseekr.api

import io.github.tmxia.deepseekr.BuildConfig
import io.github.tmxia.deepseekr.data.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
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









/**
 * 双栈地址排序：OkHttp/系统默认按解析结果顺序先连 IPv6；国内双栈环境常存在路由不全的 v6
 * 地址，握手一直等不到回应，会一直卡到 connectTimeout 才换回 IPv4（实测 44s/147s）。
 * 这里把 IPv4 排到前面、IPv6 置后兜底，不丢弃任何地址——纯 v6 网络仍能走 v6。
 */
/** 把解析出的地址按族排序：IPv4 在前、IPv6 置后兜底，各自保持解析相对顺序；不丢弃任何地址。 */
internal fun orderAddressFamilies(all: List<InetAddress>): List<InetAddress> {
    val v4 = all.filterIsInstance<Inet4Address>()
    val v6 = all.filterNot { it is Inet4Address }
    return v4 + v6
}

private object ApiDns : okhttp3.Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        orderAddressFamilies(InetAddress.getAllByName(hostname).toList())
}

// 共享连接池：仅服务一次性 GET / 附件上传等短请求；主流/摘要长流走下方独立空池不复用连接。
private val apiConnectionPool = ConnectionPool(4, 10, TimeUnit.MINUTES)

private val client = OkHttpClient.Builder()

    .addInterceptor { chain ->
        val req = chain.request().newBuilder()
            .header("Origin", "https://appassets.androidplatform.net")
            .header("Referer", "https://appassets.androidplatform.net/")
            .apply { if (chain.request().header("Accept") == null) header("Accept", "*/*") }
            .build()
        chain.proceed(req)
    }
    .connectionPool(apiConnectionPool)
    .dns(ApiDns)
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .eventListenerFactory { netListener() }
    .build()


// 主流/摘要流式请求不复用 keep-alive 连接：空闲 keep-alive 被中间 NAT/防火墙静默回收后属半开
// 连接（无 RST/EOF），复用前的非阻塞健康探测探测不出，复用后会卡在响应头直到超时。这里挂
// maxIdle=0 的独立连接池：连接用完即关闭、不回空闲池，每条流请求新建 TCP/TLS，从根上杜绝
// 复用半开连接。一次性 GET / 附件上传仍走共享池。
private val streamConnectionPool = ConnectionPool(0, 5, TimeUnit.MINUTES)
private val streamClient = client.newBuilder()
    .connectionPool(streamConnectionPool)
    .build()

private val oneShotClient = client.newBuilder()
    .callTimeout(15, TimeUnit.SECONDS)
    .build()

// 附件上传：响应头/读取给有限超时（大文件写留 120s），避免弱网下挂死在上传阶段。
private val uploadClient = client.newBuilder()
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(120, TimeUnit.SECONDS)
    .build()

/**
 * 建连分段诊断：reuse 表示是否复用连接池连接；acquire 为拿到连接距发起的耗时；
 * head 为拿到连接后等待响应头的耗时。用于定位首帧前长时间等待卡在网络建连还是等响应头。
 */
private fun netListener(): EventListener = object : EventListener() {
    private val t0 = System.nanoTime()
    private var connected = false
    private var acquiredAt = 0L
    private var headAt = 0L
    private var dnsT0 = 0L
    private var connT0 = 0L
    private var tlsT0 = 0L

    private fun ms(since: Long): Long = (System.nanoTime() - since) / 1_000_000

    /** 距 call start 的绝对耗时，避免把"现在距某时刻"当成绝对时间点相减。 */
    private fun rel(at: Long): Long = (at - t0) / 1_000_000

    override fun callStart(call: Call) {
        DebugLog.log("net", "call start")
    }

    override fun dnsStart(call: Call, domainName: String) {
        dnsT0 = System.nanoTime()
        DebugLog.log("net", "dns start $domainName")
    }

    override fun dnsEnd(call: Call, domainName: String, inetAddresses: List<InetAddress>) {
        DebugLog.log("net", "dns ${ms(dnsT0)}ms")
    }

    override fun connectStart(call: Call, socketAddress: InetSocketAddress, proxy: Proxy) {
        connected = true
        connT0 = System.nanoTime()
        DebugLog.log("net", "tcp start $socketAddress")
    }

    override fun connectEnd(call: Call, socketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) {
        DebugLog.log("net", "tcp ${ms(connT0)}ms")
    }

    override fun secureConnectStart(call: Call) {
        tlsT0 = System.nanoTime()
    }

    override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) {
        DebugLog.log("net", "tls ${ms(tlsT0)}ms")
    }

    override fun connectionAcquired(call: Call, connection: Connection) {
        acquiredAt = System.nanoTime()
        DebugLog.log("net", "acquired reuse=${!connected} ${ms(acquiredAt)}ms")
    }

    override fun responseHeadersStart(call: Call) {
        headAt = System.nanoTime()
        val head = if (acquiredAt > 0) (headAt - acquiredAt) / 1_000_000 else -1L
        DebugLog.log("net", "response-head head=${head}ms")
    }

    override fun responseHeadersEnd(call: Call, response: okhttp3.Response) {
        val body = response.body
        DebugLog.log(
            "net",
            "response-meta code=${response.code} type=${response.header("Content-Type")} " +
                "len=${body?.contentLength() ?: -1}",
        )
    }

    override fun responseBodyStart(call: Call) {
        DebugLog.log("net", "body start")
    }

    override fun connectionReleased(call: Call, connection: Connection) {
        DebugLog.log("net", "release reuse=${!connected}")
    }

    override fun callEnd(call: Call) {
        val acquire = if (acquiredAt > 0) rel(acquiredAt) else -1L
        val head = if (headAt > 0 && acquiredAt > 0) (headAt - acquiredAt) / 1_000_000 else -1L
        DebugLog.log("net", "call end reuse=${!connected} acquire=${acquire}ms head=${head}ms total=${ms(t0)}ms")
    }

    override fun callFailed(call: Call, ioe: IOException) {
        val acquire = if (acquiredAt > 0) rel(acquiredAt) else -1L
        DebugLog.log("net", "call fail reuse=${!connected} acquire=${acquire}ms total=${ms(t0)}ms err=${ioe.message}")
    }
}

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


/**
 * 启动后台预热一条到 API 原点的连接：提前完成 DNS/TCP/TLS，把冷建连成本前置到启动期，
 * 首轮对话直接复用共享连接池里的现成连接。仅在已配置 API key 时发起；失败静默吞掉，
 * 不阻塞首帧、不抛异常、不写崩溃日志，预热本身不改变任何交互与协议。
 */
suspend fun warmUpConnection(apiKey: String?) {
    val key = apiKey?.trim().orEmpty()
    if (key.isEmpty()) return
    withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${ApiBase.apiOrigin()}/models")
            .header("Authorization", "Bearer $key")
            .get()
            .build()
        runCatching {
            // 用带短 callTimeout 的轻量 client：预热只负责把连接建好，死路径上最多挂 15s 即取消，
            // 不占长 IO 线程；其连接仍归共享连接池，供后续流式请求复用。
            oneShotClient.newCall(request).execute().use { response ->
                // 耗尽响应体，使 keep-alive 连接正常归还连接池供后续流式请求复用。
                response.body?.string()
            }
            DebugLog.log("net", "warmup done")
        }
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

class StreamSession(
    val call: okhttp3.Call,
    private val reader: java.io.BufferedReader,
    private val body: okhttp3.ResponseBody?,
) {
    private val sse = SseReader(reader)
    fun nextEvent(): Pair<String, String>? = try {
        sse.nextEvent()
    } catch (e: java.io.IOException) {
        // 后台被系统挂起/回收长连接时，读流抛 IOException；归类为 NETWORK，
        // 走网络异常文案与可重试/可续传链路，避免落入 protocol 兜底显示“未知错误”。
        throw ApiError(ApiErrorKind.NETWORK, e.message ?: e.toString())
    }

    fun close() {
        // 显式关闭阻塞读取与响应体：协程超时/取消是协作式的，不能中断挂在 readLine 上
        // 的阻塞 IO；先关 reader/body 解除读取阻塞，再 cancel 收回连接，避免线程与连接残留。
        try { reader.close() } catch (_: Exception) {}
        try { body?.close() } catch (_: Exception) {}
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
    val call = streamClient.newCall(request)
    val response = try {
        coroutineScope {
            val deferred = async(Dispatchers.IO) { call.execute() }
            try {
                withTimeout(scenario.headTimeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                // 协程取消是协作式的，打不断阻塞在 socket read 的 execute；超时后用 OkHttp 官方
                // cancel 关闭连接，使阻塞调用抛出 IOException（readTimeout=0 仅放行长流
                // 事件间隔，不在响应头阶段兜底）。流请求走独立空池，连接用完即关，无需清池。
                call.cancel()
                deferred.cancel()
                throw ApiError(ApiErrorKind.NETWORK, "connect_timeout", code = "connect_timeout")
            }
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
        DebugLog.log("net", "http error status=${response.code} code=$code msg=$msg body=${bodyText.take(500)}")
        throw ApiError(ApiErrorKind.HTTP, msg, response.code, code, retryAfter)
    }
    val contentType = response.header("Content-Type") ?: ""
    val responseBody = response.body
    if (responseBody == null || !contentType.contains("text/event-stream")) {
        val text = responseBody?.string().orEmpty()
        response.close()
        val (msg, code) = readErrorDetail(text, "")
        DebugLog.log("net", "protocol error status=${response.code} code=$code msg=$msg body=${text.take(500)}")
        throw ApiError(ApiErrorKind.PROTOCOL, msg, response.code, code)
    }
    StreamSession(call, responseBody.charStream().buffered(), responseBody)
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
