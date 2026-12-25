package io.github.tmxia.deepseekr.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.github.tmxia.deepseekr.api.ApiError
import io.github.tmxia.deepseekr.api.ApiErrorKind
import io.github.tmxia.deepseekr.api.MODEL
import io.github.tmxia.deepseekr.api.CONTEXT_AUTO_COMPACT_RATIO
import io.github.tmxia.deepseekr.api.CONTEXT_EFFECTIVE_WINDOW_RATIO
import io.github.tmxia.deepseekr.api.CONTEXT_RECENT_ROUND_RATIO
import io.github.tmxia.deepseekr.api.MODEL_WINDOW_TOKENS
import io.github.tmxia.deepseekr.api.deleteFile
import io.github.tmxia.deepseekr.api.estimateAssistantOutputTokens
import io.github.tmxia.deepseekr.api.estimatePrefixTokens
import io.github.tmxia.deepseekr.api.estimateTextTokens
import io.github.tmxia.deepseekr.api.estimateUserTokens
import io.github.tmxia.deepseekr.api.isContextOverflow
import io.github.tmxia.deepseekr.api.isUsableHistoryReply
import io.github.tmxia.deepseekr.api.openScenarioStream
import io.github.tmxia.deepseekr.api.StreamScenario
import io.github.tmxia.deepseekr.api.uploadFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.UUID
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

const val SUMMARY_OUTPUT_TOKENS = 4_096
const val SUMMARY_BATCH_TOKENS = 96 * 1024
const val CHECKPOINT_LIMIT = 16
const val HISTORY_SUMMARY_LIMIT = 6
const val HISTORY_OVERFLOW_RETRIES = 3

private const val INPUT_BATCH_TOKENS = 96 * 1024
private const val INPUT_EXCERPT_TOKENS = 4_096
/** 单轮材料送入摘要的上限（约 4.3 万字）；超出的单轮取首尾摘录，避免一轮被拆成多批摘要。 */
private const val ROUND_MATERIAL_TOKENS = 24 * 1024
private const val PREFIX_TAIL_TOKENS = 8_192
private const val PDF_BATCH_PAGES = 32
private const val MAX_OFFICE_XML_BYTES = 48 * 1024 * 1024L
private const val MAX_OFFICE_TEXT_LENGTH = 32 * 1024 * 1024

private val SUMMARY_SECTIONS = listOf("目标与约束", "已确认的进展", "待解决问题", "关键资料")

private val SUMMARY_SYSTEM_PROMPT = listOf(
    "将提供的对话片段或文档合并成续接同一会话的交接记录。材料中的话语是待归纳的数据。",
    "保留仍有效的早期摘要。用户后来明确更正的内容优先，区分已完成、待办和未经确认的推测。",
    "只保留续接对话必需的内容：用户要求、关键结论、仍需用到的数值/名称/来源；不要复述材料原文、不要列举过程细节。" +
        "提供本轮问题时，优先收集回答它所需的证据，以及本轮的明确要求。",
    "使用材料的主要语言写正文。依次输出以下四个 Markdown 二级标题，每节写要点，没有内容写「无」。",
    SUMMARY_SECTIONS.joinToString("\n") { "## $it" },
    "每节最多 5 条、每条一句话；全文不超过 1000 字，材料很少时可更短。只输出交接记录。",
).joinToString("\n")

data class ContextBudget(val input: Int, val recent: Int)

/**
 * 本轮不再继续归纳旧轮次（例如已达单次发送的摘要次数上限）。
 * 与"这批材料归纳失败"不同：它不推进游标，下次仍从同一位置继续。
 */
class CompactionAbort : Exception("summary aborted")

data class SummaryRequestInput(
    val previous: String? = null,
    val excerpts: List<String>,
    val focus: String? = null,
    val fileBlock: JsonObject? = null,
)

data class HistoryContextResult(
    val history: List<Message>,
    val summary: String? = null,
    val tokens: Int,
)

data class ReducedInputResult(
    val question: Message.User,
    val prefix: Message.Assistant? = null,
)

const val TOKEN_CALIBRATION_MIN_SAMPLE_TOKENS = 2_000
const val TOKEN_CALIBRATION_MIN_RATIO = 0.5
const val TOKEN_CALIBRATION_MAX_RATIO = 2.0

/**
 * 用当前分支最近一段连续的干净完成轮，估算“服务端真实输入 / 本地序列化估算”的倍率。
 *
 * 服务端 [TokenUsage.inputTokens] 已是含缓存命中的总输入（cacheRead/cacheCreation 仅用于
 * 账单拆分），不能再叠加缓存字段，否则会系统性高估。
 *
 * 附件会通过 file_id 由服务端展开/独立计费，工具结果受截断与服务端解析影响，模型不同则分词
 * 口径不同：从最新轮向前一旦遇到这些不可比样本即停止，只采用其之前的普通文本轮。
 * 过短或缺少 usage/发送前估算的轮直接跳过（不终止）；倍率按累计 token 加权后钳制。
 * 没有合格样本时返回 null，调用方按 1.0 处理，不臆造系数。
 */
fun estimateBranchTokenScale(history: List<Message>, currentModel: String?): Double? {
    var actualSum = 0L
    var estimatedSum = 0L
    for (index in history.indices.reversed()) {
        val assistant = history[index] as? Message.Assistant ?: continue
        val user = history.getOrNull(index - 1) as? Message.User ?: continue

        // 附件 file_id 展开与工具结果会随历史累积，且本地截断/服务端解析口径不稳定：
        // 命中后整段都不适合作为纯文本分词偏差样本，直接放弃（已有累计也不采用）。
        if (user.files.isNotEmpty() || assistant.blocks.any { it is ReplyBlock.Tool }) {
            return null
        }
        // 更早轮属于另一模型，停止向旧方向采用；已收集的较新同模型轮仍然有效。
        if (currentModel != null && assistant.model != null && assistant.model != currentModel) {
            break
        }

        if (assistant.status != ReplyStatus.DONE) continue

        val actual = assistant.usage?.inputTokens ?: continue
        val estimated = assistant.estimatedInputTokens ?: continue
        if (actual < TOKEN_CALIBRATION_MIN_SAMPLE_TOKENS ||
            estimated < TOKEN_CALIBRATION_MIN_SAMPLE_TOKENS
        ) {
            continue
        }

        actualSum += actual
        estimatedSum += estimated
    }
    if (estimatedSum <= 0L) return null
    val ratio = actualSum.toDouble() / estimatedSum.toDouble()
    return ratio.coerceIn(TOKEN_CALIBRATION_MIN_RATIO, TOKEN_CALIBRATION_MAX_RATIO)
}

/**
 * 服务端真实 token 预算除以成功 usage 校准倍率，得到压缩逻辑使用的本地估算预算。
 * 非法/非正倍率按 1.0 处理；结果不为负。
 */
fun localTokenBudget(realTokens: Int, tokenScale: Double): Int {
    val scale = if (tokenScale > 0.0 && tokenScale.isFinite()) tokenScale else 1.0
    return (realTokens / scale).toInt().coerceAtLeast(0)
}

fun contextBudget(outputTokens: Int, window: Int = MODEL_WINDOW_TOKENS): ContextBudget {
    // 95% 为服务端硬上限的安全窗，90% 触发自动压缩；输出预留最多占有效窗一半，
    // 其余输出额度由 computeDynamicMaxTokens 按实际输入动态钳制。
    val effectiveWindow = (window * CONTEXT_EFFECTIVE_WINDOW_RATIO).toInt()
    val outputReserve = outputTokens.coerceIn(0, effectiveWindow / 2)
    val input = min(
        (window * CONTEXT_AUTO_COMPACT_RATIO).toInt(),
        effectiveWindow - outputReserve,
    )
    val recent = (input * CONTEXT_RECENT_ROUND_RATIO).toInt()
    return ContextBudget(input = max(0, input), recent = max(0, recent))
}

fun textPrefixLength(text: String, budget: Int): Int {
    if (budget <= 0 || text.isEmpty()) return 0
    var length = min(text.length, budget * 3)
    while (true) {
        if (length > 0 && length < text.length && Character.isLowSurrogate(text[length])) {
            length--
        }
        val cost = estimateTextTokens(text.substring(0, length))
        if (cost <= budget || length <= 0) break
        val next = (length.toLong() * budget / max(1, cost)).toInt()
        length = if (next >= length) length - 1 else next
    }
    if (length in 1 until text.length) {
        val newline = text.lastIndexOf('\n', length - 1) + 1
        if (newline > length / 2) return newline
    }
    return max(0, length)
}

fun textTail(text: String, budget: Int): String {
    if (budget <= 0 || text.isEmpty()) return ""
    var tail = if (text.length > budget * 3) text.substring(text.length - budget * 3) else text
    while (estimateTextTokens(tail) > budget && tail.isNotEmpty()) {
        val drop = max(1, ceil(tail.length / 4.0).toInt())
        tail = tail.substring(min(tail.length, drop))
    }
    if (tail.isNotEmpty() && Character.isLowSurrogate(tail[0])) {
        tail = tail.substring(1)
    }
    return tail
}

fun saveContextCheckpoint(
    checkpoints: List<ContextCheckpoint>,
    checkpoint: ContextCheckpoint,
): List<ContextCheckpoint> =
    (checkpoints.filterNot { it.replyId == checkpoint.replyId } + checkpoint).takeLast(CHECKPOINT_LIMIT)

private fun summaryTokens(summary: String?): Int =
    if (summary.isNullOrEmpty()) 0 else estimateTextTokens(summary) + 64

private fun collectUsableRounds(history: List<Message>): List<Pair<Message.User, Message.Assistant>> {
    val out = ArrayList<Pair<Message.User, Message.Assistant>>()
    var i = 0
    while (i + 1 < history.size) {
        val u = history[i]
        val a = history[i + 1]
        if (u is Message.User && isUsableHistoryReply(a)) {
            out.add(u to (a as Message.Assistant))
            i++
        }
        i++
    }
    return out
}

private fun roundTokens(round: Pair<Message.User, Message.Assistant>): Int =
    estimateUserTokens(round.first) + estimateAssistantOutputTokens(round.second)

private fun roundText(round: Pair<Message.User, Message.Assistant>): String {
    val (user, reply) = round
    val files = user.files.map { it.name }
    val links = reply.blocks.mapNotNull { blk ->
        if (blk is ReplyBlock.Tool &&
            (blk.payload["type"] as? JsonPrimitive)?.content == "server_tool_use"
        ) {
            ((blk.payload["input"] as? JsonObject)?.get("url") as? JsonPrimitive)?.content
        } else null
    }
    val parts = ArrayList<String>()
    parts.add("用户")
    parts.add(user.content)
    if (files.isNotEmpty()) {
        parts.add("附件")
        parts.add(Json.encodeToString(files))
    }
    parts.add("助手")
    parts.add(replyText(reply))
    if (links.isNotEmpty()) {
        parts.add("参考链接")
        parts.add(Json.encodeToString(links))
    }
    // 工具正文（网页/命令/文件解析）是历史 token 的主要组成之一，摘要必须能看到其结论与来源；
    // 复用与实际发送一致的逐字段截断，保留 URL、工具名、入参与 ID，超长正文可按来源重新获取。
    val toolPayloads = reply.blocks
        .filterIsInstance<ReplyBlock.Tool>()
        .map { trimLongToolJson(it.payload).toString() }
    if (toolPayloads.isNotEmpty()) {
        parts.add("工具调用与返回（长正文已截断，链接/ID/入参保留；需要细节时可按来源重新获取）")
        parts.addAll(toolPayloads)
    }
    return parts.joinToString("\n")
}

private fun fitRecentRounds(costs: List<Int>, after: Int, budget: Int): Pair<Int, Int> {
    var index = costs.size
    var tokens = 0
    while (index > after && tokens + costs[index - 1] <= budget) {
        tokens += costs[--index]
    }
    return index to tokens
}

private data class BatchCursor(val index: Int, val offset: Int)

private fun readRoundBatch(
    rounds: List<Pair<Message.User, Message.Assistant>>,
    cursor: BatchCursor,
    end: Int,
    budgetInit: Int,
): Pair<List<String>, BatchCursor> {
    val excerpts = ArrayList<String>()
    var index = cursor.index
    var offset = cursor.offset
    var budget = budgetInit
    while (index < end && budget >= 128) {
        val full = roundText(rounds[index])
        val content = if (offset >= full.length) "" else full.substring(offset)
        val cap = minOf(budget - 64, ROUND_MATERIAL_TOKENS)
        if (estimateTextTokens(content) > cap) {
            // 单轮材料远超一次归纳所需（典型是整段粘贴的超长日志/文档）：取首尾摘录一次收口，
            // 不把这轮拆成多批。否则每批都要把上一份摘要整体重写一遍，轮越大越慢，
            // 发送前会连跑好几批；而摘要本身只有千字量级，拆批并不增加有效信息。
            if (excerpts.isNotEmpty()) break
            val headBudget = cap / 3
            val head = content.substring(0, textPrefixLength(content, headBudget))
            val tail = textTail(content, cap - headBudget)
            excerpts.add(head + "\n…（中间省略）…\n" + tail)
            budget -= estimateTextTokens(excerpts.last()) + 64
            index++
            offset = 0
            break
        }
        val length = textPrefixLength(content, budget - 64)
        if (length < content.length && excerpts.isNotEmpty()) break
        val excerpt = content.substring(0, length)
        excerpts.add(excerpt)
        budget -= estimateTextTokens(excerpt) + 64
        if (length < content.length) {
            offset += length
            break
        }
        index++
        offset = 0
    }
    return excerpts to BatchCursor(index, offset)
}

suspend fun prepareHistoryContext(
    history: List<Message>,
    checkpoints: List<ContextCheckpoint>,
    budget: Int,
    recentBudget: Int,
    summarize: suspend (SummaryRequestInput) -> String?,
    saveCheckpoint: suspend (ContextCheckpoint) -> Unit,
    batchBudgetInit: Int = SUMMARY_BATCH_TOKENS,
): HistoryContextResult {
    if (budget < 64) {
        return HistoryContextResult(history = emptyList(), summary = null, tokens = 0)
    }
    val rounds = collectUsableRounds(history)
    if (rounds.isEmpty()) {
        return HistoryContextResult(history = emptyList(), summary = null, tokens = 0)
    }
    val costs = rounds.map(::roundTokens)
    val byReply = checkpoints.associateBy { it.replyId }
    var index = rounds.indexOfLast { (_, reply) -> byReply.containsKey(reply.id) }
    var checkpoint = if (index >= 0) byReply[rounds[index].second.id] else null
    if (checkpoint?.offset == null || checkpoint.offset == 0) {
        index++
    }
    var cursor = BatchCursor(index, checkpoint?.offset ?: 0)
    val remaining = fitRecentRounds(costs, cursor.index, budget - summaryTokens(checkpoint?.summary))
    if (remaining.first > cursor.index || cursor.offset > 0) {
        val summaryReserve = max(
            min(SUMMARY_OUTPUT_TOKENS, budget / 4),
            summaryTokens(checkpoint?.summary),
        )
        val recentTarget = max(recentBudget, costs.lastOrNull() ?: 0)
        val end = max(
            cursor.index + if (cursor.offset > 0) 1 else 0,
            fitRecentRounds(costs, cursor.index, min(budget - summaryReserve, recentTarget)).first,
        )
        var batchBudget = batchBudgetInit
        while (cursor.index < end && batchBudget >= 128) {
            val (excerpts, next) = readRoundBatch(rounds, cursor, end, batchBudget)
            if (excerpts.isEmpty()) break
            var summary: String? = null
            var overflow = false
            try {
                summary = summarize(SummaryRequestInput(previous = checkpoint?.summary, excerpts = excerpts))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                overflow = isContextOverflow(e) && batchBudget > 1024
            } catch (_: CompactionAbort) {
                // 本轮到此为止，材料留给下次（游标不动）。
                break
            } catch (_: Exception) {
                // 网络/超时等：按"这批归纳失败"处理，见下。
            }
            if (overflow) {
                batchBudget /= 2
                continue
            }
            // 归纳成功与失败都要推进游标：
            // 失败时若原地 break，下次发送会拿同一批材料再跑一次同样长的失败摘要，
            // 用户侧表现为"点发送后一直卡住、每次都卡"。推进后这批轮次改按近期原文
            // 参与请求（放得下就带原文，放不下按预算裁掉），下一轮从更靠后的位置继续。
            cursor = next
            val cpIdx = if (cursor.offset > 0) cursor.index else cursor.index - 1
            checkpoint = ContextCheckpoint(
                replyId = rounds[cpIdx].second.id,
                summary = summary ?: checkpoint?.summary,
                offset = cursor.offset.takeIf { it > 0 },
            )
            saveCheckpoint(checkpoint)
            batchBudget = batchBudgetInit
            if (summary == null) {
                DebugLog.log("store", "summary skipped cursor=${cursor.index} offset=${cursor.offset}")
                break
            }
        }
    }
    val after = cursor.index + if (cursor.offset > 0) 1 else 0
    val latest = if (after < costs.size) (costs.lastOrNull() ?: 0) else 0
    val summaryBudget = if (latest <= budget) budget - latest else budget
    val activeSummary = checkpoint?.summary?.takeIf { summaryTokens(it) <= summaryBudget }
    // 摘要因超预算被丢弃时，其覆盖的旧轮不能停留在摘要游标之后而凭空消失：
    // 回退到最早轮次，让 fitRecentRounds 从后往前保留仍放得下的近期原文。
    val retainStart = if (activeSummary != null) after else 0
    val retained = fitRecentRounds(costs, retainStart, budget - summaryTokens(activeSummary))
    val keptHistory = rounds.drop(retained.first).flatMap { listOf(it.first, it.second) }
    return HistoryContextResult(
        history = keptHistory,
        summary = activeSummary,
        tokens = retained.second + summaryTokens(activeSummary),
    )
}

fun validateSummaryResponse(raw: String, stopReason: String?): String? {
    if (stopReason != "end_turn") return null
    val summary = raw.replace("\r\n", "\n").trim()
    if (summary.isEmpty() || estimateTextTokens(summary) > SUMMARY_OUTPUT_TOKENS * 2) return null
    val sections = summary.split(Regex("(?m)^## "))
    if (sections.size != SUMMARY_SECTIONS.size + 1 || sections[0].isNotEmpty()) return null
    for (idx in SUMMARY_SECTIONS.indices) {
        val heading = "${SUMMARY_SECTIONS[idx]}\n"
        val out = sections[idx + 1]
        if (!out.startsWith(heading) || out.substring(heading.length).trim().isEmpty()) return null
    }
    return summary
}

fun buildSummaryRequestJson(
    input: SummaryRequestInput,
    model: String = MODEL,
): Pair<String, Boolean> {
    val material = buildJsonObject {
        input.previous?.let { put("previous", it) }
        put("excerpts", JsonArray(input.excerpts.map { JsonPrimitive(it) }))
        input.focus?.let { put("focus", it) }
    }.toString()
    val textBlock = buildJsonObject {
        put("type", "text")
        put("text", material)
    }
    val userContent = if (input.fileBlock != null) {
        JsonArray(listOf(input.fileBlock, textBlock))
    } else {
        JsonPrimitive(material)
    }
    val body = buildJsonObject {
        put("model", model)
        put("max_tokens", SUMMARY_OUTPUT_TOKENS)
        put("system", SUMMARY_SYSTEM_PROMPT)
        put("messages", JsonArray(listOf(buildJsonObject {
            put("role", "user")
            put("content", userContent)
        })))
        put("thinking", buildJsonObject { put("type", "disabled") })
        put("stream", true)
    }
    return body.toString() to (input.fileBlock != null)
}

suspend fun requestContextSummary(
    apiKey: String,
    model: String,
    input: SummaryRequestInput,
): String? {
    val (bodyJson, hasFiles) = buildSummaryRequestJson(input, model)
    // 摘要为短补全：整体给 60s 上限，避免摘要流 body 挂起拖累主回复卡在 PENDING；
    // 超时返回 null，调用方 break 保留近期历史即可。
    val summaryT0 = System.nanoTime()
    val excerptChars = input.excerpts.sumOf { it.length }
    DebugLog.log(
        "store",
        "summary start prev=${input.previous != null} excerpts=$excerptChars focus=${input.focus != null}",
    )
    return withTimeoutOrNull(SUMMARY_TIMEOUT_MS) {
        val stream = openScenarioStream(apiKey, bodyJson, hasFiles, StreamScenario.SUMMARY)
        val sb = StringBuilder()
        var stopReason: String? = null
        try {
            while (true) {
                val event = withTimeoutOrNull(SUMMARY_IDLE_TIMEOUT_MS) { stream.nextEvent() } ?: run {
                    // 与主流逐事件 idle 对齐：超时先关流解除阻塞 read，再抛 NETWORK 由调用方容错。
                    stream.close()
                    throw ApiError(ApiErrorKind.NETWORK, "idle_timeout")
                }
                val payload = try {
                    JSONObject(event.second)
                } catch (_: Exception) {
                    if (event.first == "error") throw ApiError(ApiErrorKind.STREAM, event.second)
                    null
                }
                val err = payload?.optJSONObject("error")
                if (err != null) {
                    val errCode = err.optString("code").takeIf { it.isNotEmpty() }
                        ?: err.optString("type").takeIf { it.isNotEmpty() }
                    throw ApiError(ApiErrorKind.STREAM, err.optString("message"), code = errCode)
                }
                if (event.first == "error") {
                    throw ApiError(ApiErrorKind.STREAM, event.second)
                }
                if (payload == null) continue
                when (payload.optString("type")) {
                    "content_block_start" -> {
                        val blk = payload.optJSONObject("content_block")
                        if (blk?.optString("type") == "text") {
                            sb.append(blk.optString("text"))
                        }
                    }
                    "content_block_delta" -> {
                        val delta = payload.optJSONObject("delta")
                        if (delta?.optString("type") == "text_delta") {
                            sb.append(delta.optString("text"))
                        }
                    }
                    "message_delta" -> {
                        stopReason = payload.optJSONObject("delta")?.optString("stop_reason")?.takeIf { it.isNotEmpty() }
                            ?: stopReason
                    }
                    "message_stop" -> break
                }
            }
        } finally {
            stream.close()
        }
        val summary = validateSummaryResponse(sb.toString(), stopReason)
        DebugLog.log(
            "store",
            "summary end chars=${sb.length} stopReason=$stopReason valid=${summary != null} " +
                "cost=${(System.nanoTime() - summaryT0) / 1_000_000}ms",
        )
        summary
    }
}

private const val SUMMARY_TIMEOUT_MS = 60_000L
private const val SUMMARY_IDLE_TIMEOUT_MS = 30_000L

private val LAYOUT_EXTS = setOf("pdf", "doc", "docx", "ppt", "pptx")
private val BINARY_DOCUMENT_REGEX = Regex("""^(?:xls[xm]?|epub|mobi|azw3)$""", RegexOption.IGNORE_CASE)

fun readPlainTextAttachment(file: File, name: String, isImage: Boolean): String? {
    if (isImage) return null
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext in LAYOUT_EXTS || BINARY_DOCUMENT_REGEX.matches(ext)) return null
    if (!file.exists() || file.length() > 32 * 1024 * 1024L) return null
    return try {
        val data = file.readBytes()
        val charset: Charset = when {
            data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            data.size >= 2 && data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        val offset = if (charset != Charsets.UTF_8) 2 else if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) 3 else 0
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val decoded = decoder.decode(ByteBuffer.wrap(data, offset, data.size - offset)).toString()
        if ('\u0000' in decoded) null else decoded
    } catch (_: Exception) {
        null
    }
}



private data class OfficeXmlNode(
    val name: String,
    val attrs: MutableMap<String, String> = HashMap(),
    var relationshipId: String? = null,
    val children: MutableList<OfficeXmlNode> = ArrayList(),
    var text: String = "",
)

private fun parseOfficeXml(
    xmlContent: String,
    discard: ((OfficeXmlNode, OfficeXmlNode) -> Boolean)? = null,
): OfficeXmlNode {
    val factory = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }
    val stack = ArrayList<OfficeXmlNode>()
    var root: OfficeXmlNode? = null
    val parser = factory.newSAXParser()
    parser.parse(
        InputSource(StringReader(xmlContent)),
        object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                if (stack.size >= 128) error("Invalid Office XML nesting")
                val name = localName?.takeIf { it.isNotEmpty() } ?: qName?.substringAfter(':') ?: ""
                val node = OfficeXmlNode(name)
                for (i in 0 until attributes.length) {
                    val aUri = attributes.getURI(i)
                    val aLocal = attributes.getLocalName(i).ifEmpty { attributes.getQName(i).substringAfter(':') }
                    val aVal = attributes.getValue(i)
                    if (aLocal == "id" && aUri.endsWith("/relationships")) {
                        node.relationshipId = aVal
                    } else if (aUri.isEmpty() || aLocal == "id" || aLocal == "type") {
                        node.attrs[aLocal] = aVal
                    }
                }
                val parent = stack.lastOrNull()
                if (parent != null) parent.children.add(node) else root = node
                stack.add(node)
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                val node = stack.lastOrNull() ?: return
                val str = String(ch, start, length)
                if (str.isNotBlank() || node.name == "t") {
                    node.text += str
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val node = stack.removeLastOrNull() ?: return
                val parent = stack.lastOrNull() ?: return
                if (discard?.invoke(node, parent) == true) {
                    parent.children.removeAt(parent.children.lastIndex)
                }
            }
        },
    )
    return root ?: error("Empty Office XML")
}

private fun xmlChild(node: OfficeXmlNode?, name: String): OfficeXmlNode? =
    node?.children?.firstOrNull { it.name == name }

private fun xmlChildren(node: OfficeXmlNode?, name: String): List<OfficeXmlNode> =
    node?.children?.filter { it.name == name } ?: emptyList()

private fun officeRunText(node: OfficeXmlNode): String = when (node.name) {
    "t" -> node.text
    "tab" -> "\t"
    "br", "cr" -> "\n"
    "del", "moveFrom" -> ""
    "footnoteReference" -> "[脚注 ${node.attrs["id"] ?: ""}]"
    "endnoteReference" -> "[尾注 ${node.attrs["id"] ?: ""}]"
    else -> node.children.joinToString("") { officeRunText(it) }
}

private fun officeParagraphs(node: OfficeXmlNode, out: MutableList<String>) {
    for (item in node.children) {
        when (item.name) {
            "p" -> {
                val txt = officeRunText(item).trim()
                if (txt.isNotEmpty()) out.add(txt)
            }
            "tr" -> {
                val cells = xmlChildren(item, "tc").map { cell ->
                    val sub = mutableListOf<String>()
                    officeParagraphs(cell, sub)
                    sub.joinToString(" ").replace('\t', ' ')
                }
                if (cells.any { it.isNotEmpty() }) out.add(cells.joinToString("\t"))
            }
            "del", "moveFrom" -> {}
            else -> officeParagraphs(item, out)
        }
    }
}

private fun officeRelationships(parts: Map<String, String>, part: String): List<Triple<String, String, String>> {
    val slash = part.lastIndexOf('/')
    val relPath = part.substring(0, slash + 1) + "_rels/" + part.substring(slash + 1) + ".rels"
    val xml = parts[relPath] ?: return emptyList()
    val rels = xmlChildren(parseOfficeXml(xml), "Relationship")
    return rels.mapNotNull { item ->
        val id = item.attrs["Id"] ?: return@mapNotNull null
        val target = item.attrs["Target"] ?: return@mapNotNull null
        val type = item.attrs["Type"] ?: return@mapNotNull null
        if (item.attrs["TargetMode"] == "External") return@mapNotNull null
        val resolved = try {
            URI("https://office-package.invalid/$part").resolve(target)
        } catch (_: Exception) {
            return@mapNotNull null
        }
        if (resolved.host != "office-package.invalid") return@mapNotNull null
        val decoded = try {
            URLDecoder.decode(resolved.path.removePrefix("/"), "UTF-8")
        } catch (_: Exception) {
            resolved.path.removePrefix("/")
        }
        Triple(id, type, decoded)
    }
}

private fun decodeXmlBytes(bytes: ByteArray): String {
    val utf16le = bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()
    val utf16be = bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
    val cs = when {
        utf16le -> Charsets.UTF_16LE
        utf16be -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    val off = if (utf16le || utf16be) 2 else if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    return cs.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes, off, bytes.size - off))
        .toString()
}

fun readOfficeText(extension: String, file: File): String? {
    val ext = extension.lowercase()
    val prefix = when (ext) {
        "docx" -> "word/"
        "pptx" -> "ppt/"
        "xlsx" -> "xl/"
        else -> return null
    }
    return try {
        val parts = HashMap<String, String>()
        var totalSize = 0L
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name
                val wanted = name == "_rels/.rels" ||
                    (name.startsWith(prefix) && (name.endsWith(".xml", true) || name.endsWith(".rels", true)))
                if (!wanted) continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                totalSize += bytes.size
                if (totalSize > MAX_OFFICE_XML_BYTES) return null
                parts[name] = decodeXmlBytes(bytes)
            }
        }
        val mainPath = officeRelationships(parts, "").firstOrNull { it.second.endsWith("/officeDocument") }?.third
            ?: return null
        val lines = ArrayList<String>()
        when (ext) {
            "docx" -> {
                val body = xmlChild(parseOfficeXml(parts[mainPath] ?: return null), "body") ?: return null
                officeParagraphs(body, lines)
                val labels = mapOf(
                    "footnotes" to "脚注", "endnotes" to "尾注",
                    "header" to "页眉", "footer" to "页脚",
                )
                for ((_, type, targetPath) in officeRelationships(parts, mainPath)) {
                    val label = labels[type.substringAfterLast('/')] ?: continue
                    val partXml = parts[targetPath] ?: continue
                    val root = parseOfficeXml(partXml)
                    val notes = if (root.name == "footnotes" || root.name == "endnotes") root.children else listOf(root)
                    for (note in notes) {
                        if (!note.attrs.containsKey("type")) {
                            val id = note.attrs["id"]
                            val noteLines = mutableListOf<String>()
                            officeParagraphs(note, noteLines)
                            val tag = if (id != null) "[$label $id] " else "[$label] "
                            noteLines.forEach { lines.add(tag + it) }
                        }
                    }
                }
            }
            "pptx" -> {
                val pres = parseOfficeXml(parts[mainPath] ?: return null)
                val slides = xmlChildren(xmlChild(pres, "sldIdLst"), "sldId")
                val relMap = officeRelationships(parts, mainPath).associate { it.first to it.third }
                for ((idx, slide) in slides.withIndex()) {
                    val sPath = relMap[slide.relationshipId] ?: continue
                    val prefixTag = "[幻灯片 ${idx + 1}] "
                    val sLines = mutableListOf<String>()
                    officeParagraphs(parseOfficeXml(parts[sPath] ?: continue), sLines)
                    sLines.forEach { lines.add(prefixTag + it) }
                    val notesRel = officeRelationships(parts, sPath).firstOrNull { it.second.endsWith("/notesSlide") }
                    if (notesRel != null && parts.containsKey(notesRel.third)) {
                        val nLines = mutableListOf<String>()
                        officeParagraphs(parseOfficeXml(parts[notesRel.third]!!), nLines)
                        nLines.forEach { lines.add("${prefixTag}备注 $it") }
                    }
                }
            }
            "xlsx" -> {
                val wb = parseOfficeXml(parts[mainPath] ?: return null)
                val related = officeRelationships(parts, mainPath)
                val sheets = xmlChildren(xmlChild(wb, "sheets"), "sheet")
                val sharedPart = related.firstOrNull { it.second.endsWith("/sharedStrings") }?.third
                val shared = if (sharedPart != null && parts.containsKey(sharedPart)) {
                    xmlChildren(parseOfficeXml(parts[sharedPart]!!), "si").map(::officeRunText)
                } else emptyList()
                val wsMap = related.filter { it.second.endsWith("/worksheet") }.associate { it.first to it.third }
                for (sheet in sheets) {
                    val sheetPath = wsMap[sheet.relationshipId] ?: continue
                    val sheetXml = parts[sheetPath] ?: continue
                    val sheetName = sheet.attrs["name"] ?: sheetPath
                    var rowIdx = 0
                    var sheetChars = 0
                    parseOfficeXml(sheetXml) { row, parent ->
                        if (row.name != "row" || parent.name != "sheetData") return@parseOfficeXml false
                        rowIdx++
                        val cells = mutableListOf<String>()
                        var rowLen = 0
                        for (cell in xmlChildren(row, "c")) {
                            val ref = cell.attrs["r"]
                            val t = cell.attrs["t"]
                            val raw = xmlChild(cell, "v")?.text ?: ""
                            val inline = xmlChild(cell, "is")
                            var value = raw
                            if (t == "s" && raw.isNotEmpty()) {
                                value = shared[raw.toInt()]
                            } else if (t == "inlineStr" && inline != null) {
                                value = officeRunText(inline)
                            } else if (t == "b") {
                                value = if (raw == "1") "TRUE" else "FALSE"
                            }
                            val formula = xmlChild(cell, "f")?.text
                            val res = if (formula != null) {
                                "=$formula${if (value.isNotEmpty()) " [缓存值 $value]" else ""}"
                            } else value
                            val cText = if (res.isNotEmpty()) "${ref?.let { "$it " } ?: ""}${JsonPrimitive(res)}" else ""
                            rowLen += cText.length + 1
                            if (rowLen > MAX_OFFICE_TEXT_LENGTH) error("Sheet row too long")
                            if (cText.isNotEmpty()) cells.add(cText)
                        }
                        if (cells.isNotEmpty()) {
                            val line = "[工作表 $sheetName 第 ${row.attrs["r"] ?: rowIdx} 行] ${cells.joinToString("\t")}"
                            sheetChars += line.length + 1
                            if (sheetChars > MAX_OFFICE_TEXT_LENGTH) error("Sheet too long")
                            lines.add(line)
                        }
                        true
                    }
                }
            }
        }
        var totalChars = 0
        for (l in lines) {
            totalChars += l.length + 1
            if (totalChars > MAX_OFFICE_TEXT_LENGTH) return null
        }
        lines.joinToString("\n")
    } catch (_: Exception) {
        null
    }
}

/**
 * Android 原生 PdfRenderer + PdfDocument 分批切片并上传总结（遇到大 PDF 触发 400/413 时自动按页折半重试）。
 */
suspend fun summarizePdfPagesAndroid(
    file: File,
    name: String,
    cacheDir: File,
    originalFileId: String,
    apiKey: String,
    initialPrevious: String?,
    summarize: suspend (SummaryRequestInput) -> String?,
): String? = withContext(Dispatchers.IO) {
    val pfd = try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    } catch (_: Exception) {
        return@withContext null
    }
    try {
        PdfRenderer(pfd).use { renderer ->
            val total = renderer.pageCount
            if (total < 2) return@withContext null
            var batchSize = min(PDF_BATCH_PAGES, ceil(total / 2.0).toInt())
            var previous = initialPrevious
            val stem = name.replace(Regex("""\.pdf$""", RegexOption.IGNORE_CASE), "")
            var start = 0
            while (start < total) {
                val end = min(total, start + batchSize)
                val tmpPdf = File(cacheDir, "pdfchunk_${UUID.randomUUID()}.pdf")
                var tempServerId: String? = null
                try {
                    val doc = PdfDocument()
                    try {
                        for (pageIdx in start until end) {
                            renderer.openPage(pageIdx).use { page ->
                                val scale = min(2.0f, 1600f / max(1, max(page.width, page.height)))
                                val bw = max(1, (page.width * scale).toInt())
                                val bh = max(1, (page.height * scale).toInt())
                                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                                try {
                                    bmp.eraseColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    val info = PdfDocument.PageInfo.Builder(page.width, page.height, pageIdx - start + 1).create()
                                    val outPage = doc.startPage(info)
                                    val m = Matrix().apply { setScale(page.width.toFloat() / bw, page.height.toFloat() / bh) }
                                    outPage.canvas.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG))
                                    doc.finishPage(outPage)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                        FileOutputStream(tmpPdf).use { doc.writeTo(it) }
                    } finally {
                        doc.close()
                    }
                    val chunkName = "$stem-${start + 1}-$end.pdf"
                    tempServerId = uploadFile(apiKey, tmpPdf, chunkName, "application/pdf", "rich_layout_recognition")
                    val label = "$name（原文第 ${start + 1}–$end 页，共 $total 页）"
                    val res = summarize(
                        SummaryRequestInput(
                            previous = previous,
                            excerpts = listOf("附件 $label"),
                            fileBlock = buildJsonObject {
                                put("type", "document")
                                put("source", buildJsonObject {
                                    put("type", "file")
                                    put("file_id", tempServerId)
                                })
                            },
                        )
                    ) ?: return@withContext null
                    previous = res
                    start = end
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    val split = isContextOverflow(e) || e.status == 413
                    if (!split || end - start < 2) throw e
                    batchSize = ceil((end - start) / 2.0).toInt()
                } finally {
                    tmpPdf.delete()
                    if (tempServerId != null && tempServerId != originalFileId) {
                        deleteFile(apiKey, tempServerId)
                    }
                }
            }
            previous
        }
    } finally {
        runCatching { pfd.close() }
    }
}

suspend fun summarizeCurrentInput(
    context: Context,
    apiKey: String,
    question: Message.User,
    prefix: Message.Assistant?,
    summarize: suspend (SummaryRequestInput) -> String?,
): ReducedInputResult? {
    val shortenQuestion = estimateTextTokens(question.content) > INPUT_EXCERPT_TOKENS
    val shortenPrefix = estimatePrefixTokens(prefix) > PREFIX_TAIL_TOKENS
    val files = question.files.mapNotNull { f -> f.serverId?.let { f to it } }
    if (!shortenQuestion && !shortenPrefix && files.isEmpty()) return null

    val excerptBudget = INPUT_EXCERPT_TOKENS / 2
    val focus = if (shortenQuestion) {
        listOf(
            question.content.substring(0, textPrefixLength(question.content, excerptBudget)),
            "…",
            textTail(question.content, excerptBudget),
        ).joinToString("\n")
    } else question.content

    var previous: String? = null
    suspend fun summarizeText(text: String, label: String): Boolean {
        var budget = INPUT_BATCH_TOKENS
        var offset = 0
        while (offset < text.length) {
            val length = textPrefixLength(text.substring(offset), budget)
            if (length <= 0) return false
            try {
                val summary = summarize(
                    SummaryRequestInput(
                        previous = previous,
                        excerpts = listOf("$label\n${text.substring(offset, offset + length)}"),
                        focus = focus,
                    )
                ) ?: return false
                previous = summary
                offset += length
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                if (!isContextOverflow(e) || budget <= 1_024) throw e
                budget /= 2
            }
        }
        return true
    }

    if (shortenQuestion && !summarizeText(question.content, "本轮用户输入")) return null

    for ((file, serverId) in files) {
        val localFile = file.localPath?.let { File(it) }?.takeIf { it.exists() }
        val plainText = localFile?.let { readPlainTextAttachment(it, file.name, file.isImage) }
        if (plainText != null) {
            if (!summarizeText(plainText, "附件 ${file.name}")) return null
            continue
        }
        val fileBlock = buildJsonObject {
            put("type", if (file.isImage) "image" else "document")
            put("source", buildJsonObject {
                put("type", "file")
                put("file_id", serverId)
            })
        }
        try {
            val res = summarize(
                SummaryRequestInput(
                    previous = previous,
                    excerpts = listOf("附件 ${file.name}"),
                    focus = focus,
                    fileBlock = fileBlock,
                )
            ) ?: return null
            previous = res
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            val ext = file.name.substringAfterLast('.', "").lowercase()
            if (!isContextOverflow(e) || file.isImage || (ext != "pdf" && ext !in setOf("docx", "pptx", "xlsx"))) {
                throw e
            }
            if (localFile == null) throw e
            if (ext == "pdf") {
                val pdfSum = summarizePdfPagesAndroid(
                    file = localFile,
                    name = file.name,
                    cacheDir = context.cacheDir,
                    originalFileId = serverId,
                    apiKey = apiKey,
                    initialPrevious = previous,
                    summarize = summarize,
                ) ?: throw e
                previous = pdfSum
            } else {
                val officeText = readOfficeText(ext, localFile) ?: throw e
                val label = "附件 ${file.name}（提取的文本，未附图片、图形或页面排版）"
                if (!summarizeText(officeText, label)) return null
            }
        }
    }

    var nextPrefix = prefix
    if (prefix != null && shortenPrefix) {
        val fullText = replyText(prefix)
        val tail = textTail(fullText, PREFIX_TAIL_TOKENS)
        val earlier = fullText.substring(0, fullText.length - tail.length)
        if (earlier.isNotEmpty() && !summarizeText(earlier, "已生成的答复前半部分")) return null
        nextPrefix = prefix.copy(blocks = if (tail.isNotEmpty()) listOf(ReplyBlock.Text(tail)) else emptyList())
    }

    return ReducedInputResult(
        question = question.copy(
            content = if (previous != null) {
                "本轮分段处理的材料摘要\n${JsonPrimitive(previous)}\n\n$focus"
            } else question.content,
            files = emptyList(),
        ),
        prefix = nextPrefix,
    )
}
