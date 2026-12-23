package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.api.APP_DOWNSAMPLE_PIXELS
import io.github.tmxia.deepseekr.api.ApiError
import io.github.tmxia.deepseekr.api.ApiErrorKind
import io.github.tmxia.deepseekr.api.FALLBACK_NON_THINKING_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.FALLBACK_THINKING_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.FileErrorCode
import io.github.tmxia.deepseekr.api.MANY_IMAGES_MAX_EDGE
import io.github.tmxia.deepseekr.api.MAX_IMAGE_EDGE
import io.github.tmxia.deepseekr.api.MAX_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.ReportedContextTokens
import io.github.tmxia.deepseekr.api.backoffDelayMs
import io.github.tmxia.deepseekr.api.buildCreateMessageRequest
import io.github.tmxia.deepseekr.api.calibratedHistoryBudget
import io.github.tmxia.deepseekr.api.computeDynamicMaxTokens
import io.github.tmxia.deepseekr.api.computeImageTargetSpec
import io.github.tmxia.deepseekr.api.estimateAssistantOutputTokens
import io.github.tmxia.deepseekr.api.extractFileIds
import io.github.tmxia.deepseekr.api.getFileErrorCode
import io.github.tmxia.deepseekr.api.getRejectedFileIdAtPosition
import io.github.tmxia.deepseekr.api.getRejectedImagePosition
import io.github.tmxia.deepseekr.api.isContextOverflow
import io.github.tmxia.deepseekr.api.isInsufficientBalanceError
import io.github.tmxia.deepseekr.api.isRecoverableReplyErrorKind
import io.github.tmxia.deepseekr.api.isStandardJpegOrPng
import io.github.tmxia.deepseekr.api.isTransientRetryableError
import io.github.tmxia.deepseekr.api.isUnauthorizedError
import io.github.tmxia.deepseekr.api.latestReminderText
import io.github.tmxia.deepseekr.api.mergeTokenUsage
import io.github.tmxia.deepseekr.api.parseReportedContextTokens
import io.github.tmxia.deepseekr.api.webpFilename
import io.github.tmxia.deepseekr.data.FileAttachment
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.TokenUsage
import io.github.tmxia.deepseekr.data.atomicWriteText
import io.github.tmxia.deepseekr.data.trimLongToolJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date
import java.util.TimeZone

class ApiProtocolTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun latestReminderUsesAppPlatformAndLanguageSetting() {
        val fixed = Date(1795262400000L) // Asia/Shanghai 2026-11-21 20:00:00 (Saturday)
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val zh = latestReminderText(isZh = true, now = fixed, timeZone = tz)
        val en = latestReminderText(isZh = false, now = fixed, timeZone = tz)

        assertTrue("Expected App & 中文 in $zh", zh.endsWith(",,App,中文"))
        assertTrue("Expected App & English in $en", en.endsWith(",,App,English"))
        assertTrue(zh.startsWith("2026-11-21,"))
        assertEquals("2026-11-21,Saturday,,App,English", en)
    }

    @Test
    fun promptCachingMarksSystemBlockAndLastHistoryAssistantBlock() {
        val hUser1 = Message.User(id = "u1", content = "hi", createdAt = 1L)
        val hAst1 = Message.Assistant(
            id = "a1",
            createdAt = 2L,
            status = ReplyStatus.DONE,
            latestReminder = "rem1",
            blocks = listOf(ReplyBlock.Text("hello")),
        )
        val hUser2 = Message.User(id = "u2", content = "more?", createdAt = 3L)
        val hAst2 = Message.Assistant(
            id = "a2",
            createdAt = 4L,
            status = ReplyStatus.DONE,
            latestReminder = "rem1",
            blocks = listOf(ReplyBlock.Thinking("think"), ReplyBlock.Text("final block")),
        )
        val cur = Message.User(id = "u3", content = "now", createdAt = 5L)

        val built = buildCreateMessageRequest(
            history = listOf(hUser1, hAst1, hUser2, hAst2),
            question = cur,
            latestReminder = "rem2",
            thinking = true,
            search = false,
            requestTitle = false,
        )
        val root = Json.parseToJsonElement(built.bodyJson).jsonObject
        val systemArr = root["system"]!!.jsonArray
        assertEquals(1, systemArr.size)
        val sysBlock = systemArr[0].jsonObject
        assertEquals("text", sysBlock["type"]?.jsonPrimitive?.content)
        assertEquals("ephemeral", sysBlock["cache_control"]?.jsonObject?.get("type")?.jsonPrimitive?.content)

        val msgs = root["messages"]!!.jsonArray
        // rem1, u1, a1, u2, a2, rem2, u3
        val firstAst = msgs[2].jsonObject["content"]!!.jsonArray.last().jsonObject
        assertNull(firstAst["cache_control"])

        val lastHistoryAst = msgs[4].jsonObject["content"]!!.jsonArray.last().jsonObject
        assertEquals("ephemeral", lastHistoryAst["cache_control"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals("final block", lastHistoryAst["text"]?.jsonPrimitive?.content)
    }

    @Test
    fun promptCachingFirstTurnMarksSystemOnly() {
        val cur = Message.User(
            id = "u1",
            content = "describe",
            files = listOf(FileAttachment("f1", serverId = "file-123", name = "a.png", size = 100, isImage = true)),
            createdAt = 1L,
        )
        val built = buildCreateMessageRequest(
            history = emptyList(),
            question = cur,
            latestReminder = "rem",
            thinking = false,
            search = true,
            requestTitle = true,
        )
        assertTrue(built.hasFiles)
        val root = Json.parseToJsonElement(built.bodyJson).jsonObject
        assertEquals(1, root["system"]!!.jsonArray.size)
        assertEquals("ephemeral", root["system"]!!.jsonArray[0].jsonObject["cache_control"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals(2, root["messages"]!!.jsonArray.size) // latest_reminder + user
    }

    @Test
    fun safetyCheckDefaultsToLowAndHonorsHigh() {
        val cur = Message.User(id = "u1", content = "hi", createdAt = 1L)
        fun level(safety: String?): String {
            val built = buildCreateMessageRequest(
                history = emptyList(),
                question = cur,
                latestReminder = "rem",
                thinking = false,
                search = false,
                requestTitle = false,
                safetyLevel = safety ?: "low",
            )
            val root = Json.parseToJsonElement(built.bodyJson).jsonObject
            return root["safety_check"]!!.jsonObject["level"]!!.jsonPrimitive.content
        }
        assertEquals("low", level(null))
        assertEquals("low", level("low"))
        assertEquals("high", level("high"))
    }

    @Test
    fun dynamicMaxTokensShrinksUnderHeavyContextBudget() {
        assertEquals(MAX_OUTPUT_TOKENS, computeDynamicMaxTokens(estimatedInputTokens = 2_000, thinking = true))
        val tight = computeDynamicMaxTokens(estimatedInputTokens = 900_000, thinking = true)
        // 95% 有效窗 996147 减去输入；不再额外扣固定 64K headroom。
        assertEquals(96_147, tight)
        val floored = computeDynamicMaxTokens(estimatedInputTokens = 1_040_000, thinking = false)
        assertEquals(1_024, floored)
    }

    @Test
    fun dynamicMaxTokensClampsToEffectiveWindowAndRequestedCap() {
        // 空输入、请求上限更大时钳到 95% 有效窗。
        assertEquals(
            95_000,
            computeDynamicMaxTokens(
                estimatedInputTokens = 0,
                thinking = true,
                cap = 400_000,
                windowTokens = 100_000,
            ),
        )
        // 输入很小且请求上限更小时，返回请求上限。
        assertEquals(
            4_096,
            computeDynamicMaxTokens(
                estimatedInputTokens = 100,
                thinking = false,
                cap = 4_096,
                windowTokens = 100_000,
            ),
        )
    }

    @Test
    fun imageTargetSpecDownsamplesHugeJpegAndCapsLongEdge() {
        assertTrue(isStandardJpegOrPng(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertFalse(isStandardJpegOrPng("GIF89a".encodeToByteArray()))
        assertEquals("photo.webp", webpFilename("photo.JPG"))

        // > 30MiB RGBA (4000x3000 = 12M px > 7.86M px) -> sample 2 -> 2000x1500
        val largePhoto = computeImageTargetSpec(4000, 3000, standardFormat = true, maxEdge = MAX_IMAGE_EDGE)
        assertEquals(2, largePhoto.sampleFactor)
        assertEquals(2000, largePhoto.width)
        assertEquals(1500, largePhoto.height)
        assertTrue(largePhoto.needsTransform)

        // Super tall panoramic -> cap to 4096 when >= 15 images
        val pano = computeImageTargetSpec(2000, 12000, standardFormat = false, maxEdge = MANY_IMAGES_MAX_EDGE)
        assertEquals(4096, pano.height)
        assertTrue(pano.needsTransform)

        // Small non-standard (webp) without forceConversion keeps original
        val smallWebp = computeImageTargetSpec(800, 600, standardFormat = false, maxEdge = MAX_IMAGE_EDGE, forceConversion = false)
        assertFalse(smallWebp.needsTransform)
        assertEquals(1, APP_DOWNSAMPLE_PIXELS / (30L * 1024L * 1024L / 4L))
    }

    @Test
    fun fileInvalidationAndTransientRetryClassifiersWorkAccurately() {
        val expiredErr = ApiError(
            ApiErrorKind.HTTP,
            "file_ids do not exist or are not created under your account: file-api-abc123",
            status = 400,
        )
        assertEquals(FileErrorCode.FILE_ID_MISSING, getFileErrorCode(expiredErr))
        assertEquals(setOf("file-api-abc123"), extractFileIds(expiredErr.message))

        val badImg = ApiError(
            ApiErrorKind.HTTP,
            "messages.1.content.0: You have uploaded an unsupported image",
            status = 400,
        )
        assertEquals(1 to 0, getRejectedImagePosition(badImg))

        val cur = Message.User(
            id = "u1",
            content = "see image",
            files = listOf(FileAttachment("f1", serverId = "file-img99", name = "x.png", size = 10, isImage = true)),
            createdAt = 1L,
        )
        val built = buildCreateMessageRequest(history = emptyList(), question = cur, latestReminder = "rem", thinking = false, search = false, requestTitle = false)
        // messages: [0]=latest_reminder, [1]=user
        assertEquals("file-img99", getRejectedFileIdAtPosition(built.messages, 1, 0))

        assertTrue(isTransientRetryableError(ApiError(ApiErrorKind.HTTP, "rate limit", status = 429)))
        assertTrue(isTransientRetryableError(ApiError(ApiErrorKind.HTTP, "bad gateway", status = 502)))
        assertTrue(isTransientRetryableError(ApiError(ApiErrorKind.NETWORK, "timeout")))
        assertFalse(isTransientRetryableError(ApiError(ApiErrorKind.HTTP, "bad key", status = 401)))

        assertTrue(isContextOverflow(ApiError(ApiErrorKind.HTTP, "overflow", status = 400, code = "context_length_exceeded")))
        assertEquals(1000L, backoffDelayMs(0))
        assertEquals(2000L, backoffDelayMs(1))
        // Retry-After 优先于指数退避，并封顶 60s；缺失时回退指数。
        assertEquals(5000L, backoffDelayMs(0, retryAfterSec = 5))
        assertEquals(60_000L, backoffDelayMs(0, retryAfterSec = 90))
        assertEquals(1000L, backoffDelayMs(0, retryAfterSec = null))
        // 鉴权 401/403、余额 402 分类；均不可瞬时重试。
        assertTrue(isUnauthorizedError(ApiError(ApiErrorKind.HTTP, "bad key", status = 401)))
        assertTrue(isUnauthorizedError(ApiError(ApiErrorKind.HTTP, "forbidden", status = 403)))
        assertFalse(isUnauthorizedError(ApiError(ApiErrorKind.HTTP, "no money", status = 402)))
        assertTrue(isInsufficientBalanceError(ApiError(ApiErrorKind.HTTP, "no money", status = 402)))
        assertFalse(isTransientRetryableError(ApiError(ApiErrorKind.HTTP, "forbidden", status = 403)))
        assertTrue(FALLBACK_THINKING_OUTPUT_TOKENS > FALLBACK_NON_THINKING_OUTPUT_TOKENS)
    }

    @Test
    fun recoverableReplyErrorClassifierAcceptsTransientNetworkAndRejectsAuth() {
        assertTrue(isRecoverableReplyErrorKind("network", null))
        assertTrue(isRecoverableReplyErrorKind("protocol", null))
        assertTrue(isRecoverableReplyErrorKind("http", 429))
        assertTrue(isRecoverableReplyErrorKind("http", 502))
        assertTrue(isRecoverableReplyErrorKind("http", null))
        assertFalse(isRecoverableReplyErrorKind("http", 401))
        assertFalse(isRecoverableReplyErrorKind("http", 402))
        assertFalse(isRecoverableReplyErrorKind("http", 400))
        assertFalse(isRecoverableReplyErrorKind("unauthorized", 401))
        assertFalse(isRecoverableReplyErrorKind("insufficient_balance", 402))
        assertFalse(isRecoverableReplyErrorKind("stream", null))
    }

    @Test
    fun mergeTokenUsageKeepsInputCacheWhenDeltaOnlyCarriesOutput() {
        // message_start：带 input 与 cache 用量，output 初始为 0（按缺失处理）。
        val start = mergeTokenUsage(null, 1200, null, 800, 100)
        assertEquals(1200, start?.inputTokens)
        assertEquals(800, start?.cacheReadTokens)
        assertEquals(100, start?.cacheCreationTokens)
        assertNull(start?.outputTokens)

        // message_delta：仅带 output 累计值，不应丢掉首帧的 input/cache。
        val delta = mergeTokenUsage(start, null, 350, null, null)
        assertEquals(1200, delta?.inputTokens)
        assertEquals(800, delta?.cacheReadTokens)
        assertEquals(100, delta?.cacheCreationTokens)
        assertEquals(350, delta?.outputTokens)

        // 全空帧保留上一帧；prev 为 null 且全空时返回 null。
        assertEquals(delta, mergeTokenUsage(delta, null, null, null, null))
        assertNull(mergeTokenUsage(null, null, null, null, null))
    }

    @Test
    fun atomicWriteTextReplacesTargetWithoutLeavingTempFiles() {
        val target = File(tmp.root, "session-1.json")
        atomicWriteText(target, """{"v":1}""")
        assertEquals("""{"v":1}""", target.readText())
        atomicWriteText(target, """{"v":2}""")
        assertEquals("""{"v":2}""", target.readText())
        val leftover = tmp.root.listFiles().orEmpty().filter { it.name.contains(".tmp.") }
        assertTrue("Expected no leftover tmp files: $leftover", leftover.isEmpty())
    }

    @Test
    fun parsesContextTokenBreakdownFromBothServerMessageFormats() {
        val modern = "This model's maximum context length is 1048576 tokens. " +
            "However, you requested 1123783 tokens (1036243 in the messages, 87540 in the completion)."
        assertEquals(
            ReportedContextTokens(1_123_783, 1_036_243, 87_540),
            parseReportedContextTokens(modern),
        )

        val legacy = "maximum context length is 1048576 tokens. " +
            "you requested 1285230 (892014 messages + 393216 completion)"
        assertEquals(
            ReportedContextTokens(1_285_230, 892_014, 393_216),
            parseReportedContextTokens(legacy),
        )

        assertNull(parseReportedContextTokens("maximum context length is 1048576 tokens"))
        assertNull(parseReportedContextTokens(null))
        assertNull(parseReportedContextTokens(""))
    }

    @Test
    fun calibratedHistoryBudgetConvertsServerCapacityByLocalRatio() {
        // 服务端权威 messages=1,000,000，同次本地估算=250,000（比值 4）；
        // 当前输出预留下服务端可容纳输入 600,000，换算本地为 150,000；扣除当前提问/前缀 20,000。
        assertEquals(
            130_000,
            calibratedHistoryBudget(
                reportedMessagesTokens = 1_000_000,
                localInputTokens = 250_000,
                safeInputTokens = 600_000,
                fixedQuestionPrefixTokens = 20_000,
                fallbackHistoryBudget = 999,
            ),
        )

        // 固定提问/前缀已超过安全容量时历史预算收敛到 0，而不是负数。
        assertEquals(
            0,
            calibratedHistoryBudget(
                reportedMessagesTokens = 1_000_000,
                localInputTokens = 250_000,
                safeInputTokens = 40_000,
                fixedQuestionPrefixTokens = 20_000,
                fallbackHistoryBudget = 999,
            ),
        )

        // 缺少权威计数或本地基准时，不臆造系数，回退调用方的减半/清零策略。
        assertEquals(777, calibratedHistoryBudget(0, 250_000, 600_000, 20_000, 777))
        assertEquals(777, calibratedHistoryBudget(1_000_000, 0, 600_000, 20_000, 777))
        assertEquals(777, calibratedHistoryBudget(1_000_000, 250_000, 0, 20_000, 777))
    }

    @Test
    fun assistantToolEstimateMatchesTruncatedPayloadAndKeepsReferences() {
        val payload = buildJsonObject {
            put("type", "bash_tool_result")
            put("tool_use_id", "toolu_123")
            put("url", "https://example.com/very/long/path")
            put("content", "x".repeat(100_000))
        }

        // 截断函数保留短的引用字段，并在长正文里标注原始长度与可重取提示。
        val trimmed = trimLongToolJson(payload).toString()
        assertTrue(trimmed.contains("https://example.com/very/long/path"))
        assertTrue(trimmed.contains("toolu_123"))
        assertTrue(trimmed.contains("较早工具结果已截断"))

        val reply = Message.Assistant(
            id = "a1",
            createdAt = 1L,
            status = ReplyStatus.DONE,
            blocks = listOf(ReplyBlock.Tool(payload)),
        )
        // 100k 个 ASCII 字符完整约 33k token；逐字段截断到 1500 字符后应只剩结构与摘要标记。
        val tokens = estimateAssistantOutputTokens(reply)
        assertTrue("tokens=$tokens 应远小于完整工具结果", tokens < 2_000)
    }
}
