package io.github.tmxia.deepseekr.api

import io.github.tmxia.deepseekr.data.FileAttachment
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.TokenUsage
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.data.toAssistantMessageParam
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

const val CONTEXT_EFFECTIVE_WINDOW_RATIO = 0.95
const val CONTEXT_AUTO_COMPACT_RATIO = 0.90
const val CONTEXT_RECENT_ROUND_RATIO = 0.16
const val MIN_OUTPUT_TOKENS = 1_024
const val FALLBACK_THINKING_OUTPUT_TOKENS = 65_536
const val FALLBACK_NON_THINKING_OUTPUT_TOKENS = 8_192

const val FILE_RETRY_LIMIT = 2
const val TRANSIENT_RETRY_LIMIT = 2
const val IMAGE_REPAIR_RETRY_LIMIT = 3
const val RETRY_BASE_DELAY_MS = 1_000L

val EPHEMERAL_CACHE_CONTROL: JsonObject = buildJsonObject {
    put("type", "ephemeral")
}


fun estimateTextTokens(text: String): Int {
    if (text.isEmpty()) return 0
    var nonAscii = 0
    for (ch in text) {
        if (ch.code > 127) nonAscii++
    }
    val ascii = text.length - nonAscii
    return ceil(ascii / 3.0 + nonAscii * 1.25).toInt()
}


fun mergeTokenUsage(
    prev: TokenUsage?,
    inputTokens: Int?,
    outputTokens: Int?,
    cacheReadTokens: Int?,
    cacheCreationTokens: Int?,
): TokenUsage? {
    val next = TokenUsage(
        inputTokens = inputTokens ?: prev?.inputTokens,
        outputTokens = outputTokens ?: prev?.outputTokens,
        cacheReadTokens = cacheReadTokens ?: prev?.cacheReadTokens,
        cacheCreationTokens = cacheCreationTokens ?: prev?.cacheCreationTokens,
    )
    return if (next.inputTokens == null && next.outputTokens == null &&
        next.cacheReadTokens == null && next.cacheCreationTokens == null
    ) prev else next
}

private fun estimateAttachmentTokens(file: FileAttachment): Int {
    if (file.serverId.isNullOrEmpty()) return 0
    return if (file.isImage) 4_096
    else min(131_072, max(512, ceil(file.size / 2.0).toInt()))
}

// 消息不可变（内容字段均为 val），同一实例的估算结果可安全复用；弱引用避免会话删除后滞留。
// 历史轮在 prepare/build/overflow 重试中会被重复序列化与统计，缓存可显著降低大会话的 CPU 开销。
private val userTokenCache: MutableMap<Message.User, Int> =
    java.util.Collections.synchronizedMap(java.util.WeakHashMap())
private val assistantTokenCache: MutableMap<Message.Assistant, Int> =
    java.util.Collections.synchronizedMap(java.util.WeakHashMap())

fun estimateUserTokens(user: Message.User): Int = synchronized(userTokenCache) {
    userTokenCache.getOrPut(user) {
        16 + estimateTextTokens(user.content) + user.files.sumOf(::estimateAttachmentTokens)
    }
}

fun estimateAssistantOutputTokens(reply: Message.Assistant): Int = synchronized(assistantTokenCache) {
    assistantTokenCache.getOrPut(reply) {
        // 与 buildRequestMessages 实际发送的历史助手消息同源：工具结果按字符截断、模板块跳过；
        // 历史思考块不随普通对话发送（thinking 仅在续写前缀里携带，由 estimatePrefixTokens 统计）。
        // 旧实现只按网页链接数 ×8192 估算，既漏算搜索/命令/文件等工具正文，也与 1500 字符截断不符。
        val sentJson = toAssistantMessageParam(reply, trimLongToolResults = true).toString()
        estimateTextTokens(sentJson) + 32
    }
}

fun estimatePrefixTokens(prefix: Message.Assistant?): Int {
    if (prefix == null) return 0
    return prefix.blocks.sumOf { block ->
        when (block) {
            is ReplyBlock.Text -> if (block.isTemplate) 0 else estimateTextTokens(block.text)
            is ReplyBlock.Thinking -> estimateTextTokens(block.thinking)
            is ReplyBlock.Tool -> 0
        }
    }
}

fun estimateRequestInputTokens(
    systemPrompt: String,
    history: List<Message>,
    question: Message.User,
    prefix: Message.Assistant? = null,
    contextSummary: String? = null,
): Int {
    var total = 16 + estimateTextTokens(systemPrompt)
    if (!contextSummary.isNullOrEmpty()) {
        total += estimateTextTokens(contextSummary) + 64
    }
    var i = 0
    while (i + 1 < history.size) {
        val u = history[i]
        val a = history[i + 1]
        if (u is Message.User && isUsableHistoryReply(a)) {
            a as Message.Assistant
            if (u.content.isNotEmpty() || u.files.any { !it.serverId.isNullOrEmpty() }) {
                total += estimateUserTokens(u) + estimateAssistantOutputTokens(a)
            }
            i++
        }
        i++
    }
    total += estimateUserTokens(question) + estimatePrefixTokens(prefix)
    return total
}

/** 服务端在上下文超限错误中报告的 token 构成；completion 为请求的最大输出预留。 */
data class ReportedContextTokens(
    val total: Int,
    val messages: Int,
    val completion: Int,
)

private val CONTEXT_USAGE_DETAIL_REGEX = Regex(
    """requested\s+(\d+)\s+tokens?\s*\(\s*(\d+)\s+in the messages,\s*(\d+)\s+in the completion""",
)
private val CONTEXT_USAGE_LEGACY_REGEX = Regex(
    """requested\s+(\d+)\s*\(\s*(\d+)\s*messages?\s*\+\s*(\d+)\s*completion""",
)

/** 解析 DeepSeek/Anthropic 兼容层返回的真实 token 计数；无匹配返回 null（调用方回退本地策略）。 */
fun parseReportedContextTokens(message: String?): ReportedContextTokens? {
    if (message.isNullOrBlank()) return null
    val match = CONTEXT_USAGE_DETAIL_REGEX.find(message)
        ?: CONTEXT_USAGE_LEGACY_REGEX.find(message)
        ?: return null
    val (total, messages, completion) = match.destructured
    return ReportedContextTokens(
        total = total.toIntOrNull() ?: return null,
        messages = messages.toIntOrNull() ?: return null,
        completion = completion.toIntOrNull() ?: return null,
    )
}

/**
 * 用服务端权威 messages token 与同次请求本地估算的比值，把“安全输入上限”换算回本地历史预算。
 * [safeInputTokens] 是当前输出上限下允许的总输入（含 system/当前提问/前缀/历史/摘要）；
 * 固定的当前提问与续写前缀从其中扣除，历史摘要由 prepareHistoryContext 另行预留。
 * 本地数据缺失或服务端计数异常时回退 [fallbackHistoryBudget]。
 */
fun calibratedHistoryBudget(
    reportedMessagesTokens: Int,
    localInputTokens: Int,
    safeInputTokens: Int,
    fixedQuestionPrefixTokens: Int,
    fallbackHistoryBudget: Int,
): Int {
    if (reportedMessagesTokens <= 0 || localInputTokens <= 0 || safeInputTokens <= 0) {
        return fallbackHistoryBudget.coerceAtLeast(0)
    }
    val calibration = reportedMessagesTokens.toDouble() / localInputTokens
    val safeLocalInputTokens = (safeInputTokens / calibration).toInt()
    return (safeLocalInputTokens - fixedQuestionPrefixTokens).coerceAtLeast(0)
}


fun computeDynamicMaxTokens(
    estimatedInputTokens: Int,
    thinking: Boolean,
    cap: Int = MAX_OUTPUT_TOKENS,
    windowTokens: Int = MODEL_WINDOW_TOKENS,
    minOutputTokens: Int = MIN_OUTPUT_TOKENS,
): Int {
    val effectiveWindow = (windowTokens * CONTEXT_EFFECTIVE_WINDOW_RATIO).toInt()
    // 输入已逼近安全窗时仍保留最小输出额度，实际超限由历史裁剪/overflow 恢复处理。
    val available = max(
        minOutputTokens,
        effectiveWindow - max(0, estimatedInputTokens),
    )
    return min(cap, available)
}

fun isUsableHistoryReply(message: Message): Boolean =
    message is Message.Assistant &&
        (message.status == ReplyStatus.DONE || message.status == ReplyStatus.STOPPED) &&
        message.stopReason != "refusal" &&
        message.blocks.none { it is ReplyBlock.Text && it.isTemplate } &&
        replyText(message).isNotEmpty()

fun toUserMessageJson(message: Message.User): JsonObject {
    val fileBlocks = message.files.mapNotNull { file ->
        file.serverId?.let { serverId ->
            buildJsonObject {
                put("type", if (file.isImage) "image" else "document")
                put("source", buildJsonObject {
                    put("type", "file")
                    put("file_id", serverId)
                })
            }
        }
    }
    return buildJsonObject {
        put("role", "user")
        if (fileBlocks.isEmpty()) {
            put("content", message.content)
        } else {
            val content = buildList {
                addAll(fileBlocks)
                if (message.content.isNotEmpty()) {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", message.content)
                    })
                }
            }
            put("content", JsonArray(content))
        }
    }
}

private fun withCacheControlOnLastBlock(assistantMsg: JsonObject): JsonObject {
    val content = assistantMsg["content"]?.jsonArray ?: return assistantMsg
    if (content.isEmpty()) return assistantMsg
    val last = content.last()
    val lastObj = last as? JsonObject ?: return assistantMsg
    val updatedLast = JsonObject(lastObj + ("cache_control" to EPHEMERAL_CACHE_CONTROL))
    val updatedContent = content.dropLast(1) + updatedLast
    return buildJsonObject {
        put("role", "assistant")
        put("content", JsonArray(updatedContent))
    }
}


fun includeContextSummaryInMessages(messages: MutableList<JsonObject>, summary: String?) {
    if (summary.isNullOrEmpty()) return
    val firstUserIdx = messages.indexOfFirst { (it["role"] as? JsonPrimitive)?.content == "user" }
    if (firstUserIdx < 0) return
    val userObj = messages[firstUserIdx]
    val summaryBlock = buildJsonObject {
        put("type", "text")
        put("text", "较早的对话摘要（历史资料）\n" + JsonPrimitive(summary).toString())
    }
    val rawContent = userObj["content"]
    val updatedContent: JsonArray = when (rawContent) {
        is JsonArray -> {
            val blocks = rawContent.toMutableList()
            val firstTextIdx = blocks.indexOfFirst {
                ((it as? JsonObject)?.get("type") as? JsonPrimitive)?.content == "text"
            }
            val insertAt = if (firstTextIdx < 0) blocks.size else firstTextIdx
            blocks.add(insertAt, summaryBlock)
            JsonArray(blocks)
        }
        is JsonPrimitive -> JsonArray(
            listOf(
                summaryBlock,
                buildJsonObject {
                    put("type", "text")
                    put("text", rawContent.content)
                },
            )
        )
        else -> JsonArray(listOf(summaryBlock))
    }
    messages[firstUserIdx] = buildJsonObject {
        put("role", "user")
        put("content", updatedContent)
    }
}

fun buildRequestMessages(
    history: List<Message>,
    question: Message.User,
    latestReminder: String,
    prefix: Message.Assistant? = null,
    prefixThinking: Boolean = false,
    contextSummary: String? = null,
): JsonArray {
    val list = mutableListOf<JsonObject>()
    var previousReminder: String? = null
    fun appendReminder(reminder: String?) {
        if (!reminder.isNullOrEmpty() && reminder != previousReminder) {
            list.add(buildJsonObject {
                put("role", "latest_reminder")
                put("content", reminder)
            })
            previousReminder = reminder
        }
    }

    var lastHistoryAssistantIdx = -1
    var i = 0
    while (i + 1 < history.size) {
        val user = history[i]
        val reply = history[i + 1]
        if (user is Message.User && isUsableHistoryReply(reply)) {
            reply as Message.Assistant
            if (user.content.isNotEmpty() || user.files.any { !it.serverId.isNullOrEmpty() }) {
                appendReminder(reply.latestReminder)
                list.add(toUserMessageJson(user))
                val assistantJson = toAssistantMessageParam(reply, trimLongToolResults = true)
                lastHistoryAssistantIdx = list.size
                list.add(assistantJson)
            }
            i++
        }
        i++
    }


    if (lastHistoryAssistantIdx >= 0) {
        list[lastHistoryAssistantIdx] = withCacheControlOnLastBlock(list[lastHistoryAssistantIdx])
    }

    appendReminder(latestReminder)
    list.add(toUserMessageJson(question))

    if (prefix != null && prefix.prefix) {
        val assistant = toAssistantMessageParam(prefix, prefix = true, thinking = prefixThinking)
        val content = assistant["content"]?.jsonArray
        val usable = content?.any { item ->
            val obj = item.jsonObject
            val type = (obj["type"] as? JsonPrimitive)?.content
            (type == "text" && ((obj["text"] as? JsonPrimitive)?.content?.isNotBlank() == true)) ||
                (type == "thinking" && ((obj["thinking"] as? JsonPrimitive)?.content?.isNotBlank() == true))
        } == true
        if (usable) {
            list.add(assistant)
        }
    }
    includeContextSummaryInMessages(list, contextSummary)
    return JsonArray(list)
}

data class BuiltMessageRequest(
    val bodyJson: String,
    val messages: JsonArray,
    val maxTokens: Int,
    val hasFiles: Boolean,
    /** 按实际序列化消息估算的输入 token，用于服务端超限反馈后的本地校准。 */
    val inputTokens: Int = 0,
)

fun messagesContainFile(messages: JsonArray): Boolean =
    messages.any { msg ->
        val content = (msg as? JsonObject)?.get("content") as? JsonArray ?: return@any false
        content.any { block ->
            val type = ((block as? JsonObject)?.get("type") as? JsonPrimitive)?.content
            type == "image" || type == "document"
        }
    }

fun buildCreateMessageRequest(
    model: String = MODEL,
    systemPrompt: String = SYSTEM_PROMPT,
    history: List<Message>,
    question: Message.User,
    latestReminder: String,
    thinking: Boolean,
    search: Boolean,
    requestTitle: Boolean,
    prefix: Message.Assistant? = null,
    prefixThinking: Boolean = thinking,
    maxOutputTokensCap: Int = MAX_OUTPUT_TOKENS,
    includeExtensions: Boolean = true,
    contextSummary: String? = null,
    safetyLevel: String = "low",
): BuiltMessageRequest {
    val messages = buildRequestMessages(
        history = history,
        question = question,
        latestReminder = latestReminder,
        prefix = prefix,
        prefixThinking = prefixThinking,
        contextSummary = contextSummary,
    )
    val estimatedInput = estimateRequestInputTokens(systemPrompt, history, question, prefix, contextSummary)
    val maxTokens = computeDynamicMaxTokens(estimatedInput, thinking = thinking, cap = maxOutputTokensCap)

    val systemBlocks = JsonArray(
        listOf(
            buildJsonObject {
                put("type", "text")
                put("text", systemPrompt)
                put("cache_control", EPHEMERAL_CACHE_CONTROL)
            }
        )
    )

    val bodyObj = buildJsonObject {
        put("model", model)
        put("max_tokens", maxTokens)
        put("system", systemBlocks)
        put("messages", messages)
        put("thinking", buildJsonObject {
            put("type", if (thinking) "enabled" else "disabled")
        })
        if (includeExtensions) {
            put("safety_check", buildJsonObject { put("level", if (safetyLevel == "high") "high" else "low") })
            val tools = buildList {
                add(buildJsonObject {
                    put("type", "deepseek_read_url")
                    put("name", "deepseek_read_url")
                })
                if (search) {
                    add(buildJsonObject {
                        put("type", "deepseek_web_search")
                        put("name", "deepseek_web_search")
                    })
                }
            }
            put("tools", JsonArray(tools))
            if (requestTitle) {
                put("title", buildJsonObject { put("enabled", true) })
            }
        }
        put("stream", true)
    }

    return BuiltMessageRequest(
        bodyJson = bodyObj.toString(),
        messages = messages,
        maxTokens = maxTokens,
        hasFiles = messagesContainFile(messages),
        inputTokens = estimatedInput,
    )
}

enum class FileErrorCode { FILE_ID_MISSING, FILE_DATA_MISSING, INVALID_FILE_ID }

private val FILE_ERROR_PATTERNS: List<Pair<FileErrorCode, Regex>> = listOf(
    FileErrorCode.FILE_ID_MISSING to Regex("file_ids do not exist or are not created under your account", RegexOption.IGNORE_CASE),
    FileErrorCode.FILE_DATA_MISSING to Regex("file data not found for file_id", RegexOption.IGNORE_CASE),
    FileErrorCode.INVALID_FILE_ID to Regex("""\.source\.file_id: invalid file_id""", RegexOption.IGNORE_CASE),
)

private val FILE_ID_REGEX = Regex("""file-[\w-]+""")
private val REJECTED_IMAGE_REGEX = Regex(
    """^\.?messages\.(\d+)\.content\.(\d+): (?:You have uploaded an (?:unsupported|invalid) image|The image is too large to process)\b""",
    RegexOption.IGNORE_CASE,
)
private val CONTEXT_OVERFLOW_REGEX = Regex(
    """\b(?:maximum context length|context (?:window|length)(?: (?:is|was))? exceeded|exceeds? (?:the |this model.s )?(?:maximum |max )?context (?:window|length)|input[-_ ]tokens? exceed(?:s|ed)? the limit|user input too long, \d+ tokens exceeds max \d+ tokens)\b""",
    RegexOption.IGNORE_CASE,
)
private val ATTACHMENT_OVERFLOW_REGEX = Regex(
    """\b(?:too many|at most \d+) (?:documents|images)\b|\b(?:document|image) (?:count|tokens|text size|total size) (?:limit exceeded|exceeds?)\b""",
    RegexOption.IGNORE_CASE,
)
private val EXTENDED_TOO_LONG_REGEX = Regex(
    """\buser input too long, \d+ tokens exceeds max 32768 tokens\b""",
    RegexOption.IGNORE_CASE,
)
private val UPLOAD_PARSE_FAILED_PATTERNS = listOf(
    Regex("""You have uploaded an (?:unsupported|invalid) (?:file|image)""", RegexOption.IGNORE_CASE),
    Regex("""The image is too large to process""", RegexOption.IGNORE_CASE),
    Regex("""password-protected""", RegexOption.IGNORE_CASE),
    Regex("""Failed to recognize the file""", RegexOption.IGNORE_CASE),
)

fun getFileErrorCode(error: ApiError): FileErrorCode? {
    if (error.status != 400) return null
    val msg = error.message ?: return null
    return FILE_ERROR_PATTERNS.firstOrNull { (_, pattern) -> pattern.containsMatchIn(msg) }?.first
}

fun extractFileIds(message: String?): Set<String> =
    if (message.isNullOrEmpty()) emptySet()
    else FILE_ID_REGEX.findAll(message).map { it.value }.toSet()

fun getRejectedImagePosition(error: ApiError): Pair<Int, Int>? {
    if (error.status != 400 && error.kind != ApiErrorKind.STREAM) return null
    val match = REJECTED_IMAGE_REGEX.find(error.message ?: return null) ?: return null
    val msgIdx = match.groupValues[1].toIntOrNull() ?: return null
    val blockIdx = match.groupValues[2].toIntOrNull() ?: return null
    return msgIdx to blockIdx
}

fun getRejectedFileIdAtPosition(messages: JsonArray, msgIdx: Int, blockIdx: Int): String? {
    val msg = messages.getOrNull(msgIdx) as? JsonObject ?: return null
    if ((msg["role"] as? JsonPrimitive)?.content != "user") return null
    val content = msg["content"] as? JsonArray ?: return null
    val block = content.getOrNull(blockIdx) as? JsonObject ?: return null
    if ((block["type"] as? JsonPrimitive)?.content != "image") return null
    val source = block["source"] as? JsonObject ?: return null
    if ((source["type"] as? JsonPrimitive)?.content != "file") return null
    return (source["file_id"] as? JsonPrimitive)?.content
}

fun isContextOverflow(error: ApiError): Boolean {
    if (error.status != 400 && error.kind != ApiErrorKind.STREAM) return false
    if (error.code == "context_length_exceeded" || error.code == "context_window_exceeded") return true
    val msg = error.message ?: return false
    return CONTEXT_OVERFLOW_REGEX.containsMatchIn(msg) || ATTACHMENT_OVERFLOW_REGEX.containsMatchIn(msg)
}

fun isExtendedInputTooLong(error: ApiError): Boolean =
    error.kind == ApiErrorKind.HTTP &&
        error.status == 400 &&
        EXTENDED_TOO_LONG_REGEX.containsMatchIn(error.message ?: "")

fun isUploadParseFailed(error: ApiError): Boolean {
    if (error.status != 400) return false
    val msg = error.message ?: return false
    return UPLOAD_PARSE_FAILED_PATTERNS.any { it.containsMatchIn(msg) }
}

fun isTransientRetryableError(error: ApiError): Boolean {
    if (error.kind == ApiErrorKind.NETWORK) return true
    if (error.kind == ApiErrorKind.HTTP) {
        val status = error.status ?: return false
        return status == 429 || status >= 500
    }
    return false
}

/** 中断错误是否属于可带前缀续写的可恢复类型；鉴权/余额等不可自动续写。 */
fun isRecoverableReplyErrorKind(kind: String, status: Int?): Boolean {
    if (kind == "network" || kind == "protocol") return true
    if (kind != "http") return false
    return status == null || status == 429 || status >= 500
}


fun isUnauthorizedError(error: ApiError): Boolean =
    error.status == 401 || error.status == 403


fun isInsufficientBalanceError(error: ApiError): Boolean =
    error.status == 402

private const val MAX_RETRY_AFTER_SEC = 60

fun backoffDelayMs(
    attempt: Int,
    baseDelayMs: Long = RETRY_BASE_DELAY_MS,
    retryAfterSec: Int? = null,
): Long {
    if (retryAfterSec != null && retryAfterSec > 0) {
        return retryAfterSec.coerceAtMost(MAX_RETRY_AFTER_SEC) * 1000L
    }
    return baseDelayMs shl attempt.coerceIn(0, 5)
}
