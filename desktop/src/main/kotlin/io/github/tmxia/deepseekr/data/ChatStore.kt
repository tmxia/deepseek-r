package io.github.tmxia.deepseekr.data

import androidx.compose.runtime.Stable
import io.github.tmxia.deepseekr.shared.platform.KVStore
import io.github.tmxia.deepseekr.shared.platform.Platform
import io.github.tmxia.deepseekr.api.ApiError
import io.github.tmxia.deepseekr.api.ApiErrorKind
import io.github.tmxia.deepseekr.api.BuiltMessageRequest
import io.github.tmxia.deepseekr.api.FALLBACK_NON_THINKING_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.FALLBACK_THINKING_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.FILE_RETRY_LIMIT
import io.github.tmxia.deepseekr.api.IMAGE_REPAIR_RETRY_LIMIT
import io.github.tmxia.deepseekr.api.MANY_IMAGES_COUNT
import io.github.tmxia.deepseekr.api.MANY_IMAGES_MAX_EDGE
import io.github.tmxia.deepseekr.api.MAX_IMAGE_EDGE
import io.github.tmxia.deepseekr.api.MAX_OUTPUT_TOKENS
import io.github.tmxia.deepseekr.api.MODEL_WINDOW_TOKENS
import io.github.tmxia.deepseekr.api.isKnownRoleId
import io.github.tmxia.deepseekr.api.systemPromptFor
import io.github.tmxia.deepseekr.api.StreamSession
import io.github.tmxia.deepseekr.api.TRANSIENT_RETRY_LIMIT
import io.github.tmxia.deepseekr.api.backoffDelayMs
import io.github.tmxia.deepseekr.api.buildCreateMessageRequest
import io.github.tmxia.deepseekr.api.calibratedHistoryBudget
import io.github.tmxia.deepseekr.api.estimatePrefixTokens
import io.github.tmxia.deepseekr.api.estimateUserTokens
import io.github.tmxia.deepseekr.api.extractFileIds
import io.github.tmxia.deepseekr.api.getFileErrorCode
import io.github.tmxia.deepseekr.api.getRejectedFileIdAtPosition
import io.github.tmxia.deepseekr.api.getRejectedImagePosition
import io.github.tmxia.deepseekr.api.isContextOverflow
import io.github.tmxia.deepseekr.api.isExtendedInputTooLong
import io.github.tmxia.deepseekr.api.isInsufficientBalanceError
import io.github.tmxia.deepseekr.api.isRecoverableReplyErrorKind
import io.github.tmxia.deepseekr.api.isTransientRetryableError
import io.github.tmxia.deepseekr.api.isUnauthorizedError
import io.github.tmxia.deepseekr.api.isUploadParseFailed
import io.github.tmxia.deepseekr.api.latestReminderText
import io.github.tmxia.deepseekr.api.mergeTokenUsage
import io.github.tmxia.deepseekr.api.modelSupportsVision
import io.github.tmxia.deepseekr.api.openScenarioStream
import io.github.tmxia.deepseekr.api.parseReportedContextTokens
import io.github.tmxia.deepseekr.api.prepareImageForUpload
import io.github.tmxia.deepseekr.api.StreamScenario
import io.github.tmxia.deepseekr.api.uploadFile
import io.github.tmxia.deepseekr.theme.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap


private const val STREAM_FLUSH_INTERVAL_MS = 100L

// 流式生成期间把渐进快照落盘的节流周期：期间被杀/崩溃不至于丢掉已生成正文。
// 取值远大于 UI 刷新节奏，避免逐帧全量序列化写盘。
private const val STREAM_PERSIST_INTERVAL_MS = 2000L

// 索引是可重建的侧栏缓存；流式写盘只更新内存项，停止更新后短防抖合并落盘。
private const val SESSION_INDEX_SAVE_DEBOUNCE_MS = 500L

/** 已落定的终态回复；不再被流式途中的旧快照回退。 */
private val TERMINAL_REPLY_STATUS = setOf(ReplyStatus.DONE, ReplyStatus.STOPPED, ReplyStatus.ERROR)

/** 仍在等待/流式中的活跃态；旧快照不得覆盖已落定的终态。 */
private val ACTIVE_REPLY_STATUS = setOf(ReplyStatus.PENDING, ReplyStatus.STREAMING)

/**
 * 终态回复不被流式途中的旧快照回退：若库内已是终态（DONE/STOPPED/ERROR），
 * 新快照仍是活跃态（PENDING/STREAMING），说明是在途异步写回的旧帧，整条保留旧终态，
 * 避免终态被覆盖回 STREAMING/PENDING 而永久卡在「正在思考/等待」。
 */
internal fun mergeReplyKeepTerminal(
    prev: Message.Assistant,
    next: Message.Assistant,
): Message.Assistant {
    if (prev.status in TERMINAL_REPLY_STATUS && next.status in ACTIVE_REPLY_STATUS) return prev
    return next.copy(parentId = prev.parentId, selectedChildId = prev.selectedChildId)
}

/** 流式期是否到达一次节流落盘：有已生成内容且距上次落盘超过周期才落，空回复不重复写盘。 */

/**
 * 只有磁盘写入实例仍是当前缓存实例时才能清脏标记。写入期间发生更新或删除时，
 * 旧快照对应的 dirty 必须保留，由保存循环继续写最新内容或停止重试。
 */
internal fun shouldClearPersistedDirty(current: Session?, written: Session?): Boolean =
    current === written

private const val KEY_DRAFT_TEXTS = "draft-texts"
private const val KEY_DRAFT_ATTACHMENTS = "draft-attachments"
private const val KEY_EDIT_TARGET = "edit-target"






private fun sortSessions(sessions: List<SessionSummary>) = sessions.sortedByDescending { it.updatedAt }



internal fun atomicWriteText(target: File, content: String) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
    try {
        FileOutputStream(tmp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
            try {
                out.fd.sync()
            } catch (_: Exception) {
                
            }
        }
        if (!tmp.renameTo(target)) {
            if (target.exists() && target.delete() && tmp.renameTo(target)) {
                return
            }
            throw IOException("Failed to move ${tmp.name} to ${target.name}")
        }
    } catch (t: Throwable) {
        tmp.delete()
        throw t
    }
}







/** 收集 [rootId] 及其全部后代消息 id（沿 parentId 向下遍历），用于编辑重提时彻底裁掉旧子树。 */




/**
 * 组内排序：未纳入自定义顺序的会话（新会话）按更新时间倒序排在前；
 * 已纳入的按自定义顺序排在后。
 */

/**
 * 拖拽后重建全局自定义顺序：保留其他组会话在 order 中的相对位置，
 * 本组按拖拽后的新 id 序列写入。
 */


private fun createId(): String = UUID.randomUUID().toString()

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

@Stable
class ChatStore(
    val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val chatDir = File(Platform.paths.filesDir, "chat").apply { mkdirs() }
    private val indexFile = File(chatDir, SESSION_INDEX_FILE_NAME)
    private val attachesDir = File(Platform.paths.filesDir, "attaches").apply { mkdirs() }
    private val legacyCacheAttachesDir = File(Platform.paths.cacheDir, "attaches")
    private val draftKv: KVStore = Platform.kvStore("drafts")
    private val mutex = Mutex()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    private val _sessions = MutableStateFlow<List<SessionSummary>>(emptyList())
    val sessions: StateFlow<List<SessionSummary>> = _sessions

    private val _sessionCache = MutableStateFlow<Map<String, Session>>(emptyMap())
    val sessionCache: StateFlow<Map<String, Session>> = _sessionCache

    // 自上次落盘以来内存相对磁盘有变更的会话 id。onStop 兜底只同步写这些会话，
    // 未变更的大会话跳过重复序列化 + fsync——浏览历史时 onStop 全量重写全部会话
    // （本例 38 万字符 / 58 条）是后台段主线程连续掉帧与回前台迟滞跳闪的主因。
    private val dirtyIds: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val saveJobs = ConcurrentHashMap<String, Job>()

    private val indexEntries = ConcurrentHashMap<String, SessionIndexEntry>()
    private val indexWriteLock = Any()
    @Volatile private var indexSaveJob: Job? = null

    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId

    // 只暴露当前激活会话：其他会话在后台落盘/更新产生的新 Map 引用不再波及聊天视图重组；
    // 按引用去重，会话内容未变（同一 Session 实例）时不发射。
    val activeSession: StateFlow<Session?> = combine(_sessionCache, _activeId) { cache, id ->
        id?.let { cache[it] }
    }.distinctUntilChanged { a, b -> a === b }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val _newChatRequests = MutableStateFlow(0)
    val newChatRequests: StateFlow<Int> = _newChatRequests

    private val _focusComposerRequests = MutableStateFlow(0)
    val focusComposerRequests: StateFlow<Int> = _focusComposerRequests

    private val _clearComposerRequests = MutableStateFlow(0)
    val clearComposerRequests: StateFlow<Int> = _clearComposerRequests

    // 输入框当前是否持焦（由 ChatInput 焦点回调写回）；列表区据此叠加“点空白收键盘”层。
    private val _composerFocused = MutableStateFlow(false)
    val composerFocused: StateFlow<Boolean> = _composerFocused

    // 最近一次由用户主动发起（发送提问 / 重新生成 / 编辑重发）产生的回复消息 id；
    // 会话视图据此区分“主动发起新一轮”与“进入/切换历史会话”，决定定位到提问处还是回到底部。
    private val _outgoingReplyId = MutableStateFlow<String?>(null)
    val outgoingReplyId: StateFlow<String?> = _outgoingReplyId

    
    private val _streaming = MutableStateFlow<Set<String>>(emptySet())
    val streaming: StateFlow<Set<String>> = _streaming

    
    private val _importingHistory = MutableStateFlow(false)
    val importingHistory: StateFlow<Boolean> = _importingHistory

    
    private val _drafts = MutableStateFlow<Map<String?, String>>(emptyMap())
    val drafts: StateFlow<Map<String?, String>> = _drafts

    
    private val _draftAttachments =
        MutableStateFlow<Map<String?, List<DraftAttachment>>>(emptyMap())
    val draftAttachments: StateFlow<Map<String?, List<DraftAttachment>>> = _draftAttachments

    private val streamJobs = mutableMapOf<String, Job>()
    // 空闲期上下文压缩：回答落定后在后台把超预算的旧轮次归纳成 checkpoint，
    // 下次发送直接复用，不再让用户在"点发送后"等摘要。
    private val compactJobs = ConcurrentHashMap<String, Job>()
    private val activeStreams = mutableMapOf<String, StreamSession>()
    private val titleSessions = mutableSetOf<String>()

    // 启动扫描期间被用户删除的会话：即使全量解码结果稍后才提交，也不能重新进入缓存。
    private val startupRemovedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val startupLoads = ConcurrentHashMap<String, Deferred<StartupDecoded?>>()
    private val startupJob: Job = scope.launch { load() }

    private data class StartupDecoded(
        val original: Session,
        val recovered: Session,
    )

    private suspend fun load() = withContext(Dispatchers.IO) {
        // 索引摘要读取不依赖正文解码；先让侧栏可用，随后并行解码磁盘文件。
        val initialSummaries = readSessionIndexSummaries()
        if (initialSummaries.isNotEmpty()) {
            _sessions.value = sortSessions(initialSummaries)
        }
        val files = chatDir.listFiles { f ->
            f.extension == "json" &&
                f.name != "index.json" &&
                f.name != SESSION_INDEX_FILE_NAME
        } ?: emptyArray()
        val decodedResults = files.map { startupLoadFuture(it) }.mapNotNull { it.await() }

        mutex.withLock {
            val current = _sessionCache.value
            val nextCache = mergeStartupSessions(
                current = current,
                decoded = decodedResults.associate { it.recovered.id to it.recovered },
                removedIds = startupRemovedIds,
            )
            val addedSummaries = decodedResults.mapNotNull { decoded ->
                val id = decoded.recovered.id
                if (id in current || id in startupRemovedIds) null
                else decoded.recovered.toSummary()
            }
            _sessionCache.value = nextCache
            if (addedSummaries.isNotEmpty()) {
                val existingIds = _sessions.value.mapTo(HashSet()) { it.id }
                _sessions.value = sortSessions(
                    _sessions.value + addedSummaries.filter {
                        it.id !in existingIds && it.id !in startupRemovedIds
                    }
                )
            }
            val validIds = nextCache.keys
            val pinned = settings.pinnedSessions.value.filter { it in validIds }
            if (pinned != settings.pinnedSessions.value) settings.setPinnedSessions(pinned)
            // 仅对父子链修复或中断状态降级等实际变化的会话回写并标记脏集合；
            // 正常会话磁盘内容已是最新，不再每次启动全量编码+fsync。
            decodedResults.forEach { decoded ->
                val id = decoded.recovered.id
                if (id !in current && id !in startupRemovedIds &&
                    startupSessionNeedsPersist(decoded.original, decoded.recovered)
                ) {
                    dirtyIds.add(id)
                    persist(id)
                }
            }
            restoreDrafts()
            rebuildSessionIndex(nextCache)
            startupRemovedIds.clear()
            _ready.value = true
        }
    }

    private fun decodeStartupFile(file: File): StartupDecoded? {
        val original = decodeSessionFile(file) ?: return null
        return StartupDecoded(
            original = original,
            recovered = recoverInterruptedReplies(original.normalized()),
        )
    }

    private fun startupLoadFuture(file: File): Deferred<StartupDecoded?> =
        startupLoads.getOrPut(file.nameWithoutExtension) {
            scope.async(Dispatchers.IO) { decodeStartupFile(file) }
        }

    private suspend fun commitStartupDecoded(id: String, decoded: StartupDecoded) {
        mutex.withLock {
            if (id in startupRemovedIds || _sessionCache.value.containsKey(id)) return
            _sessionCache.value = _sessionCache.value + (id to decoded.recovered)
            val summaries = _sessions.value
            if (summaries.none { it.id == id }) {
                _sessions.value = sortSessions(summaries + decoded.recovered.toSummary())
            }
            if (startupSessionNeedsPersist(decoded.original, decoded.recovered)) {
                dirtyIds.add(id)
                persist(id)
            }
        }
    }

    /**
     * 启动全量解码未结束时，按会话等待目标文件；已完成或已删除则立即返回。
     * 新会话没有对应磁盘文件，仍由全局 ready 门控统一串行化创建与草稿恢复。
     */
    suspend fun awaitSessionLoaded(id: String): Session? {
        _sessionCache.value[id]?.let { return it }
        if (_ready.value) return null
        val fileExists = withContext(Dispatchers.IO) {
            File(chatDir, "$id.json").exists()
        }
        val decoded = if (fileExists) {
            startupLoads.getOrPut(id) {
                scope.async(Dispatchers.IO) {
                    decodeStartupFile(File(chatDir, "$id.json"))
                }
            }.await()
        } else {
            null
        }
        if (decoded != null) commitStartupDecoded(id, decoded)
        return _sessionCache.value[id]
    }

    suspend fun awaitStartupReady() = startupJob.join()

    private fun Session.toSummary() = SessionSummary(id, title, createdAt, updatedAt)

    private val writeLocks = ConcurrentHashMap<String, Any>()

    private fun writeLockFor(sessionId: String): Any =
        writeLocks.getOrPut(sessionId) { Any() }

    private fun writeSessionSync(session: Session): Session? {
        val target = File(chatDir, "${session.id}.json")
        val latest = synchronized(writeLockFor(session.id)) {
            // 缓存删除与文件删除都走同一把锁；锁内重新读取，避免删除后又被旧快照重建。
            val current = _sessionCache.value[session.id] ?: return null
            atomicWriteText(target, json.encodeToString(current))
            current
        }
        indexEntries[session.id] = latest.toIndexEntry(target.length(), target.lastModified())
        scheduleIndexSave()
        return latest
    }

    private fun deleteSessionFileBlocking(sessionId: String) {
        val target = File(chatDir, "$sessionId.json")
        synchronized(writeLockFor(sessionId)) {
            target.delete()
        }
    }

    private fun deleteAllSessionFilesBlocking() {
        chatDir.listFiles()?.forEach { file ->
            synchronized(writeLockFor(file.nameWithoutExtension)) {
                file.delete()
            }
        }
    }

    private fun scheduleIndexSave() {
        indexSaveJob?.cancel()
        indexSaveJob = scope.launch(Dispatchers.IO) {
            delay(SESSION_INDEX_SAVE_DEBOUNCE_MS)
            writeIndexBlocking()
        }
    }

    /** 退出/导入/删除等关键节点同步落盘；索引只是缓存，失败不影响会话正文。 */
    private fun writeIndexBlocking() {
        try {
            val entries = indexEntries.values.sortedByDescending { it.updatedAt }
            val index = SessionIndex(
                generatedAt = System.currentTimeMillis(),
                sessions = entries,
            )
            synchronized(indexWriteLock) {
                atomicWriteText(indexFile, encodeSessionIndex(index))
            }
        } catch (_: Throwable) {
        }
    }

    private fun rebuildSessionIndex(sessions: Map<String, Session>) {
        val fileMeta = chatDir.listFiles()
            ?.filter { it.name != SESSION_INDEX_FILE_NAME }
            ?.associate { it.nameWithoutExtension to (it.length() to it.lastModified()) }
            ?: emptyMap()
        indexEntries.clear()
        sessions.forEach { (id, session) ->
            val (bytes, modifiedAt) = fileMeta[id] ?: (0L to 0L)
            indexEntries[id] = session.toIndexEntry(bytes, modifiedAt)
        }
        writeIndexBlocking()
    }

    private fun readSessionIndexSummaries(): List<SessionSummary> {
        return try {
            val existingIds = chatDir.listFiles { f ->
                f.extension == "json" &&
                    f.name != "index.json" &&
                    f.name != SESSION_INDEX_FILE_NAME
            }?.mapTo(HashSet()) { it.nameWithoutExtension } ?: emptySet()
            val raw = indexFile.takeIf { it.exists() }?.readText()
            parseSessionIndex(raw)
                ?.let { pruneSessionIndexEntries(it.sessions, existingIds) }
                ?.map { it.toSummary() }
                .orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun persist(sessionId: String) {
        if (!_sessionCache.value.containsKey(sessionId)) return
        dirtyIds.add(sessionId)
        scheduleSave(sessionId)
    }

    private fun scheduleSave(sessionId: String) {
        if (!_sessionCache.value.containsKey(sessionId)) return
        saveJobs.compute(sessionId) { _, existing ->
            if (existing?.isActive == true) {
                existing
            } else {
                scope.launch(Dispatchers.IO) { saveSessionLoop(sessionId) }
            }
        }
    }

    private suspend fun saveSessionLoop(sessionId: String) {
        val currentJob = requireNotNull(currentCoroutineContext()[Job])
        var writeFailed = false
        try {
            while (true) {
                if (!_sessionCache.value.containsKey(sessionId)) return
                try {
                    val written = writeSessionSync(_sessionCache.value[sessionId] ?: return) ?: return
                    // 写入期间若又有更新，cache 实例会变化且 dirty 仍在；
                    // 不能把新更新的脏标记提前清掉。
                    if (shouldClearPersistedDirty(_sessionCache.value[sessionId], written)) {
                        dirtyIds.remove(sessionId)
                    }
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    writeFailed = true
                    return
                }
                if (dirtyIds.contains(sessionId)) continue
                return
            }
        } finally {
            // 正常退出时，覆盖“最后一次脏标记检查后、Job 移除前”到达的更新；
            // 写盘失败或协程取消不自动忙重试，等待下一次变更或退出兜底。
            if (!writeFailed &&
                currentJob.isActive &&
                saveJobs.remove(sessionId, currentJob) &&
                dirtyIds.contains(sessionId) &&
                _sessionCache.value.containsKey(sessionId)
            ) {
                scheduleSave(sessionId)
            }
        }
    }

    private suspend fun cancelSaveJob(sessionId: String) {
        saveJobs.remove(sessionId)?.cancelAndJoin()
    }

    private suspend fun cancelAllSaveJobs() {
        val jobs = saveJobs.values.toList()
        saveJobs.clear()
        jobs.forEach { it.cancel() }
        jobs.forEach { runCatching { it.join() } }
    }

    /**
     * 生命周期退出时同步兜底：把内存里所有会话快照落盘，不依赖异步协程。
     * onStop/onDestroy 后进程可能立即被杀，异步写盘来不及完成，这里同步写一遍，
     * 避免结束态或流式渐进内容丢失。范围仅限 dirtyIds 内有变更的会话；逐条加写锁，
     * 单条失败不影响其余会话。
     */
    fun persistAllBlocking() {
        val cache = try { _sessionCache.value } catch (_: Throwable) {
            persistDraftsBlocking()
            return
        }
        // 只同步写自上次落盘以来有变更的会话；未变更的大会话磁盘已是最新，跳过重复
        // 序列化 + fsync。脏但异步未落完的会话仍在此兜底同步写，进程被杀不丢数据。
        val dirty = dirtyIds.toList()
        dirty.forEach { id ->
            val session = cache[id] ?: return@forEach
            try {
                val written = writeSessionSync(session) ?: return@forEach
                if (shouldClearPersistedDirty(_sessionCache.value[id], written)) dirtyIds.remove(id)
            } catch (_: Throwable) {}
        }
        indexSaveJob?.cancel()
        writeIndexBlocking()
        persistDraftsBlocking()
    }

    /**
     * 草稿文本与附件元数据落盘：整体覆盖写 MMKV，发送/删会话清掉的旧草稿随之移除。
     * 附件本体仍保留在 attaches 目录，这里只存引用元数据。序列化失败不影响会话落盘。
     */
    private fun persistDraftsBlocking() {
        try {
            // draftKv.clear() 会连带清掉编辑目标；先取出，重写草稿后回填，避免切后台落盘丢失。
            val savedEdit = draftKv.getString(KEY_EDIT_TARGET, null)
            val texts = draftTextsToStorage(_drafts.value)
            val atts = _draftAttachments.value
                .mapKeys { draftStorageKey(it.key) }
                .filterValues { it.isNotEmpty() }
            draftKv.clear()
            if (texts.isNotEmpty()) {
                draftKv.putString(KEY_DRAFT_TEXTS, json.encodeToString(texts))
            } else {
                draftKv.remove(KEY_DRAFT_TEXTS)
            }
            if (atts.isNotEmpty()) {
                draftKv.putString(KEY_DRAFT_ATTACHMENTS, json.encodeToString(SavedDraftAttachments(atts)))
            } else {
                draftKv.remove(KEY_DRAFT_ATTACHMENTS)
            }
            if (!savedEdit.isNullOrEmpty()) draftKv.putString(KEY_EDIT_TARGET, savedEdit)
        } catch (_: Throwable) {}
    }

    /** 启动时从 MMKV 回填草稿；解析容错为空，不阻塞会话加载。 */
    private fun restoreDrafts() {
        try {
            val rawTexts = draftKv.getString(KEY_DRAFT_TEXTS, null)
            if (!rawTexts.isNullOrEmpty()) {
                val stored = json.decodeFromString<Map<String, String>>(rawTexts)
                val restored = retainSessionScopedEntries(
                    draftTextsFromStorage(stored),
                    _sessionCache.value.keys,
                )
                _drafts.value = restored
                if (stored.size != restored.size) {
                    val normalized = draftTextsToStorage(restored)
                    if (normalized.isEmpty()) {
                        draftKv.remove(KEY_DRAFT_TEXTS)
                    } else {
                        draftKv.putString(KEY_DRAFT_TEXTS, json.encodeToString(normalized))
                    }
                }
            }
        } catch (_: Throwable) {}

        try {
            val rawAtts = draftKv.getString(KEY_DRAFT_ATTACHMENTS, null)
            if (!rawAtts.isNullOrEmpty()) {
                val saved = json.decodeFromString<SavedDraftAttachments>(rawAtts)
                val restored = retainSessionScopedEntries(
                    saved.items.mapKeys { draftSessionId(it.key) },
                    _sessionCache.value.keys,
                )
                _draftAttachments.value = restored
                if (saved.items.size != restored.size) {
                    val normalized = restored
                        .mapKeys { draftStorageKey(it.key) }
                        .filterValues { it.isNotEmpty() }
                    if (normalized.isEmpty()) {
                        draftKv.remove(KEY_DRAFT_ATTACHMENTS)
                    } else {
                        draftKv.putString(
                            KEY_DRAFT_ATTACHMENTS,
                            json.encodeToString(SavedDraftAttachments(normalized)),
                        )
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private suspend fun updateSession(id: String, update: (Session) -> Session) {
        awaitSessionLoaded(id)
        mutex.withLock {
            val previous = _sessionCache.value[id] ?: return@withLock
            val session = update(previous)
            if (session === previous) return@withLock
            _sessionCache.value = _sessionCache.value + (id to session)
            dirtyIds.add(id)
            if (session.title != previous.title || session.updatedAt != previous.updatedAt) {
                _sessions.value = sortSessions(
                    _sessions.value.map { if (it.id == id) session.toSummary() else it }
                )
            }
        }
    }

    suspend fun getSession(id: String): Session? {
        awaitSessionLoaded(id)
        return _sessionCache.value[id]
    }

    fun sessionSnapshot(id: String): Session? = _sessionCache.value[id]

    fun isStreamingSnapshot(id: String?): Boolean = id != null && _streaming.value.contains(id)

    suspend fun searchSessionSnippets(query: String): Map<String, String> {
        awaitStartupReady()
        val q = query.trim()
        val snapshot = _sessionCache.value.values.toList()
        if (q.isEmpty()) return snapshot.associate { it.id to "" }
        return withContext(Dispatchers.Default) {
            buildMap {
                for (session in snapshot) {
                    ensureActive()
                    findSessionMatchSnippet(session, q)?.let { put(session.id, it) }
                }
            }
        }
    }

    suspend fun searchSessionIds(query: String): Set<String> = searchSessionSnippets(query).keys

    fun newChat() {
        ReadAloud.stop()
        clearEditTarget()
        _activeId.value = null
        _newChatRequests.value += 1
    }

    fun tryStartNewChat(): Boolean {
        if (_activeId.value == null) return false
        newChat()
        return true
    }

    fun requestFocusComposer() {
        _focusComposerRequests.value += 1
    }

    fun requestClearComposer() {
        _clearComposerRequests.value += 1
    }

    fun setComposerFocused(focused: Boolean) {
        if (_composerFocused.value != focused) _composerFocused.value = focused
    }

    private val priorityLoadJobs = ConcurrentHashMap<String, Job>()

    fun selectSession(id: String) {
        ReadAloud.stop()
        clearEditTarget()
        _activeId.value = id
        if (_sessionCache.value[id] == null) ensurePrioritySession(id)
        val s = _sessionCache.value[id]
        val detail = s?.let { sess ->
            val parts = sess.messages.map { m ->
                when (m) {
                    is Message.User -> "u(files=${m.files.size})"
                    is Message.Assistant -> {
                        val blk = m.blocks.joinToString("|") { b ->
                            when (b) {
                                is ReplyBlock.Thinking -> "think"
                                is ReplyBlock.Text -> "text(cite=${b.citations.size},len=${b.text.length})"
                                is ReplyBlock.Tool -> "tool"
                            }
                        }
                        "a(status=${m.status},blocks=[${blk}],err=${m.error != null})"
                    }
                }
            }
            "id=$id cached=true msgs=${sess.messages.size} root=${sess.rootMessageId} " +
                "visible=${visibleMessages(sess).size} [${parts.joinToString(",")}]"
        } ?: "id=$id cached=false"
        DebugLog.log("chat-select", detail)
        DebugLog.persist("chat-select", detail)
    }

    private fun decodeSessionFile(file: File): Session? = try {
        json.decodeFromString<Session>(file.readText())
    } catch (t: Throwable) {
        DebugLog.exception("chat-load", t)
        null
    }

    /**
     * 启动全量解码仍在后台进行时，让被点击会话优先读盘并入缓存。
     * 同一 id 的重复点击共用一个 Job；加载失败或被取消时清除指示，
     * 后续全量加载/读取保持原有兜底语义。
     */
    private fun ensurePrioritySession(id: String) {
        if (_sessionCache.value[id] != null) return
        priorityLoadJobs[id]?.takeIf { it.isActive }?.let { return }
        val job = scope.launch(Dispatchers.IO) {
            try {
                if (_sessionCache.value[id] != null) return@launch
                val session = decodeSessionFile(File(chatDir, "$id.json"))
                    ?.let { recoverInterruptedReplies(it.normalized()) }
                if (session != null) {
                    mutex.withLock {
                        if (_sessionCache.value[id] == null) {
                            _sessionCache.value = _sessionCache.value + (id to session)
                            val summaries = _sessions.value
                            if (summaries.none { it.id == id }) {
                                _sessions.value = sortSessions(summaries + session.toSummary())
                            }
                        }
                    }
                }
            } finally {
                priorityLoadJobs.remove(id)
            }
        }
        priorityLoadJobs[id] = job
    }

    fun setDraft(sessionId: String?, text: String) {
        _drafts.value = _drafts.value + (sessionId to text)
    }

    
    fun clearDraft(sessionId: String?) {
        _drafts.value = _drafts.value - sessionId
        _draftAttachments.value = _draftAttachments.value - sessionId
    }

    fun draft(sessionId: String?): String = _drafts.value[sessionId] ?: ""

    /** 基础人设/角色指令之上，按当前提问与生效角色召回长期记忆，并从近期历史抽取本轮约束，拼接为系统提示片段。 */
    private fun composeSystemPrompt(roleId: String?, query: String, history: List<Message>): String {
        val base = systemPromptFor(settings.providerId.value, roleId)
        val memoryPrompt = buildMemoryPrompt(MemoryStore.recall(query, roleId))
        val directivePrompt = buildDirectivePrompt(extractDirectives(history))
        return listOf(base, memoryPrompt, directivePrompt).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun draftAttachments(sessionId: String?): List<DraftAttachment> =
        _draftAttachments.value[sessionId] ?: emptyList()

    fun addDraftAttachments(sessionId: String?, items: List<DraftAttachment>) {
        _draftAttachments.value =
            _draftAttachments.value + (sessionId to (draftAttachments(sessionId) + items))
    }

    /** 记录正在编辑的消息并即时落 MMKV：进程/Activity 被回收重建后可据此还原编辑态。 */
    fun setEditTarget(sessionId: String?, messageId: String) {
        try {
            draftKv.putString(KEY_EDIT_TARGET, json.encodeToString(SavedEditTarget(sessionId, messageId)))
        } catch (_: Throwable) {}
    }

    /** 退出编辑（取消 / 提交 / 原消息已不存在）时清除持久化的编辑目标。 */
    fun clearEditTarget() {
        try { draftKv.remove(KEY_EDIT_TARGET) } catch (_: Throwable) {}
    }

    /** 读取当前会话待还原的编辑消息 id；会话不匹配或解析失败返回 null。 */
    fun editTargetMessageId(sessionId: String?): String? {
        return try {
            val raw = draftKv.getString(KEY_EDIT_TARGET, null) ?: return null
            val saved = json.decodeFromString<SavedEditTarget>(raw)
            if (saved.sessionId == sessionId) saved.messageId else null
        } catch (_: Throwable) { null }
    }

    private fun isManagedAttachPath(path: String): Boolean = try {
        val parent = File(path).canonicalFile.parentFile
        parent == attachesDir.canonicalFile ||
            (legacyCacheAttachesDir.exists() && parent == legacyCacheAttachesDir.canonicalFile)
    } catch (_: Exception) {
        false
    }

    private fun deleteOrphanAttachFiles(paths: Set<String>) {
        paths.forEach { path ->
            if (isManagedAttachPath(path)) {
                try { File(path).delete() } catch (_: Exception) {}
            }
        }
    }

    fun removeDraftAttachment(sessionId: String?, attachmentId: String) {
        val current = draftAttachments(sessionId)
        val removed = current.filter { it.id == attachmentId }
        if (removed.isEmpty()) return
        val remainingList = current.filterNot { it.id == attachmentId }
        val nextDrafts = _draftAttachments.value + (sessionId to remainingList)
        _draftAttachments.value = nextDrafts
        val orphans = orphanAttachmentPaths(null, removed, _sessionCache.value.values, nextDrafts.values)
        if (orphans.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { deleteOrphanAttachFiles(orphans) }
        }
    }

    fun replaceDraftAttachment(sessionId: String?, attachmentId: String, replacement: DraftAttachment) {
        val current = draftAttachments(sessionId)
        val removed = current.filter { it.id == attachmentId }
        if (removed.isEmpty()) {
            addDraftAttachments(sessionId, listOf(replacement))
            return
        }
        val nextList = current.map { if (it.id == attachmentId) replacement else it }
        val nextDrafts = _draftAttachments.value + (sessionId to nextList)
        _draftAttachments.value = nextDrafts
        val orphans = orphanAttachmentPaths(null, removed, _sessionCache.value.values, nextDrafts.values)
        if (orphans.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { deleteOrphanAttachFiles(orphans) }
        }
    }

    fun renameSession(id: String, title: String) {
        titleSessions.remove(id)
        scope.launch {
            updateSession(id) { it.copy(title = title) }
            persist(id)
        }
    }

    
    fun setSessionRole(sessionId: String, roleId: String?) {
        val safe = roleId?.takeIf { isKnownRoleId(it) }
        scope.launch {
            updateSession(sessionId) { it.copy(roleId = safe) }
            persist(sessionId)
        }
    }

    fun removeSession(id: String) {
        titleSessions.remove(id)
        clearEditTarget()
        scope.launch {
            awaitSessionLoaded(id)
            var orphans = emptySet<String>()
            mutex.withLock {
                val removed = _sessionCache.value[id]
                val nextSessions = _sessionCache.value - id
                _sessionCache.value = nextSessions
                dirtyIds.remove(id)
                indexEntries.remove(id)
                _sessions.value = _sessions.value.filter { it.id != id }
                if (_activeId.value == id) _activeId.value = null
                if (!_ready.value) startupRemovedIds.add(id)
                _drafts.value = _drafts.value - id
                val removedDrafts = _draftAttachments.value[id].orEmpty()
                val nextDrafts = _draftAttachments.value - id
                _draftAttachments.value = nextDrafts
                orphans = orphanAttachmentPaths(removed, removedDrafts, nextSessions.values, nextDrafts.values)
            }
            val pinned = settings.pinnedSessions.value
            if (id in pinned) {
                settings.setPinnedSessions(pinned.filterNot { it == id })
            }
            val order = settings.sessionOrder.value
            if (id in order) {
                settings.setSessionOrder(order.filterNot { it == id })
            }
            streamJobs.remove(id)?.cancel()
            cancelSaveJob(id)
            withContext(Dispatchers.IO) {
                deleteSessionFileBlocking(id)
                deleteOrphanAttachFiles(orphans)
                writeIndexBlocking()
            }
        }
    }

    fun removeAllSessions() {
        titleSessions.clear()
        clearEditTarget()
        scope.launch {
            _importingHistory.value = true
            try {
                awaitStartupReady()
                mutex.withLock {
                    indexSaveJob?.cancel()
                    indexEntries.clear()
                    _sessionCache.value = emptyMap()
                    dirtyIds.clear()
                    _sessions.value = emptyList()
                    _activeId.value = null
                    _drafts.value = emptyMap()
                    _draftAttachments.value = emptyMap()
                }
                settings.setPinnedSessions(emptyList())
                settings.setSessionOrder(emptyList())
                streamJobs.values.forEach { it.cancel() }
                streamJobs.clear()
                cancelAllSaveJobs()
                withContext(Dispatchers.IO) {
                    deleteAllSessionFilesBlocking()
                    attachesDir.listFiles()?.forEach { it.delete() }
                    if (legacyCacheAttachesDir.exists()) {
                        legacyCacheAttachesDir.listFiles()?.forEach { it.delete() }
                    }
                }
            } finally {
                _importingHistory.value = false
            }
        }
    }

    fun selectVersion(sessionId: String, messageId: String) {
        scope.launch {
            updateSession(sessionId) { selectVersion(it, messageId) }
            persist(sessionId)
        }
    }

    fun setReplyReaction(sessionId: String, messageId: String, reaction: String?) {
        scope.launch {
            updateSession(sessionId) { session ->
                session.copy(messages = session.messages.map { m ->
                    if (m is Message.Assistant && m.id == messageId) m.copy(reaction = reaction) else m
                })
            }
            persist(sessionId)
        }
    }

    
    suspend fun sendMessage(targetSessionId: String?): Boolean {
        if (_importingHistory.value) {
            DebugLog.log("store", "sendMessage rejected: importing=true")
            return false
        }
        if (!_ready.value) {
            val pendingId = targetSessionId ?: _activeId.value
            val pendingFileExists = pendingId != null &&
                withContext(Dispatchers.IO) { File(chatDir, "$pendingId.json").exists() }
            if (pendingId != null && pendingFileExists) {
                awaitSessionLoaded(pendingId)
            } else {
                DebugLog.log(
                    "store",
                    "sendMessage rejected before startup ready: target=$pendingId",
                )
                return false
            }
        }
        ReadAloud.stop()
        val text = draft(targetSessionId).trim()
        val atts = draftAttachments(targetSessionId)
        if (text.isEmpty() && atts.isEmpty()) return false
        DebugLog.log("store", "sendMessage target=${targetSessionId ?: "new"} textLen=${text.length} atts=${atts.size}")
        val now = System.currentTimeMillis()
        var sessionId = targetSessionId
        if (sessionId != null && (_streaming.value.contains(sessionId) || _sessionCache.value[sessionId] == null)) {
            DebugLog.log("store", "sendMessage rejected: streamingOrMissing=$sessionId")
            return false
        }
        if (sessionId == null) {
            val session = Session(createId(), "", now, now, emptyList(), null)
            sessionId = session.id
            _sessionCache.value = _sessionCache.value + (session.id to session)
            _sessions.value = sortSessions(listOf(session.toSummary()) + _sessions.value)
            _activeId.value = session.id
            DebugLog.log("store", "created session $sessionId")
        }
        val current = _sessionCache.value[sessionId] ?: return false
        val history = visibleMessages(current)
        val question = Message.User(
            createId(), text,
            atts.map { a -> a.toFileAttachment(File(a.localPath).length()) },
            now)
        val reply = createReply()
        _outgoingReplyId.value = reply.id
        val finalId = sessionId
        _drafts.value = _drafts.value - targetSessionId
        _draftAttachments.value = _draftAttachments.value - targetSessionId
        val capturedHistory = history
        // 先落消息再启动流：两者并行时 streamReply 的首个 updateReplySync 可能早于 append
        // 执行而对不上消息（no-op），随后 append 又把状态覆盖回 PENDING；若流已结束/报错，
        // 覆盖后的 PENDING 就再没人更新，表现为新会话首条永久「三点等待」且看不到错误。
        streamJobs[finalId] = scope.launch {
            try {
                updateSession(finalId) {
                    appendBranch(it, capturedHistory.lastOrNull()?.id, listOf(question, reply))
                        .copy(updatedAt = now)
                }
                persist(finalId)
                withContext(Dispatchers.IO) {
                    streamReply(finalId, reply, capturedHistory, question, scenario = StreamScenario.COMPLETION)
                }
            } finally {
                // streamReply 内部 finally 已清理；此处兜底 append/落盘阶段异常时残留的 job 与流标记，
                // 避免已完成 job 留在 streamJobs 里被误判为「流式中」而卡住后续发送。
                _streaming.value = _streaming.value - finalId
                streamJobs.remove(finalId)
            }
        }
        return true
    }

    private fun createReply(): Message.Assistant = Message.Assistant(
        id = createId(),
        createdAt = System.currentTimeMillis(),
        model = settings.currentModel,
        thinking = _thinkingCurrent,
        search = _searchCurrent,
        prefix = true,
        status = ReplyStatus.PENDING,
        blocks = emptyList(),
        // 建回复时就写好日期提示，streamReply 不必再为此改一次消息并整会话重写磁盘。
        latestReminder = latestReminderText(Strings.isZh()),
    )

    private val _thinkingCurrent get() = settings.thinking.value
    private val _searchCurrent get() = settings.search.value

    fun stopReply(sessionId: String) {
        DebugLog.log("store", "stopReply $sessionId")
        activeStreams[sessionId]?.close()
        streamJobs[sessionId]?.cancel()
    }

    /** 重新生成当前路径上最后一条回答。 */
    fun regenerateReply(sessionId: String, messageId: String? = null) {
        if (_importingHistory.value || streamJobs.containsKey(sessionId)) return
        ReadAloud.stop()
        val session = _sessionCache.value[sessionId] ?: return
        val path = visibleMessages(session)
        val index = if (messageId == null) path.size - 1 else path.indexOfFirst { it.id == messageId }
        val question = path.getOrNull(index - 1) as? Message.User ?: return
        if (path.getOrNull(index)?.role() != "assistant") return
        val history = path.subList(0, index - 1)
        val reply = createReply()
        _outgoingReplyId.value = reply.id
        // 同 sendMessage：append 必须先于 streamReply，否则首帧状态会被 append 覆盖回 PENDING。
        streamJobs[sessionId] = scope.launch {
            try {
                // 重新生成：提问未变，旧回答保留为可切换版本（不裁旧回答及其下游追问旁路），
                // 新回答作为兄弟版本挂到提问下，父节点 selectedChildId 指向新版；切换走 selectVersion。
                updateSession(sessionId) { appendBranch(it, question.id, listOf(reply)) }
                persist(sessionId)
                withContext(Dispatchers.IO) {
                    streamReply(sessionId, reply, history, question, scenario = StreamScenario.REGENERATE)
                }
            } finally {
                _streaming.value = _streaming.value - sessionId
                streamJobs.remove(sessionId)
            }
        }
    }

    private fun Message.role() = when (this) {
        is Message.User -> "user"
        is Message.Assistant -> "assistant"
    }

    /** ref canContinueReply：被停止或到输出上限的回复可续写。 */
    fun canContinueReply(reply: Message.Assistant): Boolean =
        io.github.tmxia.deepseekr.data.canContinueReply(reply)

    /** ref continueReply：继续最后一条未完成的回答，新流内容追加在原块之后。 */
    fun continueReply(sessionId: String, messageId: String) {
        if (_importingHistory.value || streamJobs.containsKey(sessionId)) return
        val session = _sessionCache.value[sessionId] ?: return
        val path = visibleMessages(session)
        val question = path.getOrNull(path.size - 2) as? Message.User ?: return
        val previous = path.lastOrNull() as? Message.Assistant ?: return
        if (previous.id != messageId || !canContinueReply(previous)) return
        // 续写复用原回复 id，不属于新一轮主动发起：清除发起标记，避免被误判为发送而跳到提问处。
        _outgoingReplyId.value = null
        val reply = previous.copy(status = ReplyStatus.PENDING, stopReason = null, error = null)
        updateReplyForce(sessionId, reply)
        scope.launch {
            updateSession(sessionId) { it.copy(updatedAt = System.currentTimeMillis()) }
            persist(sessionId)
        }
        streamJobs[sessionId] = scope.launch(Dispatchers.IO) {
            streamReply(sessionId, reply, path.subList(0, path.size - 2), question, previous, scenario = StreamScenario.CONTINUE)
        }
    }

    /**
     * 回前台后恢复中断的流式回复：只处理本地无活跃协程、位于当前路径末尾、
     * 且可带前缀续写的回复，逐条复用 continueReply 续写一次。正在导入历史或
     * 已有活跃流的会话跳过。
     */
    fun recoverInterruptedStreams() {
        if (_importingHistory.value || !_ready.value) return
        for (session in _sessionCache.value.values) {
            if (streamJobs.containsKey(session.id)) continue
            val path = visibleMessages(session)
            val previous = path.lastOrNull() as? Message.Assistant ?: continue
            // 进程未死、但流协程已退出的残留活跃态（PENDING/STREAMING）：与冷启动降级口径
            // 一致先落为 STOPPED，否则既不降级也不续写，界面会永久卡在三点等待。
            val settled = if (previous.status == ReplyStatus.PENDING || previous.status == ReplyStatus.STREAMING) {
                previous.copy(status = ReplyStatus.STOPPED, error = null)
            } else previous
            if (settled.status != ReplyStatus.STOPPED && settled.status != ReplyStatus.ERROR) continue
            if (!canContinueReply(settled)) continue
            updateReplyForce(session.id, settled)
            continueReply(session.id, settled.id)
        }
    }

    /** 补传失败的回复重置为 pending 后重发（ref retryUpload：仅 error.kind=='upload'）。 */
    fun retryUpload(sessionId: String, messageId: String) {
        if (_importingHistory.value || streamJobs.containsKey(sessionId)) return
        val session = _sessionCache.value[sessionId] ?: return
        val path = visibleMessages(session)
        val index = path.indexOfFirst { it.id == messageId }
        val question = path.getOrNull(index - 1) as? Message.User ?: return
        val previous = path.getOrNull(index) as? Message.Assistant ?: return
        if (previous.error?.kind != "upload") return
        val reply = previous.copy(status = ReplyStatus.PENDING, error = null)
        updateReplyForce(sessionId, reply)
        scope.launch { persist(sessionId) }
        streamJobs[sessionId] = scope.launch(Dispatchers.IO) {
            streamReply(sessionId, reply, path.subList(0, index - 1), question, scenario = StreamScenario.COMPLETION)
        }
    }

    /** 需要服务端版面解析的文档扩展名（ref LAYOUT_RECOGNITION_EXTS）。 */
    private val layoutExts = setOf("pdf", "doc", "docx", "ppt", "pptx")

    /** ref getUploadPurpose：图片不传 purpose，PDF/Office 文档走版面解析，其余 user_data。 */
    private fun uploadPurpose(name: String, isImage: Boolean): String? =
        if (isImage) null
        else if (layoutExts.contains(name.substringAfterLast('.', "").lowercase()))
            "rich_layout_recognition" else "user_data"

    private data class UploadedMeta(
        val serverId: String,
        val maxEdge: Int? = null,
        val converted: Boolean? = null,
    )

    /** 把补传得到的 serverId 与图片尺寸元数据写回所有引用同一附件的 user 消息（ref saveUploadedFiles）。 */
    private suspend fun saveUploadedFiles(sessionId: String, uploads: Map<String, UploadedMeta>) {
        if (uploads.isEmpty()) return
        updateSession(sessionId) { session ->
            session.copy(messages = session.messages.map { m ->
                if (m is Message.User && m.files.any { uploads.containsKey(it.id) }) {
                    m.copy(files = m.files.map { f ->
                        uploads[f.id]?.let { meta ->
                            f.copy(
                                serverId = meta.serverId,
                                serverImageMaxEdge = meta.maxEdge ?: f.serverImageMaxEdge,
                                serverImageConverted = meta.converted ?: f.serverImageConverted,
                            )
                        } ?: f
                    })
                } else m
            })
        }
        persist(sessionId)
    }

    /** 服务端判定 file_id 失效时，清除对应附件 serverId 以触发下一次重传。 */
    private suspend fun clearInvalidatedFiles(sessionId: String, targetServerIds: Set<String>): Boolean {
        if (targetServerIds.isEmpty()) return false
        var cleared = false
        updateSession(sessionId) { session ->
            session.copy(messages = session.messages.map { m ->
                if (m is Message.User && m.files.any { it.serverId != null && it.serverId in targetServerIds }) {
                    cleared = true
                    m.copy(files = m.files.map { f ->
                        if (f.serverId != null && f.serverId in targetServerIds) {
                            f.copy(serverId = null, serverImageMaxEdge = null, serverImageConverted = null)
                        } else f
                    })
                } else m
            })
        }
        if (cleared) persist(sessionId)
        return cleared
    }

    private suspend fun uploadAttachmentWithPrep(
        apiKey: String,
        file: FileAttachment,
        maxEdge: Int = MAX_IMAGE_EDGE,
        forceConversion: Boolean = false,
    ): UploadedMeta? {
        val path = file.localPath?.takeIf { it.isNotEmpty() } ?: return null
        val srcFile = File(path)
        if (!srcFile.exists()) return null
        if (!file.isImage) {
            val id = uploadFile(apiKey, srcFile, file.name, file.mimeType, uploadPurpose(file.name, false))
            return UploadedMeta(serverId = id)
        }
        var prepared = prepareImageForUpload(
            source = srcFile,
            cacheDir = File(Platform.paths.cacheDir),
            originalName = file.name,
            originalMime = file.mimeType,
            maxEdge = maxEdge,
            forceConversion = forceConversion,
        )
        if (forceConversion && !prepared.converted) {
            prepared.tempFile?.delete()
            throw ApiError(ApiErrorKind.UPLOAD, Strings.get("uploadParseFailed"))
        }
        return try {
            val id = uploadFile(apiKey, prepared.file, prepared.uploadName, prepared.mimeType, null)
            UploadedMeta(
                serverId = id,
                maxEdge = prepared.maxEdge.takeIf { it > 0 },
                converted = prepared.converted,
            )
        } catch (e: ApiError) {
            if (!prepared.converted && prepared.maxEdge > 0 && isUploadParseFailed(e)) {
                prepared.tempFile?.delete()
                val fallback = prepareImageForUpload(
                    source = srcFile,
                    cacheDir = File(Platform.paths.cacheDir),
                    originalName = file.name,
                    originalMime = file.mimeType,
                    maxEdge = maxEdge,
                    forceConversion = true,
                )
                if (!fallback.converted) {
                    fallback.tempFile?.delete()
                    throw e
                }
                prepared = fallback
                val id = uploadFile(apiKey, fallback.file, fallback.uploadName, fallback.mimeType, null)
                UploadedMeta(
                    serverId = id,
                    maxEdge = fallback.maxEdge.takeIf { it > 0 },
                    converted = true,
                )
            } else {
                throw e
            }
        } finally {
            prepared.tempFile?.delete()
        }
    }

    private fun refreshRequestSnapshot(
        sessionId: String,
        question: Message.User,
        history: List<Message>,
    ): Pair<Message.User, List<Message>> {
        val byId = _sessionCache.value[sessionId]?.messages?.associateBy { it.id } ?: return question to history
        val freshQ = (byId[question.id] as? Message.User) ?: question
        val freshHist = history.map { m -> byId[m.id] ?: m }
        return freshQ to freshHist
    }

    private suspend fun prepareRequestFiles(
        sessionId: String,
        question: Message.User,
        history: List<Message>,
        apiKey: String,
    ): Pair<Message.User, List<Message>> {
        var (curQ, curHist) = refreshRequestSnapshot(sessionId, question, history)

        // 1. 当前提问待传附件：任一失败整体按 upload 报错，已成功的仍保留以供重试复用。
        val qUploads = LinkedHashMap<String, UploadedMeta>()
        var qFailure: ApiError? = null
        for (file in curQ.files) {
            if (file.serverId == null && !file.localPath.isNullOrEmpty()) {
                try {
                    uploadAttachmentWithPrep(apiKey, file, MAX_IMAGE_EDGE, false)?.let { qUploads[file.id] = it }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    if (qFailure == null) qFailure = ApiError(ApiErrorKind.UPLOAD, e.message ?: e.toString(), e.status, e.code)
                } catch (e: Exception) {
                    if (qFailure == null) qFailure = ApiError(ApiErrorKind.UPLOAD, e.message ?: e.toString())
                }
            }
        }
        if (qUploads.isNotEmpty()) {
            saveUploadedFiles(sessionId, qUploads)
        }
        qFailure?.let { throw it }

        val refreshed1 = refreshRequestSnapshot(sessionId, curQ, curHist)
        curQ = refreshed1.first; curHist = refreshed1.second

        // 2. 历史轮次中 serverId == null 的本地附件（如刚导入的 ZIP 会话）：从最新轮次往前补传，失败静默跳过。
        val historyRounds = buildList {
            var i = 0
            while (i + 1 < curHist.size) {
                val u = curHist[i]
                val a = curHist[i + 1]
                if (u is Message.User && isUsableReply(a)) {
                    add(u)
                    i++
                }
                i++
            }
        }
        val seenIds = qUploads.keys.toMutableSet()
        for (histUser in historyRounds.asReversed()) {
            for (file in histUser.files) {
                if (file.serverId != null || file.localPath.isNullOrEmpty() || !seenIds.add(file.id)) continue
                currentCoroutineContext().ensureActive()
                try {
                    uploadAttachmentWithPrep(apiKey, file, MAX_IMAGE_EDGE, false)?.let { meta ->
                        saveUploadedFiles(sessionId, mapOf(file.id to meta))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                }
            }
        }

        val refreshed2 = refreshRequestSnapshot(sessionId, curQ, curHist)
        curQ = refreshed2.first; curHist = refreshed2.second

        // 3. 当次请求图片总数 >= 15 张时，API 要求单边不超过 4096（含历史图）。
        val allImages = collectContextImages(curQ, curHist)
        if (allImages.size >= MANY_IMAGES_COUNT) {
            val oversized = LinkedHashMap<String, FileAttachment>()
            for (img in allImages) {
                if (!img.localPath.isNullOrEmpty() && File(img.localPath).exists() &&
                    (img.serverImageConverted != true || (img.serverImageMaxEdge ?: Int.MAX_VALUE) > MANY_IMAGES_MAX_EDGE)
                ) {
                    if (!oversized.containsKey(img.id)) oversized[img.id] = img
                }
            }
            val shrunk = LinkedHashMap<String, UploadedMeta>()
            var shrinkErr: ApiError? = null
            for ((_, img) in oversized) {
                try {
                    uploadAttachmentWithPrep(apiKey, img, MANY_IMAGES_MAX_EDGE, true)?.let { shrunk[img.id] = it }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    if (shrinkErr == null) shrinkErr = ApiError(ApiErrorKind.UPLOAD, e.message ?: e.toString(), e.status, e.code)
                } catch (e: Exception) {
                    if (shrinkErr == null) shrinkErr = ApiError(ApiErrorKind.UPLOAD, e.message ?: e.toString())
                }
            }
            if (shrunk.isNotEmpty()) saveUploadedFiles(sessionId, shrunk)
            shrinkErr?.let { throw it }
        }

        return refreshRequestSnapshot(sessionId, curQ, curHist)
    }

    private fun collectContextImages(question: Message.User, history: List<Message>): List<FileAttachment> {
        val out = ArrayList<FileAttachment>()
        out.addAll(question.files.filter { it.isImage && !it.serverId.isNullOrEmpty() })
        var i = 0
        while (i + 1 < history.size) {
            val u = history[i]
            val a = history[i + 1]
            if (u is Message.User && isUsableReply(a)) {
                out.addAll(u.files.filter { it.isImage && !it.serverId.isNullOrEmpty() })
                i++
            }
            i++
        }
        return out
    }

    /** 编辑一条 user 消息并重新生成其回答：被编辑轮及其之后整条旧子树彻底裁掉（不可切回旧版本）。 */
    fun editMessage(
        sessionId: String,
        messageId: String,
        newContent: String,
        nextFiles: List<FileAttachment>? = null,
    ) {
        if (_importingHistory.value || streamJobs.containsKey(sessionId)) return
        val session = _sessionCache.value[sessionId] ?: return
        // 先规范化再取可见链：旧线性树（rootMessageId=null、parentId 未回填）上，
        // 未规范化消息的 parentId 为 null，直接拿去挂分支会把中间轮误判成根、裁掉前文。
        val normalized = session.normalized()
        val path = visibleMessages(normalized)
        val index = path.indexOfFirst { it.id == messageId }
        val original = path.getOrNull(index) as? Message.User ?: return
        // files = nextFiles ?? previous.files；未改动沿用原附件，仅当文本与附件皆空时拒绝。
        // 纯图片/文件消息因此可以正常编辑并保留附件。
        val files = nextFiles ?: original.files
        if (newContent.isBlank() && files.isEmpty()) return
        val history = path.subList(0, index)
        // 前文可见链 id：编辑重建后这些轮作为上下文保留；链上节点之外的旁路分叉、
        // 旧回答版本、其他独立根树一律不属于新会话，随重建一并清除。
        val historyIds = history.map { it.id }.toHashSet()
        val question = original.copy(
            id = createId(),
            content = newContent.trim(),
            files = files,
            createdAt = System.currentTimeMillis(),
        )
        val reply = createReply()
        _outgoingReplyId.value = reply.id
        // 同 sendMessage / regenerateReply：先把新提问 + 新回答落树并落盘，再启动流式回复。
        // 落树与流若拆成两个并行协程，流的首帧回写可能早于 append 找不到消息而成 no-op，
        // 且视口锚定读到的首帧是尚未挂载新回复的中间态，编辑重提后会留在被裁的旧内容处。
        streamJobs[sessionId] = scope.launch {
            try {
                updateSession(sessionId) {
                    // 先归一化再裁剪：旧线性快照 parentId 未回填时，直接沿原始 messages 收集
                    // 会漏掉后续轮次，导致被编辑轮之后的旧内容残留。
                    val base = it.normalized()
                    // 全新重建：只保留前文可见链上的轮次，被编辑轮自身、其旧回答/下游追问、
                    // 同父并列分叉、历史遗留的其他根树与旁路版本全部物理移除，由新问答链挂接。
                    val pruneIds = base.messages
                        .filter { m -> m.id !in historyIds }
                        .map { m -> m.id }.toHashSet()
                    val removedMessages = base.messages.filter { m -> m.id in pruneIds }
                    val pruned = base.copy(
                        messages = base.messages.filter { m -> m.id !in pruneIds },
                        contextCheckpoints = base.contextCheckpoints.filter { cp -> cp.replyId in historyIds },
                    )
                    // 回收不再被任何保留消息 / 待发草稿引用的旧附件文件；新提问沿用的附件
                    // localPath 仍在保留集合内，不会被误删。
                    val keptAttach = pruned.messages
                        .flatMap { m -> (m as? Message.User)?.files.orEmpty() }
                        .mapNotNull { it.localPath }
                        .toHashSet()
                    draftAttachments(sessionId).forEach { keptAttach += it.localPath }
                    val orphanAttach = removedMessages
                        .flatMap { m -> (m as? Message.User)?.files.orEmpty() }
                        .mapNotNull { it.localPath }
                        .toHashSet() - keptAttach
                    if (orphanAttach.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) { deleteOrphanAttachFiles(orphanAttach) }
                    }
                    appendBranch(pruned, original.parentId, listOf(question, reply))
                }
                persist(sessionId)
                withContext(Dispatchers.IO) { streamReply(sessionId, reply, history, question, scenario = StreamScenario.EDIT) }
            } finally {
                _streaming.value = _streaming.value - sessionId
                streamJobs.remove(sessionId)
            }
        }
    }

    // ---------- 流式回复 ----------

    private fun updateReply(sessionId: String, reply: Message.Assistant) {
        scope.launch(Dispatchers.Default) {
            updateSession(sessionId) { session ->
                session.copy(messages = session.messages.map { message ->
                    if (message.id == reply.id && message is Message.Assistant) {
                        mergeReplyKeepTerminal(message, reply)
                    } else message
                })
            }
        }
    }

    private suspend fun updateReplySync(sessionId: String, reply: Message.Assistant) {
        updateSession(sessionId) { session ->
            session.copy(messages = session.messages.map { message ->
                if (message.id == reply.id && message is Message.Assistant) {
                    mergeReplyKeepTerminal(message, reply)
                } else message
            })
        }
    }

    /**
     * 强制接管写回：绕过终态防回退直接覆盖。仅用于流协程进入时、续写/重试主动把终态回复
     * 重置为活跃态的接管瞬间——这是用户主动发起的合法回退，不是在途旧快照；流运行中的
     * 事件回写仍走 [updateReplySync] 防回退，拦住旧帧覆盖新落定的终态。
     */
    private fun updateReplyForce(sessionId: String, reply: Message.Assistant) {
        scope.launch(Dispatchers.Default) { updateReplyForceSync(sessionId, reply) }
    }

    private suspend fun updateReplyForceSync(sessionId: String, reply: Message.Assistant) {
        updateSession(sessionId) { session ->
            session.copy(messages = session.messages.map { message ->
                if (message.id == reply.id && message is Message.Assistant) {
                    reply.copy(parentId = message.parentId, selectedChildId = message.selectedChildId)
                } else message
            })
        }
    }

    private suspend fun streamReply(
        sessionId: String,
        initial: Message.Assistant,
        history: List<Message>,
        question: Message.User,
        prefix: Message.Assistant? = null,
        scenario: StreamScenario = StreamScenario.COMPLETION,
    ) {
        var reply = initial
        // 当前轮实际发起场景：首次按入参，断流带前缀自动续传当轮降级为 RESUME。
        var activeScenario = scenario
        if (_sessionCache.value[sessionId]?.title.isNullOrEmpty()) {
            titleSessions.add(sessionId)
        }
        _streaming.value = _streaming.value + sessionId
        val flushMutex = Mutex()
        var lastFlush = 0L
        var lastPersist = 0L
        // 首字分解：从"拿到响应头"到第一个思考字 / 第一个正文字 / 工具块，
        // 用来区分服务端沉默（排队/检索）、思考慢、正文慢，避免凭感觉优化。
        var firstThinkAt = 0L
        var firstTextAt = 0L
        var toolBlocks = 0
        try {
            // 发送开始：任何在跑的空闲期压缩立刻让路，避免和发送路径抢同一批材料。
            compactJobs.remove(sessionId)?.cancel()
            val reminder = prefix?.latestReminder ?: latestReminderText(Strings.isZh())
            if (reply.latestReminder != reminder) {
                reply = reply.copy(latestReminder = reminder)
                updateReplyForceSync(sessionId, reply)
                persist(sessionId)
                lastPersist = System.currentTimeMillis()
            }
            DebugLog.log("store", "streamReply start session=$sessionId scenario=$scenario")

            val key = settings.apiKey.value ?: ""
            val activeModel = initial.model ?: settings.currentModel
            // 会话级角色覆盖全局默认；未覆盖时跟随全局默认角色。
            val effectiveRoleId = _sessionCache.value[sessionId]?.roleId ?: settings.defaultRoleId.value
            val prefixThinking = prefix?.thinking ?: settings.thinking.value
            val fallbackOutputCap = if (initial.thinking) {
                FALLBACK_THINKING_OUTPUT_TOKENS
            } else {
                FALLBACK_NON_THINKING_OUTPUT_TOKENS
            }
            val budget = contextBudget(MAX_OUTPUT_TOKENS)
            // 会话级成功 usage 校准：仅采用无附件/工具/模型切换的连续干净轮。
            // 一旦服务端超限并给出权威 messages 计数，本轮重试改用当次比值并把倍率重置为 1，
            // 避免与 calibratedHistoryBudget 的本地换算重复缩放。
            val initialTokenScale = estimateBranchTokenScale(history, activeModel) ?: 1.0
            var historyScale = initialTokenScale
            val initialQuestionPrefixTokens =
                estimateUserTokens(question) + estimatePrefixTokens(prefix)
            var historyBudget = kotlin.math.max(
                0,
                budget.input - (initialQuestionPrefixTokens * historyScale).toInt(),
            )
            var historyRetries = 0
            var historySummaryRequests = 0
            var historyContext: HistoryContextResult? = null
            var maxOutputCap = MAX_OUTPUT_TOKENS
            var reduceInput = false
            var reducedInput: ReducedInputResult? = null
            var fileInvalidRetries = 0
            var imageRepairRetries = 0
            var transientRetries = 0
            // 断流后带已生成前缀自动续传的闸门：整条回复只续传一次。
            var resumePrefix: Message.Assistant? = prefix
            var resumedOnce = false

            val summarizeFn: suspend (SummaryRequestInput) -> String? = { req ->
                requestContextSummary(key, activeModel, req)
            }

            while (true) {
                var preparing = false
                var receivedContent = false
                var lastBuilt: BuiltMessageRequest? = null
                var preparedQuestion = question
                var preparedHistory = history
                try {
                    val prepareStart = System.nanoTime()
                    val reusedCtx = historyContext != null
                    val activeCtx = historyContext ?: prepareHistoryContext(
                        history = history,
                        checkpoints = _sessionCache.value[sessionId]?.contextCheckpoints.orEmpty(),
                        budget = localTokenBudget(historyBudget, historyScale),
                        recentBudget = localTokenBudget(budget.recent, historyScale),
                        batchBudgetInit = kotlin.math.max(
                            128,
                            localTokenBudget(SUMMARY_BATCH_TOKENS, historyScale),
                        ),
                        summarize = { input ->
                            // 达到单次发送的摘要次数上限：本轮不再继续归纳，
                            // 但不能当成"这批材料归纳失败"去推进游标，材料要留给下次。
                            if (historySummaryRequests++ >= HISTORY_SUMMARY_LIMIT) throw CompactionAbort()
                            summarizeFn(input)
                        },
                        saveCheckpoint = { cp ->
                            updateSession(sessionId) { session ->
                                session.copy(
                                    contextCheckpoints = saveContextCheckpoint(session.contextCheckpoints, cp),
                                )
                            }
                            persist(sessionId)
                        },
                    ).also { historyContext = it }
                    DebugLog.log(
                        "store",
                        "prepare done session=$sessionId history=${activeCtx.history.size} " +
                            "summary=${activeCtx.summary?.length ?: 0} tokens=${activeCtx.tokens} " +
                            "reused=$reusedCtx cost=${(System.nanoTime() - prepareStart) / 1_000_000}ms",
                    )

                    preparing = true
                    // 当前模型不支持视觉时，拦截当次提问携带的图片附件，避免无谓上传与被服务端拒绝。
                    if (!modelSupportsVision(activeModel) && question.files.any { it.isImage }) {
                        throw ApiError(ApiErrorKind.UPLOAD, Strings.get("modelNoVision"), code = "model_unsupported_vision")
                    }
                    val preparedPair = prepareRequestFiles(sessionId, question, activeCtx.history, key)
                    preparedQuestion = preparedPair.first
                    preparedHistory = preparedPair.second
                    preparing = false

                    if (reduceInput && reducedInput == null) {
                        val reduced = summarizeCurrentInput(
                            cacheDir = File(Platform.paths.cacheDir),
                            apiKey = key,
                            question = preparedQuestion,
                            prefix = prefix,
                            summarize = summarizeFn,
                        ) ?: throw ApiError(
                            ApiErrorKind.PROTOCOL,
                            Strings.get("replyInputTooLong"),
                            code = "reply_input_too_long",
                        )
                        reducedInput = reduced
                        historyBudget = kotlin.math.max(
                            0,
                            kotlin.math.min(
                                budget.recent,
                                contextBudget(maxOutputCap).input -
                                    ((estimateUserTokens(reduced.question) +
                                        estimatePrefixTokens(reduced.prefix)) *
                                        historyScale).toInt(),
                            ),
                        )
                        historyContext = null
                        continue
                    }

                    val sendQuestion = reducedInput?.question ?: preparedQuestion
                    val sendPrefix = when {
                        reducedInput != null -> reducedInput!!.prefix
                        else -> resumePrefix
                    }
                    val built = buildCreateMessageRequest(
                        model = activeModel,
                        systemPrompt = composeSystemPrompt(effectiveRoleId, sendQuestion.content, history),
                        history = preparedHistory,
                        question = sendQuestion,
                        latestReminder = reminder,
                        thinking = initial.thinking,
                        search = initial.search,
                        requestTitle = titleSessions.contains(sessionId),
                        prefix = sendPrefix,
                        prefixThinking = prefixThinking,
                        maxOutputTokensCap = maxOutputCap,
                        includeExtensions = true,
                        contextSummary = activeCtx.summary,
                        safetyLevel = settings.safetyLevel.value,
                    )
                    lastBuilt = built
                    DebugLog.log(
                        "store",
                        "build done session=$sessionId bodyBytes=${built.bodyJson.toByteArray().size} " +
                            "messages=${built.messages.size} maxTokens=${built.maxTokens} " +
                            "thinking=${initial.thinking} search=${initial.search}",
                    )
                    val connectStart = System.nanoTime()
                    val stream = try {
                        DebugLog.log("store", "connect start session=$sessionId scenario=$activeScenario")
                        openScenarioStream(key, built.bodyJson, built.hasFiles, activeScenario)
                    } catch (e: ApiError) {
                        // ref streamMessage：扩展模式在生成前拒绝长输入时，退回基础 Messages API。
                        if (isExtendedInputTooLong(e)) {
                            val basic = buildCreateMessageRequest(
                                model = activeModel,
                                systemPrompt = composeSystemPrompt(effectiveRoleId, sendQuestion.content, history),
                                history = preparedHistory,
                                question = sendQuestion,
                                latestReminder = reminder,
                                thinking = initial.thinking,
                                search = initial.search,
                                requestTitle = titleSessions.contains(sessionId),
                                prefix = sendPrefix,
                                prefixThinking = prefixThinking,
                                maxOutputTokensCap = maxOutputCap,
                                includeExtensions = false,
                                contextSummary = activeCtx.summary,
                                safetyLevel = settings.safetyLevel.value,
                            )
                            lastBuilt = basic
                            openScenarioStream(key, basic.bodyJson, basic.hasFiles, activeScenario)
                        } else throw e
                    }
                    val connectOkAt = System.nanoTime()
                    DebugLog.log("store", "connect ok session=$sessionId cost=${(System.nanoTime() - connectStart) / 1_000_000}ms")
                    activeStreams[sessionId] = stream
                    // 记录最终请求（含扩展模式失败后回退的基础请求）的本地输入估算，
                    // 与本轮服务端 usage 配对；随终态回复落库，供后续轮的会话级校准使用。
                    reply = reply.copy(
                        estimatedInputTokens = lastBuilt?.inputTokens
                            ?: reply.estimatedInputTokens,
                    )
                    try {
                        val idleTimeoutMs = settings.idleTimeoutSec.value.coerceIn(30, 600) * 1000L
                        val blockIndexes = mutableMapOf<Int, Int>()
                        var firstEventLogged = false
                        var lastEventAt = System.currentTimeMillis()
                        while (true) {
                            val event = withTimeoutOrNull(idleTimeoutMs) { stream.nextEvent() }
                            ?: run {
                                stream.close()
                                DebugLog.log(
                                    "store",
                                    "idle timeout session=$sessionId idle=${System.currentTimeMillis() - lastEventAt}ms " +
                                        "blocks=${reply.blocks.size} received=$receivedContent",
                                )
                                throw ApiError(ApiErrorKind.NETWORK, "idle_timeout")
                            }
                            lastEventAt = System.currentTimeMillis()
                            val (eventName, data) = event
                            var payload: JSONObject? = null
                            try {
                                payload = JSONObject(data)
                            } catch (_: Exception) {
                                if (eventName == "error") {
                                    throw ApiError(ApiErrorKind.STREAM, data)
                                }
                            }
                            val error = payload?.optJSONObject("error")
                            if (error != null) {
                                val errCode = error.optString("code").takeIf { it.isNotEmpty() }
                                    ?: error.optString("type").takeIf { it.isNotEmpty() }
                                throw ApiError(ApiErrorKind.STREAM, error.optString("message"), code = errCode)
                            }
                            if (eventName == "error") {
                                throw ApiError(ApiErrorKind.STREAM, data)
                            }
                            if (payload == null) continue
                            val type = payload.optString("type")
                            if (type.isEmpty()) continue
                            if (!firstEventLogged) {
                                firstEventLogged = true
                                DebugLog.log(
                                    "store",
                                    "first event session=$sessionId type=$type event=$eventName " +
                                        "waitFirst=${(System.nanoTime() - connectOkAt) / 1_000_000}ms",
                                )
                            }
                            if (type == "content_block_start") receivedContent = true
                            reply = applyEvent(reply, type, payload, blockIndexes)
                            val relMs = (System.nanoTime() - connectOkAt) / 1_000_000
                            if (type == "content_block_start") {
                                val blockType = payload.optJSONObject("content_block")?.optString("type").orEmpty()
                                if (blockType == "server_tool_use" || blockType.endsWith("_tool_result")) toolBlocks++
                            } else if (type == "content_block_delta") {
                                when (payload.optJSONObject("delta")?.optString("type")) {
                                    "thinking_delta" -> if (firstThinkAt == 0L) firstThinkAt = relMs
                                    "text_delta" -> if (firstTextAt == 0L) firstTextAt = relMs
                                }
                            }
                            // 标题生成
                            if (type == "message_delta") {
                                val delta = payload.optJSONObject("delta")
                                val stopReason = delta?.optString("stop_reason")
                                val title = delta?.optString("title")?.trim()
                                if ((stopReason == "end_turn" || stopReason == "max_tokens") &&
                                    !title.isNullOrEmpty() && titleSessions.contains(sessionId)
                                ) {
                                    updateSession(sessionId) { s ->
                                        if (s.title.isEmpty()) s.copy(title = title) else s
                                    }
                                    titleSessions.remove(sessionId)
                                }
                            }
                            if (type == "message_stop") {
                                reply = settleReply(reply, ReplyStatus.DONE)
                                break
                            }
                            val now = System.currentTimeMillis()
                            // 流式出文按节奏聚合 chunk 再刷新 UI：放宽到 160ms 一帧，
                            // 减少单位时间内的重组/排版次数，让渐进输出平滑可读，而不是逐块抢占主线程。
                            if (now - lastFlush > STREAM_FLUSH_INTERVAL_MS) {
                                lastFlush = now
                                // 同步写回：在流协程内顺序落库，避免异步 launch 的在途旧帧跨过
                                // 终态落定后再写回，把 DONE/ERROR 覆盖回 STREAMING/PENDING。
                                flushMutex.withLock { updateReplySync(sessionId, reply) }
                            }
                            // 流式期按节流周期把已生成快照落盘：中途被杀/崩溃可从磁盘恢复已生成正文，
                            // 不至于磁盘上只剩「提问 + 空占位」；空回复不重复写盘。
                            if (shouldPersistStreamSnapshot(now, lastPersist, reply.blocks.isNotEmpty(), STREAM_PERSIST_INTERVAL_MS)) {
                                lastPersist = now
                                persist(sessionId)
                            }
                        }
                    } finally {
                        stream.close()
                        activeStreams.remove(sessionId)
                    }
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    // 已产生内容后断流：带已生成前缀自动续传一次（复用 prefix 续写链路），仍失败再落错误。
                    if (receivedContent && !resumedOnce && reply.blocks.isNotEmpty() &&
                        (isTransientRetryableError(e) || e.kind == ApiErrorKind.INTERRUPTED)
                    ) {
                        resumePrefix = reply.copy(
                            prefix = true,
                            status = ReplyStatus.STREAMING,
                            stopReason = null,
                            error = null,
                        )
                        resumedOnce = true
                        activeScenario = StreamScenario.RESUME
                        DebugLog.log("store", "streamReply resume-once session=$sessionId blocks=${reply.blocks.size}")
                        continue
                    }
                    if (preparing || receivedContent) throw e

                    if (isContextOverflow(e)) {
                        // 服务端错误给出权威的 messages/completion token。优先用它与同次本地估算做会话级
                        // 校准，一次把历史压到安全区间；解析失败或缺少请求体时才回退旧的减半/清零策略。
                        val report = parseReportedContextTokens(e.message)
                        val localInputTokens = lastBuilt?.inputTokens ?: 0
                        val fixedQuestionPrefixTokens =
                            estimateUserTokens(preparedQuestion) + estimatePrefixTokens(prefix)
                        val ctxTokens = historyContext?.tokens ?: 0
                        DebugLog.log(
                            "store",
                            "overflow retry session=$sessionId code=${e.code} status=${e.status} " +
                                "historyRetries=$historyRetries ctxTokens=$ctxTokens " +
                                "localInput=$localInputTokens " +
                                "serverMessages=${report?.messages} serverCompletion=${report?.completion} " +
                                "outputCap=$maxOutputCap msg=${e.message}",
                        )

                        // 输出预留本身超过降级值且总请求越窗时，先释放 completion 预算（不消耗历史重试）。
                        var outputReduced = false
                        if (report != null &&
                            report.completion > fallbackOutputCap &&
                            report.messages + report.completion > MODEL_WINDOW_TOKENS &&
                            maxOutputCap > fallbackOutputCap
                        ) {
                            maxOutputCap = fallbackOutputCap
                            outputReduced = true
                        }

                        if (ctxTokens > 0 && historyRetries < HISTORY_OVERFLOW_RETRIES) {
                            val fallbackBudget = if (historyRetries + 1 < HISTORY_OVERFLOW_RETRIES) {
                                ctxTokens / 2
                            } else {
                                0
                            }
                            historyBudget = if (report != null && localInputTokens > 0) {
                                calibratedHistoryBudget(
                                    reportedMessagesTokens = report.messages,
                                    localInputTokens = localInputTokens,
                                    safeInputTokens = contextBudget(maxOutputCap).input,
                                    fixedQuestionPrefixTokens = fixedQuestionPrefixTokens,
                                    fallbackHistoryBudget = fallbackBudget,
                                )
                            } else {
                                fallbackBudget
                            }
                            // calibratedHistoryBudget 与减半预算均已是本地 token 口径；
                            // 重置会话倍率，避免 prepare 再除一次历史校准系数。
                            historyScale = 1.0
                            historyRetries++
                            historyContext = null
                            continue
                        }

                        if (outputReduced) continue

                        if (maxOutputCap > fallbackOutputCap) {
                            maxOutputCap = fallbackOutputCap
                            continue
                        }
                        if (!reduceInput) {
                            reduceInput = true
                            continue
                        }
                        throw ApiError(
                            ApiErrorKind.PROTOCOL,
                            Strings.get("replyInputTooLong"),
                            e.status,
                            code = "reply_input_too_long",
                        )
                    }
                    if (getFileErrorCode(e) != null && fileInvalidRetries < FILE_RETRY_LIMIT) {
                        val mentioned = extractFileIds(e.message)
                        val targets = if (mentioned.isNotEmpty()) mentioned else buildSet {
                            preparedQuestion.files.mapNotNullTo(this) { it.serverId }
                            var i = 0
                            while (i + 1 < preparedHistory.size) {
                                val u = preparedHistory[i]
                                val a = preparedHistory[i + 1]
                                if (u is Message.User && isUsableReply(a)) {
                                    u.files.mapNotNullTo(this) { it.serverId }
                                    i++
                                }
                                i++
                            }
                        }
                        if (clearInvalidatedFiles(sessionId, targets)) {
                            delay(backoffDelayMs(fileInvalidRetries++))
                            continue
                        }
                    }
                    val rejectedPos = getRejectedImagePosition(e)
                    if (rejectedPos != null && imageRepairRetries < IMAGE_REPAIR_RETRY_LIMIT && lastBuilt != null) {
                        val rejectedFileId = getRejectedFileIdAtPosition(
                            lastBuilt.messages, rejectedPos.first, rejectedPos.second,
                        )
                        val images = collectContextImages(preparedQuestion, preparedHistory)
                        val targetImg = rejectedFileId?.let { fid -> images.firstOrNull { it.serverId == fid } }
                        val edgeCap = if (images.size >= MANY_IMAGES_COUNT) MANY_IMAGES_MAX_EDGE else MAX_IMAGE_EDGE
                        if (targetImg != null &&
                            !(targetImg.serverImageConverted == true && (targetImg.serverImageMaxEdge ?: Int.MAX_VALUE) <= edgeCap)
                        ) {
                            val repairedMeta = try {
                                uploadAttachmentWithPrep(key, targetImg, maxEdge = edgeCap, forceConversion = true)
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                null
                            }
                            if (repairedMeta != null) {
                                saveUploadedFiles(sessionId, mapOf(targetImg.id to repairedMeta))
                                imageRepairRetries++
                                continue
                            }
                        }
                    }
                    if (isTransientRetryableError(e) && transientRetries < TRANSIENT_RETRY_LIMIT) {
                        DebugLog.log("store", "streamReply transient retry #${transientRetries + 1} session=$sessionId scenario=$activeScenario kind=${e.kind}")
                        delay(backoffDelayMs(transientRetries++, retryAfterSec = e.retryAfterSec))
                        continue
                    }
                    throw e
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            reply = settleReply(reply, ReplyStatus.STOPPED)
            throw e
        } catch (e: ApiError) {
            // 用户按停止 / 服务端断流属于正常路径（下方即按 stopped 结算），
            // 不打 EXCEPTION，否则崩溃取证缓冲里全是这种假异常。
            if (e.kind != ApiErrorKind.INTERRUPTED) DebugLog.exception("store", e)
            DebugLog.log(
                "store",
                "settle error session=$sessionId kind=${e.kind} code=${e.code} status=${e.status} " +
                    "blocks=${reply.blocks.size}",
            )
            reply = when {
                e.kind == ApiErrorKind.INTERRUPTED && reply.stopReason != null ->
                    settleReply(reply, ReplyStatus.DONE)
                // ref: a dropped stream with partial content settles 'stopped'
                // silently (no error notice), keeping the action row.
                e.kind == ApiErrorKind.INTERRUPTED && reply.blocks.isNotEmpty() ->
                    settleReply(reply, ReplyStatus.STOPPED)
                e.code == "reply_input_too_long" ->
                    settleReply(reply, ReplyStatus.ERROR, ReplyError("too_long", e.message ?: "", e.status))
                else -> {
                    val errorKind = when {
                        isUnauthorizedError(e) -> "unauthorized"
                        isInsufficientBalanceError(e) -> "insufficient_balance"
                        else -> e.kind.name.lowercase()
                    }
                    settleReply(reply, ReplyStatus.ERROR, ReplyError(errorKind, e.message ?: "", e.status))
                }
            }
        } catch (e: Exception) {
            DebugLog.exception("store", e)
            // 用户按停止取消 socket：抛出的 SocketException 应记为 stopped 而非错误
            if (!currentCoroutineContext().isActive) {
                reply = settleReply(reply, ReplyStatus.STOPPED)
                throw kotlinx.coroutines.CancellationException("stopped").initCause(e)
            }
            reply = settleReply(reply, ReplyStatus.ERROR, ReplyError("protocol", e.message ?: e.toString()))
        } finally {
            titleSessions.remove(sessionId)
            withContext(kotlinx.coroutines.NonCancellable) {
                // 终态在同一把锁内落定，保证排在最后一次 flush 之后，杜绝在途旧帧回写覆盖。
                flushMutex.withLock { updateReplySync(sessionId, reply) }
            }
            val firstThinkMs = if (firstThinkAt > 0) firstThinkAt.toString() + "ms" else "-"
            val firstTextMs = if (firstTextAt > 0) firstTextAt.toString() + "ms" else "-"
            DebugLog.log(
                "store",
                "streamReply end session=$sessionId status=${reply.status} blocks=${reply.blocks.size} " +
                    "firstThink=$firstThinkMs firstText=$firstTextMs tools=$toolBlocks",
            )
            _streaming.value = _streaming.value - sessionId
            streamJobs.remove(sessionId)
            persist(sessionId)
            if (reply.status == ReplyStatus.DONE) scheduleIdleCompaction(sessionId)
        }
    }

    /**
     * 空闲期上下文压缩：把超出预算的旧轮次归纳成 checkpoint 落盘，供下一次发送直接复用。
     *
     * 摘要请求本身要几秒（96k token 的一批材料）。放在发送路径里做，用户看到的就是
     * "点了发送一直转圈"；放到回答落定后的空闲期，发送时只剩毫秒级准备。
     * 发送开始会取消本任务，被取消的 checkpoint 不会落盘，下一轮重新从同一位置继续。
     */
    private fun scheduleIdleCompaction(sessionId: String) {
        val key = settings.apiKey.value ?: return
        if (key.isEmpty()) return
        compactJobs.remove(sessionId)?.cancel()
        compactJobs[sessionId] = scope.launch(Dispatchers.Default) {
            try {
                if (_streaming.value.contains(sessionId)) return@launch
                val session = _sessionCache.value[sessionId] ?: return@launch
                val history = visibleMessages(session)
                if (history.size < 4) return@launch
                val model = settings.currentModel
                val scale = estimateBranchTokenScale(history, model) ?: 1.0
                val budget = contextBudget(MAX_OUTPUT_TOKENS)
                var requests = 0
                val ctx = prepareHistoryContext(
                    history = history,
                    checkpoints = session.contextCheckpoints,
                    budget = localTokenBudget(budget.input, scale),
                    recentBudget = localTokenBudget(budget.recent, scale),
                    batchBudgetInit = kotlin.math.max(
                        128,
                        localTokenBudget(SUMMARY_BATCH_TOKENS, scale),
                    ),
                    summarize = { input ->
                        if (_streaming.value.contains(sessionId)) {
                            throw kotlinx.coroutines.CancellationException("compaction superseded by send")
                        }
                        if (requests++ >= HISTORY_SUMMARY_LIMIT) throw CompactionAbort()
                        requestContextSummary(key, model, input)
                    },
                    saveCheckpoint = { cp ->
                        updateSession(sessionId) { s ->
                            s.copy(
                                contextCheckpoints = saveContextCheckpoint(s.contextCheckpoints, cp),
                            )
                        }
                        persist(sessionId)
                    },
                )
                DebugLog.log(
                    "store",
                    "idle compact session=$sessionId summary=${ctx.summary?.length ?: 0} " +
                        "tokens=${ctx.tokens} requests=$requests",
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                // 让路或被新的发送取消，正常路径。
            } catch (_: Exception) {
                // 压缩失败不影响任何用户可见状态，下次空闲再试。
            } finally {
                compactJobs.remove(sessionId)
            }
        }
    }

    /** 字段级合并用量：新帧出现且为正的字段覆盖，缺失/0 保留上一帧，避免 message_delta 只带 output 时丢掉 input/cache。 */
    private fun mergeUsage(prev: TokenUsage?, raw: JSONObject?): TokenUsage? {
        if (raw == null) return prev
        fun num(key: String): Int? =
            if (raw.has(key) && !raw.isNull(key)) raw.optInt(key).takeIf { it > 0 } else null
        return mergeTokenUsage(
            prev,
            num("input_tokens"),
            num("output_tokens"),
            num("cache_read_input_tokens"),
            num("cache_creation_input_tokens"),
        )
    }

    private fun applyEvent(
        reply: Message.Assistant,
        type: String,
        payload: JSONObject,
        blockIndexes: MutableMap<Int, Int>,
    ): Message.Assistant {
        val next = if (reply.status == ReplyStatus.STREAMING) reply else reply.copy(status = ReplyStatus.STREAMING)
        val now = System.currentTimeMillis()
        return when (type) {
            "message_start" -> {
                val raw = payload.optJSONObject("message")?.optJSONObject("usage")
                next.copy(usage = mergeUsage(next.usage, raw))
            }
            "content_block_start" -> {
                val index = payload.optInt("index")
                blockIndexes.remove(index)
                val block = payload.optJSONObject("content_block") ?: return next
                val converted = toReplyBlock(block, now)
                if (converted == null) {
                    return if (block.optString("type") == "tool_use") next.copy(prefix = false) else next
                }
                val existingThinking = next.blocks.indexOfLast { it is ReplyBlock.Thinking }
                if (converted is ReplyBlock.Thinking && existingThinking >= 0) {
                    // 续接流（继续生成）复用已有思考块，避免并列出现第二条"正在思考"卡片；
                    // 后续 thinking_delta / signature_delta 仍按索引追加到该块。
                    blockIndexes[index] = existingThinking
                    next
                } else {
                    blockIndexes[index] = next.blocks.size
                    next.copy(blocks = next.blocks + converted)
                }
            }
            "content_block_delta" -> {
                val index = blockIndexes[payload.optInt("index")] ?: return next
                val delta = payload.optJSONObject("delta") ?: return next
                next.copy(blocks = next.blocks.mapIndexed { i, block ->
                    if (i != index) block else when (block) {
                        is ReplyBlock.Text -> when (delta.optString("type")) {
                            // 增量阶段只追加原文，不逐片对累积全文跑清洗正则；
                            // 工程名/多空格清洗统一在 settleReply 落定收口及各渲染/摘要出口一次性完成。
                            "text_delta" ->
                                block.copy(text = block.text + delta.optString("text"))
                            "citations_delta" -> delta.optJSONObject("citation")?.let {
                                block.copy(citations = block.citations + Citation(
                                    url = it.optString("url"),
                                    title = if (it.has("title") && !it.isNull("title")) it.getString("title") else null,
                                    cited_text = it.optString("cited_text"),
                                ))
                            } ?: block
                            else -> block
                        }
                        is ReplyBlock.Thinking -> when (delta.optString("type")) {
                            "thinking_delta" ->
                                block.copy(thinking = block.thinking + delta.optString("thinking"))
                            "signature_delta" -> block.copy(signature = (block.signature ?: "") + delta.optString("signature"))
                            else -> block
                        }
                        else -> block
                    }
                })
            }
            "content_block_stop" -> {
                val index = blockIndexes[payload.optInt("index")] ?: return next
                blockIndexes.remove(payload.optInt("index"))
                next.copy(blocks = next.blocks.mapIndexed { i, block ->
                    if (i == index && block is ReplyBlock.Thinking && block.startedAt != null && block.endedAt == null) {
                        block.copy(endedAt = now)
                    } else block
                })
            }
            "message_delta" -> {
                val delta = payload.optJSONObject("delta")
                next.copy(
                    stopReason = delta?.optString("stop_reason") ?: next.stopReason,
                    usage = mergeUsage(next.usage, payload.optJSONObject("usage")),
                )
            }
            else -> next
        }
    }

    private fun toReplyBlock(block: JSONObject, now: Long): ReplyBlock? = when (block.optString("type")) {
        "text" -> ReplyBlock.Text(stripProjectName(block.optString("text")))
        "thinking" -> ReplyBlock.Thinking(
            thinking = stripProjectName(block.optString("thinking")),
            signature = block.optString("signature").takeIf { block.has("signature") },
            startedAt = now,
        )
        "server_tool_use", "web_search_tool_result", "web_fetch_tool_result" ->
                ReplyBlock.Tool(json.parseToJsonElement(block.toString()).jsonObject)
        else -> null
    }

    private fun settleReply(
        reply: Message.Assistant,
        status: ReplyStatus,
        error: ReplyError? = null,
    ): Message.Assistant {
        val now = System.currentTimeMillis()
        return reply.copy(
            status = status,
            error = error,
            blocks = reply.blocks.flatMap { block ->
                if (reply.stopReason == "refusal" && (block is ReplyBlock.Thinking || block is ReplyBlock.Text)) {
                    emptyList()
                } else when (block) {
                    // 落定收口：对最终文本/思考统一做一次工程名与多空格清洗，替代流式逐片正则。
                    is ReplyBlock.Text -> listOf(block.copy(text = stripProjectName(block.text)))
                    is ReplyBlock.Thinking -> listOf(
                        if (block.startedAt != null && block.endedAt == null)
                            block.copy(endedAt = now, thinking = stripProjectName(block.thinking))
                        else block.copy(thinking = stripProjectName(block.thinking))
                    )
                    is ReplyBlock.Tool -> listOf(block)
                }
            },
        )
    }

    // ---------- 历史导出/导入（官方 App zip 格式 v3） ----------

    /**
     * 导出会话（含全分支树、工具结果与本地图片原件）为官方 v3 zip；
     * [sessionIds] 非空时仅导出所选子集。失败返回 false。
     */
    suspend fun exportArchive(outFile: File, sessionIds: Set<String>? = null): Boolean {
        awaitStartupReady()
        return try {
            val all = _sessionCache.value.values.toList()
            val sessions = if (sessionIds == null) all else all.filter { it.id in sessionIds }
            val selectedIds = sessions.map { it.id }.toSet()
            val pinned = settings.pinnedSessions.value.toSet().filter { it in selectedIds }.toSet()
            FileOutputStream(outFile).use { stream -> writeSessionsArchive(sessions, pinned, stream) }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 使用 ZipFile（支持 STORED + Data Descriptor）从官方导出的 v3 zip 导入历史会话，
     * 恢复完整分支树、工具步骤与 `_files/` 原图，并支持 MERGE 深度树合并 / REPLACE 替换两种模式。
     */
    suspend fun importArchive(
        inputFile: File,
        mode: ArchiveImportMode = ArchiveImportMode.MERGE,
    ): ImportOutcome = withContext(Dispatchers.IO) {
        awaitStartupReady()
        var tmpZip: File? = null
        var bundle: ParsedArchiveBundle? = null
        _importingHistory.value = true
        try {
            val input = FileInputStream(inputFile)
            tmpZip = input.use { copyStreamToTempZip(it, File(Platform.paths.cacheDir)) }
            val parsed = readArchiveZipFile(tmpZip, attachesDir)
            bundle = parsed

            if (mode == ArchiveImportMode.REPLACE) {
                streamJobs.values.forEach { it.cancel() }
                streamJobs.clear()
                titleSessions.clear()
                val newMap = parsed.sessions.associateBy { it.id }
                val keepFiles = parsed.extractedFiles.values.map { it.first }.toHashSet()
                mutex.withLock {
                    indexSaveJob?.cancel()
                    indexEntries.clear()
                    _sessionCache.value = newMap
                    _sessions.value = sortSessions(newMap.values.map { it.toSummary() })
                    _activeId.value = null
                    _drafts.value = emptyMap()
                    _draftAttachments.value = emptyMap()
                }
                cancelAllSaveJobs()
                deleteAllSessionFilesBlocking()
                attachesDir.listFiles()?.forEach { f ->
                    if (f.absolutePath !in keepFiles) f.delete()
                }
                if (legacyCacheAttachesDir.exists()) {
                    legacyCacheAttachesDir.listFiles()?.forEach { it.delete() }
                }
                for (s in newMap.values) {
                    writeSessionSync(s)
                }
                dirtyIds.clear()
                indexSaveJob?.cancel()
                writeIndexBlocking()
                settings.setPinnedSessions(parsed.pinnedIds.filter { it in newMap })
                settings.setSessionOrder(emptyList())
                return@withContext ImportOutcome.Replace(newMap.size)
            }

            // MERGE: 深度树合并
            var added = 0
            var merged = 0
            var unchanged = 0
            val persistedIds = ArrayList<String>()
            val newPinned = LinkedHashSet(settings.pinnedSessions.value)
            val resultMap = LinkedHashMap<String, Session>()
            mutex.withLock {
                resultMap.putAll(_sessionCache.value)
                for (incoming in parsed.sessions) {
                    val existing = resultMap[incoming.id]
                    if (existing == null) {
                        val normalized = incoming.normalized()
                        resultMap[incoming.id] = normalized
                        persistedIds.add(incoming.id)
                        if (incoming.id in parsed.pinnedIds) newPinned.add(incoming.id)
                        added++
                    } else {
                        val res = mergeArchiveSession(existing, incoming)
                        if (res.changed) {
                            resultMap[incoming.id] = res.session
                            persistedIds.add(incoming.id)
                            if (incoming.id in parsed.pinnedIds) newPinned.add(incoming.id)
                            merged++
                        } else {
                            if (incoming.id in parsed.pinnedIds && newPinned.add(incoming.id)) {
                                merged++
                            } else {
                                unchanged++
                            }
                        }
                    }
                }
                _sessionCache.value = resultMap
                _sessions.value = sortSessions(resultMap.values.map { it.toSummary() })
                val validIds = resultMap.keys
                settings.setPinnedSessions(newPinned.filter { it in validIds })
                settings.setSessionOrder(settings.sessionOrder.value.filter { it in validIds })
            }
            for (sid in persistedIds) {
                val s = resultMap[sid] ?: continue
                writeSessionSync(s)
            }
            dirtyIds.clear()
            indexSaveJob?.cancel()
            writeIndexBlocking()
            // 删除合并后未被引用的新解包图片文件
            val livePaths = buildSet {
                resultMap.values.forEach { s ->
                    s.messages.forEach { m ->
                        if (m is Message.User) m.files.mapNotNullTo(this) { it.localPath }
                    }
                }
                _draftAttachments.value.values.forEach { list -> list.forEach { add(it.localPath) } }
            }
            parsed.extractedFiles.values.forEach { (p, _) ->
                if (p !in livePaths && isManagedAttachPath(p)) {
                    try { File(p).delete() } catch (_: Exception) {}
                }
            }
            ImportOutcome.Merge(added = added, merged = merged, unchanged = unchanged)
        } catch (e: ArchiveBackupException) {
            bundle?.extractedFiles?.values?.forEach { (p, _) ->
                if (isManagedAttachPath(p)) try { File(p).delete() } catch (_: Exception) {}
            }
            ImportOutcome.Failure(e.errorKey)
        } catch (_: Exception) {
            bundle?.extractedFiles?.values?.forEach { (p, _) ->
                if (isManagedAttachPath(p)) try { File(p).delete() } catch (_: Exception) {}
            }
            ImportOutcome.Failure("historyImportFailed")
        } finally {
            tmpZip?.delete()
            _importingHistory.value = false
        }
    }
}
