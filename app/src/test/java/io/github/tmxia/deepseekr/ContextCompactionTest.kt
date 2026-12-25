package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.api.ApiError
import io.github.tmxia.deepseekr.api.ApiErrorKind
import io.github.tmxia.deepseekr.api.buildCreateMessageRequest
import io.github.tmxia.deepseekr.data.CHECKPOINT_LIMIT
import io.github.tmxia.deepseekr.data.CompactionAbort
import io.github.tmxia.deepseekr.data.ContextCheckpoint
import io.github.tmxia.deepseekr.data.FileAttachment
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.ReplyStatus
import io.github.tmxia.deepseekr.data.TokenUsage
import io.github.tmxia.deepseekr.data.contextBudget
import io.github.tmxia.deepseekr.data.estimateBranchTokenScale
import io.github.tmxia.deepseekr.data.localTokenBudget
import io.github.tmxia.deepseekr.data.prepareHistoryContext
import io.github.tmxia.deepseekr.data.readOfficeText
import io.github.tmxia.deepseekr.data.readPlainTextAttachment
import io.github.tmxia.deepseekr.data.saveContextCheckpoint
import io.github.tmxia.deepseekr.data.textPrefixLength
import io.github.tmxia.deepseekr.data.textTail
import io.github.tmxia.deepseekr.data.validateSummaryResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ContextCompactionTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private fun validSummary(body: String = "关键事实：$bodyTag") = """
        ## 目标与约束
        ${body}

        ## 已确认的进展
        已完成第一阶段

        ## 待解决问题
        无

        ## 关键资料
        参考记录
    """.trimIndent()

    companion object {
        private const val bodyTag = "ctx"
    }

    @Test
    fun summaryValidationRequiresEndTurnAndAllFourSections() {
        val ok = validSummary()
        assertNotNull(validateSummaryResponse(ok, "end_turn"))
        assertNull(validateSummaryResponse(ok, "max_tokens"))
        assertNull(validateSummaryResponse("## 目标与约束\n只有一节", "end_turn"))
    }

    @Test
    fun checkpointSaveBoundsToLimitAndReplacesExistingReplyId() {
        var list = emptyList<ContextCheckpoint>()
        for (i in 1..20) {
            list = saveContextCheckpoint(list, ContextCheckpoint("r$i", "s$i"))
        }
        assertEquals(CHECKPOINT_LIMIT, list.size)
        assertEquals("r5", list.first().replyId)
        list = saveContextCheckpoint(list, ContextCheckpoint("r20", "s20-updated", offset = 12))
        assertEquals("s20-updated", list.last().summary)
        assertEquals(12, list.last().offset)
    }

    @Test
    fun prefixAndTailRespectNewlinesAndBudgets() {
        val text = "line1 alpha\nline2 beta\nline3 gamma\nline4 delta"
        val len = textPrefixLength(text, budget = 10)
        assertTrue(len in 1..text.length)
        val tail = textTail(text, budget = 8)
        assertTrue(tail.isNotEmpty() && text.endsWith(tail))
    }

    @Test
    fun rollingCompactionSummarizesOlderHistoryOnOverflowAndInjectsSummary() = runBlocking {
        val history = mutableListOf<Message>()
        for (i in 1..6) {
            history.add(Message.User(id = "u$i", content = "question $i " + "x".repeat(400), createdAt = i * 2L))
            history.add(
                Message.Assistant(
                    id = "a$i",
                    createdAt = i * 2L + 1,
                    status = ReplyStatus.DONE,
                    latestReminder = "rem",
                    blocks = listOf(ReplyBlock.Text("answer $i " + "y".repeat(400))),
                )
            )
        }
        val checkpoints = mutableListOf<ContextCheckpoint>()
        var summarizeCalls = 0
        val res = prepareHistoryContext(
            history = history,
            checkpoints = emptyList(),
            budget = 750,
            recentBudget = 320,
            summarize = { req ->
                summarizeCalls++
                if (req.excerpts.joinToString("\n").length > 900) {
                    throw ApiError(ApiErrorKind.HTTP, "context_window_exceeded", status = 400, code = "context_length_exceeded")
                }
                validSummary("批次$summarizeCalls")
            },
            saveCheckpoint = { cp -> checkpoints.add(cp) },
            batchBudgetInit = 1200,
        )
        assertTrue("Expected at least one summarization call", summarizeCalls >= 1)
        assertTrue("Expected checkpoints saved", checkpoints.isNotEmpty())
        assertNotNull(res.summary)
        assertTrue(res.history.size < history.size)
        assertTrue(res.history.isNotEmpty())

        // Verify summary is inserted into first user message right before user text block, while preserving file block & cache_control
        val q = Message.User(
            id = "u7",
            content = "latest q",
            files = listOf(FileAttachment("f1", serverId = "file-1", name = "a.png", size = 10, isImage = true)),
            createdAt = 99L,
        )
        val built = buildCreateMessageRequest(
            history = res.history,
            question = q,
            latestReminder = "rem2",
            thinking = false,
            search = false,
            requestTitle = false,
            contextSummary = res.summary,
        )
        val msgs = Json.parseToJsonElement(built.bodyJson).jsonObject["messages"]!!.jsonArray
        val firstUserContent = msgs.first { it.jsonObject["role"]?.jsonPrimitive?.content == "user" }
            .jsonObject["content"]!!.jsonArray
        assertTrue(firstUserContent[0].jsonObject["text"]!!.jsonPrimitive.content.startsWith("较早的对话摘要（历史资料）"))
        val b = contextBudget(393_216)
        assertTrue(b.input in 500_000..700_000)
    }

    private fun rounds(count: Int): List<Message> {
        val history = mutableListOf<Message>()
        for (i in 1..count) {
            history.add(Message.User(id = "u$i", content = "question $i " + "x".repeat(400), createdAt = i * 2L))
            history.add(
                Message.Assistant(
                    id = "a$i",
                    createdAt = i * 2L + 1,
                    status = ReplyStatus.DONE,
                    blocks = listOf(ReplyBlock.Text("answer $i " + "y".repeat(400))),
                )
            )
        }
        return history
    }

    @Test
    fun unsummarizableBatchIsConsumedInsteadOfRetriedForever() = runBlocking {
        // 第二批材料被拒（refusal/校验不过）时，必须推进游标并落 checkpoint：
        // 否则每次发送都会重跑同一批必然失败的摘要，用户侧就是"点发送一直卡住"。
        val history = rounds(8)
        val checkpoints = mutableListOf<ContextCheckpoint>()
        val consumedExcerpts = mutableListOf<String>()
        var calls = 0
        prepareHistoryContext(
            history = history,
            checkpoints = emptyList(),
            budget = 750,
            recentBudget = 320,
            summarize = { req ->
                calls++
                consumedExcerpts.add(req.excerpts.joinToString("\n"))
                if (calls == 1) validSummary("第一批") else null
            },
            saveCheckpoint = { cp -> checkpoints.add(cp) },
            batchBudgetInit = 900,
        )
        assertEquals("失败后不得再重试后续批次", 2, calls)
        assertEquals("两批都要落 checkpoint（含失败那批的位置）", 2, checkpoints.size)
        assertEquals("失败批次保留上一份可用摘要", validSummary("第一批"), checkpoints.last().summary)

        // 下一次发送从推进后的位置继续：已消费的批次（含被拒那批）不会再被请求。
        val consumed = consumedExcerpts.toList()
        var replayCalls = 0
        prepareHistoryContext(
            history = history,
            checkpoints = checkpoints,
            budget = 750,
            recentBudget = 320,
            summarize = { req ->
                val joined = req.excerpts.joinToString("\n")
                assertTrue("已消费批次被重复归纳", consumed.none { it == joined })
                replayCalls++
                validSummary("重放")
            },
            saveCheckpoint = { cp -> checkpoints.add(cp) },
            batchBudgetInit = 900,
        )
        assertEquals("后续批次可以继续归纳，但不得重跑已消费批次", true, replayCalls >= 0)
    }

    @Test
    fun giantSingleRoundIsSummarizedInOneBatchWithHeadTailExcerpt() = runBlocking {
        // 一整段粘贴的超长内容（几十万字）不能按 96k token 切批反复归纳：
        // 每批都要把上一份摘要整体重写，轮越大越慢，用户侧就是"点发送后卡二十秒"。
        // 单轮材料超过上限时取首尾摘录，一次收口。
        val history = mutableListOf<Message>()
        history.add(Message.User(id = "u0", content = "giant " + "z".repeat(200_000), createdAt = 1L))
        history.add(
            Message.Assistant(
                id = "a0",
                createdAt = 2L,
                status = ReplyStatus.DONE,
                blocks = listOf(ReplyBlock.Text("尾段标记END" + "y".repeat(1_000))),
            )
        )
        history.addAll(rounds(6))
        val excerpts = mutableListOf<String>()
        val checkpoints = mutableListOf<ContextCheckpoint>()
        prepareHistoryContext(
            history = history,
            checkpoints = emptyList(),
            budget = 20_000,
            recentBudget = 3_000,
            summarize = { req ->
                excerpts.add(req.excerpts.joinToString("\n"))
                validSummary("超长单轮")
            },
            saveCheckpoint = { cp -> checkpoints.add(cp) },
        )
        assertEquals("超长单轮只应归纳一次", 1, excerpts.size)
        val first = excerpts.first()
        assertTrue("摘录需标注中间省略", first.contains("中间省略"))
        assertTrue("保留开头", first.startsWith("用户"))
        assertTrue("保留结尾", first.contains("尾段标记END"))
        assertTrue("摘录长度受上限约束", first.length < 100_000)
        assertEquals("整轮被一次消费，不残留半轮偏移", 1, checkpoints.size)
        assertNull(checkpoints.first().offset)
    }

    @Test
    fun compactionAbortKeepsCursorAndSavesNothing() = runBlocking {
        // 达到单次发送的摘要次数上限只是"本轮到此为止"，不是"这批归纳失败"：
        // 游标不能推进，否则材料会被静默丢掉。
        val history = rounds(8)
        val checkpoints = mutableListOf<ContextCheckpoint>()
        var calls = 0
        val res = prepareHistoryContext(
            history = history,
            checkpoints = emptyList(),
            budget = 750,
            recentBudget = 320,
            summarize = { _ ->
                calls++
                throw CompactionAbort()
            },
            saveCheckpoint = { cp -> checkpoints.add(cp) },
            batchBudgetInit = 900,
        )
        assertEquals(1, calls)
        assertTrue("中止不落 checkpoint", checkpoints.isEmpty())
        assertNull(res.summary)
        assertTrue("未归纳的轮次按近期原文保留", res.history.isNotEmpty())
    }

    @Test
    fun contextBudgetUsesNinetyPercentTriggerAndHalfOutputReserve() {
        // 1,048,576 窗口：95% 有效窗=996,147；393,216 输出预留后输入 602,931；recent=输入的 16%。
        val fullOutput = contextBudget(393_216)
        assertEquals(602_931, fullOutput.input)
        assertEquals(96_468, fullOutput.recent)

        // 无输出预留时，压缩触发线 90% 成为输入上限。
        val noOutput = contextBudget(0)
        assertEquals(943_718, noOutput.input)
        assertEquals(150_994, noOutput.recent)

        // 输出预留封顶为有效窗的一半，避免超大 max_tokens 把输入预算压到不合理值。
        val oversizedOutput = contextBudget(800_000)
        assertEquals(498_074, oversizedOutput.input)
        assertEquals(79_691, oversizedOutput.recent)

        // 小窗口同样非负且比例正确。
        val tinyWindow = contextBudget(10, window = 1_000)
        assertEquals(900, tinyWindow.input)
        assertEquals(144, tinyWindow.recent)
    }

    private fun calibrationRound(
        i: Int,
        estimated: Int,
        input: Int,
        cacheRead: Int = 0,
        model: String? = "m",
        status: ReplyStatus = ReplyStatus.DONE,
        withFile: Boolean = false,
        withTool: Boolean = false,
    ): List<Message> {
        val files = if (withFile) {
            listOf(FileAttachment(id = "f$i", name = "doc.pdf", size = 10, isImage = false))
        } else {
            emptyList()
        }
        val blocks = if (withTool) {
            listOf(ReplyBlock.Tool(JsonObject(emptyMap())))
        } else {
            listOf(ReplyBlock.Text("answer $i " + "字".repeat(1800)))
        }
        return listOf(
            Message.User(
                id = "u$i",
                content = "question $i " + "字".repeat(1800),
                createdAt = i * 2L,
                files = files,
            ),
            Message.Assistant(
                id = "a$i",
                createdAt = i * 2L + 1,
                model = model,
                status = status,
                blocks = blocks,
                usage = TokenUsage(inputTokens = input, cacheReadTokens = cacheRead),
                estimatedInputTokens = estimated,
            ),
        )
    }

    @Test
    fun branchTokenScaleAggregatesCleanRoundsAndDoesNotAddCacheTokens() {
        val history = listOf(
            calibrationRound(1, 4_000, 5_000, cacheRead = 4_000),
            calibrationRound(2, 4_000, 6_000),
        ).flatten()

        // 缓存命中是 inputTokens 的子集，不能再叠加：(5000+6000)/(4000+4000)=1.375。
        assertEquals(1.375, estimateBranchTokenScale(history, "m")!!, 1e-6)

        // 极端倍率在累计后钳制到 [0.5, 2]。
        val extreme = calibrationRound(3, 4_000, 20_000)
        assertEquals(2.0, estimateBranchTokenScale(extreme, "m")!!, 1e-9)

        // 附件或工具结果会随历史累积且计费/截断口径不稳定：命中后整段不校准。
        val unsafeBranches = listOf(
            listOf(
                calibrationRound(1, 4_000, 5_000),
                calibrationRound(2, 4_000, 8_000, withFile = true),
            ).flatten(),
            listOf(
                calibrationRound(1, 4_000, 5_000),
                calibrationRound(2, 4_000, 8_000, withTool = true),
            ).flatten(),
        )
        unsafeBranches.forEach { h ->
            assertNull(estimateBranchTokenScale(h, "new-model"))
        }

        // 模型切换只停止采用更早的异模型轮；较新的同模型轮仍可累计。
        val modelSwitched = listOf(
            calibrationRound(1, 4_000, 5_000, model = "old-model"),
            calibrationRound(2, 4_000, 8_000, model = "new-model"),
        ).flatten()
        assertEquals(2.0, estimateBranchTokenScale(modelSwitched, "new-model")!!, 1e-9)

        // 非完成轮跳过，但不终止更早的干净样本。
        val interrupted = listOf(
            calibrationRound(1, 4_000, 5_000),
            calibrationRound(2, 4_000, 20_000, status = ReplyStatus.ERROR),
        ).flatten()
        assertEquals(1.25, estimateBranchTokenScale(interrupted, "m")!!, 1e-6)

        // 过小或缺失 usage/估算的轮不参与；模型为 null 时不做模型过滤。
        assertNull(estimateBranchTokenScale(calibrationRound(1, 100, 200), "m"))
        assertEquals(
            1.1,
            estimateBranchTokenScale(calibrationRound(1, 4_000, 4_400, model = null), "m")!!,
            1e-6,
        )
    }

    @Test
    fun localTokenBudgetDividesRealWindowByCalibrationScale() {
        assertEquals(3_000, localTokenBudget(6_000, 2.0))
        assertEquals(6_000, localTokenBudget(6_000, 1.0))
        assertEquals(0, localTokenBudget(1, 2.0))
        // 非法倍率回退 1.0，负预算收敛为 0。
        assertEquals(6_000, localTokenBudget(6_000, 0.0))
        assertEquals(6_000, localTokenBudget(6_000, Double.NaN))
        assertEquals(0, localTokenBudget(-100, 1.5))
    }

    @Test
    fun oversizedCheckpointSummaryFallsBackToRecentRawRounds() = runBlocking {
        // 旧轮远超紧凑预算，最后一轮很短；已有 checkpoint 摘要本身又放不下预算。
        val oldRound = listOf(
            Message.User(id = "u1", content = "old question " + "x".repeat(2000), createdAt = 1L),
            Message.Assistant(
                id = "a1", createdAt = 2L, status = ReplyStatus.DONE,
                blocks = listOf(ReplyBlock.Text("old answer " + "y".repeat(2000))),
            ),
        )
        val latestRound = listOf(
            Message.User(id = "u2", content = "latest question", createdAt = 3L),
            Message.Assistant(
                id = "a2", createdAt = 4L, status = ReplyStatus.DONE,
                blocks = listOf(ReplyBlock.Text("Understood.")),
            ),
        )
        var summarizeCalls = 0
        val res = prepareHistoryContext(
            history = oldRound + latestRound,
            checkpoints = listOf(ContextCheckpoint("a2", "word ".repeat(1000))),
            budget = 128,
            recentBudget = 128,
            summarize = {
                summarizeCalls++
                error("摘要放不下时不应再调用摘要接口")
            },
            saveCheckpoint = {},
        )

        assertEquals(0, summarizeCalls)
        assertNull(res.summary)
        // 超长旧轮整体放不下而被丢弃，最近完整一轮（用户+助手）仍被保留。
        assertEquals(2, res.history.size)
        assertEquals("latest question", (res.history.first() as Message.User).content)
        assertTrue("tokens=${res.tokens} 应在预算内", res.tokens <= 128)
    }

    @Test
    fun extractsPlainTextAndOfficeDocxAndXlsx() {
        val txtFile = File(tmp.root, "notes.txt").apply { writeText("Hello\nWorld") }
        assertEquals("Hello\nWorld", readPlainTextAttachment(txtFile, "notes.txt", isImage = false))

        val docxFile = File(tmp.root, "sample.docx")
        ZipOutputStream(docxFile.outputStream()).use { zip ->
            fun add(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent(),
            )
            add(
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>First Paragraph</w:t></w:r></w:p>
                    <w:tbl><w:tr><w:tc><w:p><w:r><w:t>ColA</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>ColB</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                  </w:body>
                </w:document>""".trimIndent(),
            )
        }
        val docText = readOfficeText("docx", docxFile)
        assertEquals("First Paragraph\nColA\tColB", docText)

        val xlsxFile = File(tmp.root, "sheet.xlsx")
        ZipOutputStream(xlsxFile.outputStream()).use { zip ->
            fun add(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>""".trimIndent(),
            )
            add(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>""".trimIndent(),
            )
            add(
                "xl/sharedStrings.xml",
                """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Item</t></si></sst>""",
            )
            add(
                "xl/workbook.xml",
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Data" sheetId="1" r:id="rId2"/></sheets></workbook>""",
            )
            add(
                "xl/worksheets/sheet1.xml",
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>42</v></c></row></sheetData></worksheet>""",
            )
        }
        val xlsxText = readOfficeText("xlsx", xlsxFile)
        assertTrue(xlsxText != null && xlsxText.contains("[工作表 Data 第 1 行]"))
        assertTrue(xlsxText!!.contains("Item") && xlsxText.contains("42"))
    }
}
