package io.github.lijiahua1024.dsnative.data

import kotlinx.serialization.Serializable

const val NEW_DRAFT_KEY = "__new__"

fun draftStorageKey(sessionId: String?): String = sessionId ?: NEW_DRAFT_KEY

fun draftSessionId(storageKey: String): String? =
    if (storageKey == NEW_DRAFT_KEY) null else storageKey

/** 草稿入存储：null 会话键转占位键，丢掉空文本。纯函数便于单测。 */
fun draftTextsToStorage(texts: Map<String?, String>): Map<String, String> =
    texts.mapKeys { draftStorageKey(it.key) }.filterValues { it.isNotEmpty() }

/** 草稿出存储：占位键还原为 null 会话。纯函数便于单测。 */
fun draftTextsFromStorage(items: Map<String, String>): Map<String?, String> =
    items.mapKeys { draftSessionId(it.key) }

@Serializable
data class SavedDraftAttachments(val items: Map<String, List<DraftAttachment>>)

@Serializable
data class SavedEditTarget(val sessionId: String?, val messageId: String)
