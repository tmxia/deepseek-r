package io.github.tmxia.deepseekr.data

import io.github.tmxia.deepseekr.data.ReplyBlock.Text
import io.github.tmxia.deepseekr.data.ReplyBlock.Thinking
import io.github.tmxia.deepseekr.data.ReplyBlock.Tool
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val HISTORY_TOOL_RESULT_MAX_CHARS = 1500

/**
 * 递归截断工具负载中的长字符串叶子：保留头尾与截断标记，短字段（URL、工具名、ID、入参）原样保留，
 * 使历史工具结果的实际发送体量、token 估算与摘要输入使用同一上限。
 */
internal fun trimLongToolJson(element: JsonElement, maxChars: Int = HISTORY_TOOL_RESULT_MAX_CHARS): JsonElement =
    when (element) {
        is JsonPrimitive -> {
            if (!element.isString) element
            else {
                val text = element.content
                if (text.length <= maxChars) element
                else JsonPrimitive(
                    text.take(maxChars / 2) +
                        "\n\n…（较早工具结果已截断，原长度 ${text.length} 字符；可依据保留的 URL/ID 重新获取）\n\n" +
                        text.takeLast(maxChars / 2),
                )
            }
        }
        is JsonArray -> JsonArray(element.map { trimLongToolJson(it, maxChars) })
        is JsonObject -> JsonObject(element.mapValues { (_, value) -> trimLongToolJson(value, maxChars) })
        else -> element
    }

fun toAssistantMessageParam(
    reply: Message.Assistant,
    prefix: Boolean = false,
    thinking: Boolean = false,

    trimLongToolResults: Boolean = false,
): JsonObject {
    val content = mutableListOf<JsonObject>()
    val unsignedReadLinks = HashSet<String>()
    for (block in reply.blocks) {
        if (block !is Tool) continue
        val payload = block.payload
        val pType = (payload["type"] as? JsonPrimitive)?.content
        val pKind = (payload["kind"] as? JsonPrimitive)?.content
        val cObj = payload["content"] as? JsonObject
        val cType = (cObj?.get("type") as? JsonPrimitive)?.content
        val sig = (payload["signature"] as? JsonPrimitive)?.content
        if (pType == "web_fetch_tool_result" && pKind == "read_link" && cType == "web_fetch_result" && sig.isNullOrBlank()) {
            (payload["tool_use_id"] as? JsonPrimitive)?.content?.let { unsignedReadLinks.add(it) }
        }
    }
    var pendingText: StringBuilder? = null
    fun flushText() {
        val sb = pendingText ?: return
        pendingText = null
        if (sb.isNotEmpty()) {
            content.add(buildJsonObject {
                put("type", "text")
                put("text", sb.toString())
            })
        }
    }
    for (block in reply.blocks) {
        if (prefix && block is Thinking && block.thinking.isBlank()) {
            continue
        }
        when (block) {
            is Text -> {
                if (block.isTemplate) {
                    flushText()
                    continue
                }
                val clean = stripProjectName(block.text)
                val sb = pendingText
                if (sb != null) {
                    sb.append(clean)
                } else if (clean.isNotEmpty()) {
                    val prevType = (content.lastOrNull()?.get("type") as? JsonPrimitive)?.content
                    val joiner = if (prevType == "text") "\n\n" else ""
                    pendingText = StringBuilder(joiner).append(clean)
                }
            }
            is Thinking -> {
                flushText()
                if (prefix && thinking) {
                    content.add(buildJsonObject {
                        put("type", "thinking")
                        put("thinking", stripProjectName(block.thinking))
                        put("signature", block.signature ?: "")
                    })
                }
            }
            is Tool -> {
                flushText()
                val payload = block.payload
                val pType = (payload["type"] as? JsonPrimitive)?.content
                val pKind = (payload["kind"] as? JsonPrimitive)?.content
                val trimmedPayload = if (trimLongToolResults) {
                    trimLongToolJson(payload, HISTORY_TOOL_RESULT_MAX_CHARS) as JsonObject
                } else payload
                if (pType == "server_tool_use" && pKind == "read_link") {
                    val id = (payload["id"] as? JsonPrimitive)?.content
                    if (id == null || id !in unsignedReadLinks) {
                        content.add(trimmedPayload)
                    }
                } else if (pType == "web_fetch_tool_result" && pKind == "read_link") {
                    val toolUseId = (payload["tool_use_id"] as? JsonPrimitive)?.content
                    if (toolUseId == null || toolUseId !in unsignedReadLinks) {
                        content.add(trimmedPayload)
                    }
                }
            }
        }
    }
    flushText()
    return buildJsonObject {
        put("role", "assistant")
        put("content", JsonArray(content))
    }
}
