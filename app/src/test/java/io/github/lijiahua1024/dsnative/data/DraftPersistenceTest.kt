package io.github.lijiahua1024.dsnative.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 草稿持久化口径：null 会话键落地为占位键、回填还原；空文本不落盘；
 * 附件元数据经 JSON 往返字段不丢。
 */
class DraftPersistenceTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `null 会话键与占位键互转`() {
        assertEquals(NEW_DRAFT_KEY, draftStorageKey(null))
        assertEquals("sess-123", draftStorageKey("sess-123"))
        assertEquals(null, draftSessionId(NEW_DRAFT_KEY))
        assertEquals("sess-123", draftSessionId("sess-123"))
    }

    @Test
    fun `入存储过滤空文本，出存储还原 null 键`() {
        val input: Map<String?, String> = mapOf(
            null to "新会话草稿",
            "sess-1" to "",
            "sess-2" to "已有会话草稿",
        )
        val stored = draftTextsToStorage(input)
        assertEquals(mapOf(NEW_DRAFT_KEY to "新会话草稿", "sess-2" to "已有会话草稿"), stored)

        val restored = draftTextsFromStorage(stored)
        assertEquals("新会话草稿", restored[null])
        assertEquals("已有会话草稿", restored["sess-2"])
        assertEquals(null, restored["sess-1"])
    }

    @Test
    fun `附件元数据 JSON 往返字段不丢`() {
        val att = DraftAttachment(
            id = "att-1",
            name = "截图.png",
            mimeType = "image/png",
            isImage = true,
            localPath = "/data/attaches/att-1.png",
            recentPhotoId = "photo-9",
        )
        val saved = SavedDraftAttachments(mapOf(NEW_DRAFT_KEY to listOf(att)))
        val encoded = json.encodeToString(SavedDraftAttachments.serializer(), saved)
        val decoded = json.decodeFromString(SavedDraftAttachments.serializer(), encoded)
        val back = decoded.items[NEW_DRAFT_KEY]!!.first()
        assertEquals(att, back)
    }

    @Test
    fun `编辑目标 JSON 往返保留会话与消息 id`() {
        val saved = SavedEditTarget("sess-1", "msg-9")
        val encoded = json.encodeToString(SavedEditTarget.serializer(), saved)
        val decoded = json.decodeFromString(SavedEditTarget.serializer(), encoded)
        assertEquals("sess-1", decoded.sessionId)
        assertEquals("msg-9", decoded.messageId)
    }
}
