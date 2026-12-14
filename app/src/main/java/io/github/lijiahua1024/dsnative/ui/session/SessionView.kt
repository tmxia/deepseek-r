package io.github.lijiahua1024.dsnative.ui.session

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lijiahua1024.dsnative.api.systemPromptFor
import io.github.lijiahua1024.dsnative.api.estimateRequestInputTokens
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import io.github.lijiahua1024.dsnative.theme.dsPainterResource as painterResource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.*
import io.github.lijiahua1024.dsnative.data.replyText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import io.github.lijiahua1024.dsnative.data.visibleMessageIds
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.theme.softShadow
import io.github.lijiahua1024.dsnative.ui.input.ChatInput
import io.github.lijiahua1024.dsnative.ui.input.VoiceInput
import io.github.lijiahua1024.dsnative.ui.input.VoiceOverlay


private val FENCE_RE = Regex("```")


private const val THINK_TRICKLE_INTERVAL_MS = 28L
private const val THINK_TRICKLE_CHARS_PER_TICK = 2
// 超长正文切段长度：4000 字按 15sp/24sp 排版约 11000px，稳稳低于 Compose 1.7
// Constraints 的 32766px 最小值上限，同时段落足够大，不影响 Markdown 结构连续性。
private const val CHUNK_TARGET_CHARS = 4000

/** 正文壳层派生结果（清洗后文本 + 切段）跨条目缓存。strip 清洗与切块都是只依赖原文的
 *  纯函数，LazyColumn 把条目回收后滚回时可直接复用，避免重复跑清洗正则与逐行切块；
 *  流式正文仍走条目级增量缓存，不进本缓存。 */
/** 正文壳层派生结果（切段）跨条目缓存。切块是只依赖原文的纯函数，LazyColumn 把条目回收后
 *  滚回时可直接复用，避免重复跑清洗正则与逐行切块；流式正文仍走条目级增量缓存，不进本缓存。
 *  只存 chunks：清洗后文本只是切块的中间产物，渲染只逐段消费 chunks，不再留存其重复副本，
 *  同等字符预算下可缓存的条目数翻倍，回收滚回命中率更高。 */
private class ShellDeriveEntry(val chunks: List<String>)
private val shellDeriveCache = object : android.util.LruCache<String, ShellDeriveEntry>(256 * 1024) {
    override fun sizeOf(key: String, value: ShellDeriveEntry): Int {
        var n = 0
        for (c in value.chunks) n += c.length
        return n.coerceAtLeast(1)
    }
}

// 长会话分段加载的每页条数。一页 80 条足够填满两三屏，向上补页时用户几乎感知不到停顿。
private const val HISTORY_PAGE_SIZE = 80

// 思考标题「文字 → 箭头」的光学间距。全角右括号/右引号在 14sp 字身内墨迹居中，
// 右侧自带约 4.5dp 空白（汉字仅约 0.7dp），若统一用同一个 Spacer，
// 「已思考（用时 43 秒）›」看着会比「正在思考 ⌃⌄」更远。这里按末字符扣掉字身留白，
// 保证「文字墨迹 → 箭头」的间距在所有标题文案下完全一致。
private val THINK_ARROW_GAP = 10.dp
private val FULLWIDTH_RIGHT_BEARING = 4.5.dp
private const val FULLWIDTH_RIGHT_CHARS = "）)」』》】］〉｝]}"

/**
 * 视口跟随状态（第一层收敛：替代原先 sticky / pinned 分散布尔）。
 * [Follow] 自动跟随底部：初始定位后贴底，流式增长补差到底；
 * [Held] 用户上滑接管，挂起一切自动滚动，手动回到底部再恢复 [Follow]。
 * 「本轮出正文后锁定视口」由 answerLocked 局部派生，不进入本状态机。
 */
private enum class ViewportMode { Follow, Held }

internal fun thinkArrowGap(title: String): androidx.compose.ui.unit.Dp {
    val last = title.lastOrNull() ?: return THINK_ARROW_GAP
    return if (FULLWIDTH_RIGHT_CHARS.indexOf(last) >= 0) THINK_ARROW_GAP - FULLWIDTH_RIGHT_BEARING
    else THINK_ARROW_GAP
}

/**
 * 消息树拓扑指纹：只取决定列表结构的字段（rootMessageId / id / parentId / selectedChildId），
 * 不含正文、思考、blocks、状态等流式期每帧变化的内容。结构未变时，可见列表与兄弟映射
 * 复用旧实例，避免随每帧新 Session 引用整组重算、带动未变历史气泡被唤醒重组。
 */
internal fun sessionTopoFingerprint(rootMessageId: String?, msgs: List<Message>?): String {
    if (msgs.isNullOrEmpty()) return rootMessageId ?: ""
    val sb = StringBuilder(rootMessageId ?: "")
    for (m in msgs) {
        sb.append('\n').append(m.id).append('|')
            .append(m.parentId).append('|').append(m.selectedChildId)
    }
    return sb.toString()
}

@Composable
fun SessionView(
    settings: SettingsStore,
    chatStore: ChatStore,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit = {},
    coldStartWelcome: Boolean = false,
    greetingIdentity: Any? = null,
    showMenuButton: Boolean = true,
    isWideCollapsed: Boolean = false,
) {
    val c = DsTheme.colors
    val activeId by chatStore.activeId.collectAsStateWithLifecycle()
    val session by chatStore.activeSession.collectAsStateWithLifecycle()
    val streaming by remember(chatStore) {
        chatStore.streaming
    }.collectAsState()
    val outgoingReplyId by remember(chatStore) {
        chatStore.outgoingReplyId
    }.collectAsState()
    val listState = rememberLazyListState()
    // 进入会话的第一帧列表还没定位到底部，直接绘制会先看到内容停在顶部、下一帧再整体跳到底
    // （日志里这类一次性位移最大到 14171px）。定位完成前先把列表设为不可见，避免这记跳变；
    // 定位在同一帧尾完成，用户侧等同于“一进来就在底部”。
    var bottomPositioned by remember(session?.id) { mutableStateOf(false) }
    
    
    val bubbleAnchors = remember { mutableStateMapOf<String, Pair<Int, Int>>() }
    // 折叠还原事件序号与待还原 key：会话级常驻，消息条目回收 / 子树重建都不会打断还原协程。
    var restoreSeq by remember { mutableStateOf(0) }
    var restoreKey by remember { mutableStateOf<String?>(null) }
    // 版本切换刚发生标记：切换前已存锚点，重排后由还原协程回到切换处，阻止末条 id 变化触发回底。
    var versionSwitchPending by remember(session?.id) { mutableStateOf(false) }
    // 版本切换锁定窗：从点击切换到还原协程落锚期间，粘性跟随协程不得回底，
    // 否则回底与回锚两段滚动叠加，视口先被拽到底部再拉回切换处，表现为跳闪。
    var versionSwitchLock by remember(session?.id) { mutableStateOf(false) }
    // 折叠还原飞行窗：代码块 / 用户气泡收起请求到达、到还原协程落锚期间，跟随协程不得
    // 回底或补差贴底，否则回底滚动与锚点回滚争抢，视口被拽到底部。按会话重建，避免
    // 控制器闭包跨会话捕获旧状态引用。
    var restoreInFlight by remember(session?.id) { mutableStateOf(false) }
    val foldController = remember(session?.id) {
        FoldAnchorController(
            save = { k, a -> bubbleAnchors[k] = a },
            peek = { k -> bubbleAnchors[k] },
            requestRestore = { k -> restoreKey = k; restoreSeq++; restoreInFlight = true },
        )
    }
    // 切换回复版本前：记下当前列表锚点并挂起还原请求；重排后还原协程回到切换处，
    // versionSwitchPending 阻止「末条 id 变化」分支把视口拽回底部。
    val onBeforeSwitchVersion: () -> Unit = remember(session?.id) {
        {
            val anchor = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            foldController.save("version", anchor)
            versionSwitchPending = true
            versionSwitchLock = true
            DebugLog.logDebug("versionSwitch", "before anchor=(${anchor.first},${anchor.second}) " +
                "total=${listState.layoutInfo.totalItemsCount} " +
                "vis=${listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index}.." +
                "${listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index}")
            foldController.requestRestore("version")
        }
    }
    var sourcesPanel by remember { mutableStateOf<List<Source>?>(null) }
    
    var billPanel by remember { mutableStateOf<Pair<Message.Assistant, Int>?>(null) }
    
    
    var bubbleMenu by remember { mutableStateOf<Pair<Message.User, androidx.compose.ui.geometry.Rect>?>(null) }
    var assistantMenu by remember { mutableStateOf<Pair<Message.Assistant, androidx.compose.ui.geometry.Rect>?>(null) }
    var feedbackTarget by remember { mutableStateOf<Pair<Message.Assistant, FeedbackSheetVariant>?>(null) }
    var shareSession by remember { mutableStateOf<Session?>(null) }
    
    var previewRequest by remember { mutableStateOf<io.github.lijiahua1024.dsnative.ui.input.PreviewRequest?>(null) }
    val onPreviewRequest: (io.github.lijiahua1024.dsnative.ui.input.PreviewRequest) -> Unit =
        remember { { req -> previewRequest = req } }
    var fullscreen by remember { mutableStateOf<FullscreenContent?>(null) }
    var editTarget by remember { mutableStateOf<Message.User?>(null) }
    // 统一退出编辑：丢弃编辑改动、清编辑目标；清焦收键盘由 ChatInput 在 editing 回落时兜底。
    val exitEdit: () -> Unit = {
        DebugLog.log("edit", "exit id=${editTarget?.id}")
        chatStore.clearDraft(activeId)
        chatStore.clearEditTarget()
        editTarget = null
    }
    DisposableEffect(Unit) {
        onDispose { DebugLog.log("edit", "view dispose id=${editTarget?.id}") }
    }
    var selectTextTarget by remember { mutableStateOf<String?>(null) }
    val rootCtx = LocalContext.current
    val autoRead by settings.autoRead.collectAsStateWithLifecycle()
    val foldThinking by settings.foldThinking.collectAsStateWithLifecycle()


    Column(Modifier.fillMaxSize().background(c.bgBase).statusBarsPadding()) {
    
    
    
    
    Box(Modifier.weight(1f).fillMaxWidth()) {
    CompositionLocalProvider(
        LocalOpenSources provides { sourcesPanel = it },
        LocalFullscreenHost provides { fullscreen = it },
    ) {
    Column(Modifier.fillMaxSize()) {
        
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (showMenuButton) {
                Box(
                    Modifier.size(48.dp).clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenDrawer,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (isWideCollapsed) R.drawable.ic_sidebar_panel else R.drawable.ic_menu),
                        Strings.get("expandSiderbarButton"),
                        tint = c.labelPrimary,
                        modifier = Modifier.size(if (isWideCollapsed) 20.dp else 24.dp),
                    )
                }
            }
            val headerTitle = session?.title?.ifEmpty { Strings.get("untitledChat") } ?: ""
            Text(headerTitle, fontSize = 15.sp, lineHeight = 17.42.sp,
                fontWeight = FontWeight.Medium, color = c.labelPrimary,
                maxLines = 1, modifier = Modifier.weight(1f).padding(start = if (showMenuButton) 10.dp else 16.dp, end = 8.dp),
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val readStatus by io.github.lijiahua1024.dsnative.data.ReadAloud.status.collectAsState()
            val reading = readStatus != io.github.lijiahua1024.dsnative.data.ReadAloud.Status.IDLE
            Box(
                Modifier.size(width = 40.dp, height = 44.dp).toggleable(
                    value = autoRead,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    role = androidx.compose.ui.semantics.Role.Checkbox,
                ) {
                    val next = !autoRead
                    settings.setAutoRead(next)
                    if (!next) io.github.lijiahua1024.dsnative.data.ReadAloud.stop()
                    DsToast.show(Strings.get(if (next) "androidAutoReadEnabled" else "androidAutoReadDisabled"))
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (autoRead || reading) R.drawable.ic_sound else R.drawable.ic_sound_muted),
                    Strings.get("autoRead"), tint = c.labelPrimary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(width = 40.dp, height = 44.dp).clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (!chatStore.tryStartNewChat()) {
                            DsToast.show(Strings.get("androidAlreadyInNewChat"))
                        }
                    },
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_new_chat), Strings.get("newChat"), tint = c.labelPrimary, modifier = Modifier.size(20.dp))
            }
        }

        val msgs = session?.messages
        // 结构指纹：兄弟映射只含不可变 id，拓扑不变时复用旧 Map/List 实例，使未变历史气泡
        // 拿到稳定的兄弟引用。可见路径 id 序列同样按指纹记忆；消息对象仍从最新 messages 解析，
        // 不复用旧 List——流式增长那条消息对象每轮换新，复用旧引用会导致正文不刷新。
        val topoFp = sessionTopoFingerprint(session?.rootMessageId, msgs)
        val visibleIds = remember(topoFp) { session?.let { visibleMessageIds(it) } ?: emptyList() }
        val visible = remember(visibleIds, msgs) {
            val list = msgs ?: return@remember emptyList()
            val byId = list.associateBy { it.id }
            visibleIds.mapNotNull { byId[it] }
        }
        val curVisible by rememberUpdatedState(visible)
        // 进程/Activity 被回收冷启动重建后，内存 editTarget 随组合丢失；按持久化的消息 id
        // 在当前会话全量消息里找回原 User 消息，还原编辑态（草稿本身已从 MMKV 读回）。
        // 找不到说明原消息已被裁剪/删除，清除残留。存活路径下 store 与内存一致，不会重复置位。
        LaunchedEffect(activeId, msgs) {
            if (editTarget != null) return@LaunchedEffect
            val mid = chatStore.editTargetMessageId(activeId) ?: return@LaunchedEffect
            val found = msgs?.firstOrNull { it.id == mid } as? Message.User
            if (found != null) {
                DebugLog.log("edit", "restore id=$mid session=$activeId")
                editTarget = found
            } else {
                chatStore.clearEditTarget()
            }
        }
        // 长会话分段加载：默认只挂载最近 HISTORY_PAGE_SIZE 条，往上游到顶部再补一批。
        // 此前是全量塞进 LazyColumn——虽然只组合可视区，但上千条消息对象连同它们的派生状态
        // 全部常驻，长会话的内存与首帧成本随历史线性上涨。
        var loadedCount by remember(session?.id) { mutableStateOf(HISTORY_PAGE_SIZE) }
        val windowStart = historyWindowStart(visible.size, loadedCount)
        val shown = if (windowStart == 0) visible else visible.subList(windowStart, visible.size)
        val curShown by rememberUpdatedState(shown)
        val siblingIdsByParent = remember(topoFp) {
            val list = msgs ?: return@remember emptyMap()
            val map = HashMap<String?, MutableList<String>>()
            for (m in list) {
                map.getOrPut(m.parentId) { ArrayList(2) }.add(m.id)
            }
            map
        }
        val lastAssistant = visible.lastOrNull() as? Message.Assistant
        var streamingMsgId by remember(activeId) { mutableStateOf<String?>(null) }
        LaunchedEffect(activeId, lastAssistant?.id, lastAssistant?.status, lastAssistant?.stopReason) {
            val msg = lastAssistant
            if (shouldAutoReadOnDone(streamingMsgId == msg?.id, true, msg, autoRead)) {
                val safeMsg = msg!!
                val audioManager = rootCtx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                io.github.lijiahua1024.dsnative.data.ReadAloud.toggle(
                    safeMsg.id,
                    replyText(safeMsg),
                    settings.apiKey.value ?: "",
                    settings.ttsVoice.value,
                    { key -> DsToast.show(Strings.get(key)) },
                    {
                        if (audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) {
                            DsToast.show(Strings.get("readAloudLowVolume"))
                        }
                    },
                )
            }
            streamingMsgId = if (
                msg != null &&
                (msg.status == ReplyStatus.STREAMING || msg.status == ReplyStatus.PENDING)
            ) {
                msg.id
            } else null
        }
        
        DisposableEffect(activeId) {
            PerfMonitor.start()
            onDispose { PerfMonitor.stop() }
        }
        LaunchedEffect(activeId) {
            while (true) {
                kotlinx.coroutines.delay(5000)
                PerfMonitor.snapshot("perf")
                FrameTrace.snapshot()
                if (DebugLog.enabled) {
                    val last = curVisible.lastOrNull()
                    val lastKind = when (last) {
                        is Message.User -> "user"
                        is Message.Assistant -> last.status.name
                        null -> "none"
                    }
                    val onScreen = listState.layoutInfo.visibleItemsInfo.size
                    DebugLog.log("perf", "thread=${curVisible.size} onScreen=$onScreen " +
                        "streaming=${streaming.isNotEmpty()} last=$lastKind")
                }
            }
        }
        LaunchedEffect(activeId, visible.size) {
            if (!DebugLog.enabled) return@LaunchedEffect
            
            
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                var user = 0
                var assistant = 0
                var chars = 0
                var files = 0
                var imgs = 0
                var thinking = 0
                var tool = 0
                var text = 0
                var codeFence = 0
                var tableRow = 0
                var mathBlock = 0
                var mermaid = 0
                for (m in visible) when (m) {
                    is Message.User -> {
                        user++
                        chars += m.content.length
                        files += m.files.size
                        imgs += m.files.count { it.isImage }
                    }
                    is Message.Assistant -> {
                        assistant++
                        chars += replyText(m).length
                        for (b in m.blocks) when (b) {
                            is ReplyBlock.Thinking -> thinking++
                            is ReplyBlock.Tool -> tool++
                            is ReplyBlock.Text -> {
                                text++
                                codeFence += FENCE_RE.findAll(b.text).count()
                                mermaid += if (b.text.contains("```mermaid")) 1 else 0
                                mathBlock += b.text.split("$$").size - 1
                                tableRow += b.text.lineSequence()
                                    .count { it.trimStart().startsWith("|") }
                            }
                        }
                    }
                }
                DebugLog.log("perf", "session=${activeId ?: "new"} msgs=${visible.size} " +
                    "user=$user assistant=$assistant chars=$chars files=$files img=$imgs " +
                    "think=$thinking tool=$tool text=$text code=$codeFence table=$tableRow " +
                    "math=$mathBlock mermaid=$mermaid")
            }
        }
        LaunchedEffect(activeId) {
            var lastLogged = -1
            snapshotFlow {
                val info = listState.layoutInfo
                Triple(
                    info.totalItemsCount,
                    info.visibleItemsInfo.firstOrNull()?.index ?: -1,
                    info.visibleItemsInfo.lastOrNull()?.index ?: -1,
                )
            }.collect { (total, first, last) ->
                kotlinx.coroutines.delay(700)
                if (!DebugLog.enabled) return@collect
                val key = first * 1000 + last
                if (key != lastLogged) {
                    lastLogged = key
                    DebugLog.log("perf", "scroll total=$total visible=$first..$last")
                }
            }
        }
        // 临时定位（验证后撤回）：收/弹键盘前后列表滚动位置与视口尺寸，定性“窗口上移”
        // 是列表被主动滚动，还是仅视口高度变化引起的布局重排。
        val diagIme = WindowInsets.ime
        val diagDensity = LocalDensity.current
        LaunchedEffect(Unit) {
            snapshotFlow {
                val imePx = diagIme.getBottom(diagDensity)
                (imePx > 0) to imePx
            }.collect { (open, imePx) ->
                val i0 = listState.layoutInfo
                DebugLog.log("kbLayout", "open=$open ime=$imePx before idx=${listState.firstVisibleItemIndex} " +
                    "off=${listState.firstVisibleItemScrollOffset} end=${i0.viewportEndOffset} vp=${i0.viewportSize.height}")
                withFrameNanos { }
                withFrameNanos { }
                val i1 = listState.layoutInfo
                DebugLog.log("kbLayout", "open=$open ime=$imePx after  idx=${listState.firstVisibleItemIndex} " +
                    "off=${listState.firstVisibleItemScrollOffset} end=${i1.viewportEndOffset} vp=${i1.viewportSize.height}")
            }
        }
        if (visible.isEmpty()) {
            Welcome(
                Modifier.weight(1f),
                coldStart = coldStartWelcome,
                identity = if (activeId == null) greetingIdentity else activeId,
            )
        } else {
            val scope = rememberCoroutineScope()
            val density = androidx.compose.ui.platform.LocalDensity.current
            val jumpThreshPx = with(density) { 44.8f.dp.toPx() }
            val showJump by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    if (info.totalItemsCount == 0) return@derivedStateOf false
                    val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
                    last.index < info.totalItemsCount - 1 ||
                        (last.offset + last.size - info.viewportEndOffset) > jumpThreshPx
                }
            }
            val curSession by rememberUpdatedState(session)
            val curVisible by rememberUpdatedState(visible)
            val curSessionId = session?.id ?: ""
            // 崩溃现场注入：release 包栈被 R8 混淆，异常本身读不出业务位置，
            // 必须靠这条上下文判断当时在哪个会话、多少消息、是否流式、末条是什么。
            LaunchedEffect(curSessionId, visible.size, streaming) {
                io.github.lijiahua1024.dsnative.data.CrashLog.contextProvider = {
                    runCatching {
                        val last = curVisible.lastOrNull()
                        val kind = when (last) {
                            is Message.User -> "user"
                            is Message.Assistant -> "assistant"
                            else -> "none"
                        }
                        val blocks = (last as? Message.Assistant)?.blocks?.size ?: 0
                        "session=$curSessionId msgs=${curVisible.size} streaming=$streaming " +
                            "last=$kind blocks=$blocks"
                    }.getOrDefault("session=$curSessionId")
                }
            }
            val onUserMenu = remember {
                { m: Message.User, r: androidx.compose.ui.geometry.Rect -> bubbleMenu = m to r }
            }
            val onAssistantMenu = remember {
                { amsg: Message.Assistant, rect: androidx.compose.ui.geometry.Rect -> assistantMenu = amsg to rect }
            }
            val onAssistantFeedback = remember {
                { amsg: Message.Assistant, variant: FeedbackSheetVariant -> feedbackTarget = amsg to variant }
            }
            val onShareCurrent: () -> Unit = remember {
                {
                    curSession?.let { shareSession = it }
                }
            }
            val onOpenBill = remember {
                { amsg: Message.Assistant ->
                    val path = visible
                    val lastUserIdx = path.indexOfLast { it is Message.User }
                    val question = path.getOrNull(lastUserIdx) as? Message.User
                    val history = if (lastUserIdx > 0) path.subList(0, lastUserIdx) else emptyList()
                    val ctxTokens = if (question != null)
                        estimateRequestInputTokens(systemPromptFor(settings.providerId.value, session?.roleId ?: settings.defaultRoleId.value), history, question) else null
                    billPanel = amsg to (ctxTokens ?: 0)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            // 最新一轮判定基准只算一次，避免每个条目组合都整表扫描 visible。
            val lastUserIdx = visible.indexOfLast { it is Message.User }
            // 列表只承载 shown；条目内的一切下标都要换算回 visible 的绝对坐标
            // （最新轮判定、下一条上传回复、是否末条都按绝对下标算，否则补页后会错位）。
            CompositionLocalProvider(LocalFoldAnchor provides foldController) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()
                .graphicsLayer { alpha = if (bottomPositioned) 1f else 0f },
                contentPadding = PaddingValues(bottom = 20.5.dp)) {
                if (windowStart > 0) {
                    item(key = "load-earlier", contentType = "loader") {
                        LoadEarlierRow(
                            remaining = windowStart,
                            onLoad = { loadedCount += HISTORY_PAGE_SIZE },
                        )
                    }
                }
                items(shown.size, key = { shown[it].id }, contentType = { if (shown[it] is Message.User) "user" else "assistant" }) { index ->
                    val absIndex = windowStart + index
                    // 最新一轮：最后一条用户消息及其后所有回复。该轮内容默认展开；更早轮次默认折叠。
                    val isLatestTurn = lastUserIdx >= 0 && absIndex >= lastUserIdx
                    when (val msg = visible[absIndex]) {
                        is Message.User -> {
                            UserBubble(
                                msg = msg,
                                sessionId = curSessionId,
                                // 子回复版本：以本提问消息 id 为父节点的所有助手回复。
                                siblingIds = siblingIdsByParent[msg.id].orEmpty(),
                                uploadReply = visible.getOrNull(absIndex + 1) as? Message.Assistant,
                                chatStore = chatStore,
                                listState = listState,
                                itemIndex = absIndex,
                                anchorMap = bubbleAnchors,
                                onMenu = onUserMenu,
                                onBeforeSwitchVersion = onBeforeSwitchVersion,
                                onPreviewRequest = onPreviewRequest,
                            )
                        }
                        is Message.Assistant -> AssistantView(
                            msg = msg,
                            sessionId = curSessionId,
                            chatStore = chatStore,
                            listState = listState,
                            isLast = absIndex == visible.size - 1,
                            fresh = isLatestTurn,
                            onOpenSettings = onOpenSettings,
                            foldThinking = foldThinking,
                            onOpenMenu = onAssistantMenu,
                            onFeedback = onAssistantFeedback,
                            onShare = onShareCurrent,
                            onOpenBill = onOpenBill,
                        )
                    }
                }
            }
            }
            // 输入框持焦时在列表之上叠一层透明点击区：点正文任意非按钮处先失焦收键盘
            // （编辑态退出编辑）。条目长按 detector 会吞掉 down，冒泡到外层 Box 的 clickable
            // 收不到 tap，故用独立叠层直接接收命中；未持焦时不组合，不挡条目交互与长按菜单。
            val composerFocused by chatStore.composerFocused.collectAsStateWithLifecycle()
            if (composerFocused) {
                Box(
                    Modifier.fillMaxSize().clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {
                        if (editTarget != null) exitEdit() else chatStore.requestClearComposer()
                    }
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showJump,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 15.dp),
            ) {
                val jSrc = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Box(
                    Modifier.size(44.dp)
                        .clickable(jSrc, null) {
                            scope.launch {
                                // 列表只挂载 shown，末条下标直接取当前条目总数，避免全量下标越界。
                                val lastIdx = listState.layoutInfo.totalItemsCount - 1
                                if (lastIdx >= 0) {
                                    // 长会话远距跳转时，animateScrollToItem 内部会先按
                                    // teleport 锚定末条再补动画；末条尚未测量时锚点估算
                                    // 会落在上一条用户气泡，表现为先停在用户气泡、再才到底。
                                    // 先把末条锚到可见区完成测量，再带动画滚到底，
                                    // 第二次调用时末条已可见，不再走 teleport 两段式。
                                    listState.scrollToItem(lastIdx)
                                    listState.animateScrollToItem(lastIdx, Int.MAX_VALUE)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(30.dp)
                            .softShadow(15.dp, blurRadius = 3.dp, offsetY = 0.5.dp,
                                color = Color.Black.copy(alpha = if (c.dark) 0.35f else 0.14f))
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (c.dark) Color(0xFF2C2C2E) else c.bgBase)
                            .border(0.6.dp, c.borderL1, androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            Strings.get("jumpToBottom"),
                            tint = c.labelPrimary,
                            modifier = Modifier.size(14.dp).rotate(90f),
                        )
                    }
                }
            }
            }
            // Sticky-follow per MessageList.tsx: within STICKY_THRESHOLD(40px)
            // of the bottom stays following; scrolling up stops; re-approach
            // resumes. Content growth (streaming) follows. 触发键只取消息数量、
            // 增长标记与是否到底，不把 viewportEndOffset 纳入流：键盘伸缩每帧
            // 改变视口高度时不再强制重滚列表，避免开合动画过程中列表被反复拽跳。
            val stickyPx = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
            // 出正文后把本轮回复条目顶部锚到视口上方一小段：折叠态思考胶囊只占一行，正文首行
            // 紧随其下，避开底部输入框浮层，保证答案首句完整露出。
            val headAnchorPx = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toPx().toInt() }
            // 视口跟随状态：Follow=自动跟随底部；Held=用户上滑接管、挂起自动跟随。
            // 会话切换时复位为 Follow（初始定位后贴底）。
            var viewportMode by remember(session?.id) { mutableStateOf(ViewportMode.Follow) }
            val nearBottom by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    if (info.totalItemsCount == 0) return@derivedStateOf true
                    val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf false
                    last.index == info.totalItemsCount - 1 &&
                        last.offset + last.size - info.viewportEndOffset < stickyPx
                }
            }
            // 会话级常驻还原协程：收起请求到达后等两帧布局落定，回到展开前锚点；
            // 挂在会话级作用域，消息条目被窗口化回收也不会取消协程。
            LaunchedEffect(restoreSeq) {
                if (restoreSeq == 0) return@LaunchedEffect
                val key = restoreKey ?: return@LaunchedEffect
                val a = bubbleAnchors[key]
                DebugLog.logDebug("foldAnchor", "session restore key=$key anchor=$a " +
                    "cur=(${listState.firstVisibleItemIndex},${listState.firstVisibleItemScrollOffset})")
                try {
                    a?.let { (idx, off) -> listState.restorePreExpandAnchor(idx, off) }
                    bubbleAnchors.remove(key)
                    if (key == "version") {
                        versionSwitchLock = false
                        DebugLog.logDebug("versionSwitch", "restore done " +
                            "cur=(${listState.firstVisibleItemIndex},${listState.firstVisibleItemScrollOffset})")
                    }
                } finally {
                    // 无论锚点是否命中都收起飞行锁，避免异常路径下跟随被永久冻结。
                    restoreInFlight = false
                }
            }
            LaunchedEffect(session?.id) {
                var lastPos = 0
                snapshotFlow { listState.firstVisibleItemIndex * 100000 + listState.firstVisibleItemScrollOffset }
                    .collect { pos ->
                        // 贴底恢复 Follow；上滑进入 Held 接管；其余保持当前状态。
                        viewportMode = when {
                            nearBottom -> ViewportMode.Follow
                            pos < lastPos -> ViewportMode.Held
                            else -> viewportMode
                        }
                        lastPos = pos
                    }
            }
            LaunchedEffect(session?.id) {
                var lastSize = -1
                var lastGrowth = -1
                var wasAnswerLocked = false
                snapshotFlow {
                    // 以窗口内的条数为准：列表只挂载 shown，和 visible 全量对不上。
                    val msgs = curShown
                    val last = msgs.lastOrNull() as? Message.Assistant
                    val info = listState.layoutInfo
                    val lastVis = info.visibleItemsInfo.lastOrNull()
                    val atEnd = lastVis != null && info.totalItemsCount > 0 &&
                        lastVis.index == info.totalItemsCount - 1 &&
                        (lastVis.offset + lastVis.size - info.viewportEndOffset) < stickyPx
                    listOf(
                        msgs.size,
                        last?.let { replyGrowthKey(it) } ?: 0,
                        if (atEnd) 1 else 0,
                        // 末条的“下标 + 实测高度”也进快照：手动收起代码块/折叠区只改高度，
                        // 条数与正文文本都不变，不带进来这次变化就发不出，视口不会跟着贴底。
                        lastVis?.let { it.index * 1_000_000 + it.size } ?: -1,
                    )
                }.collect { snap ->
                    val size = snap[0]
                    val growth = snap[1]
                    // 本次是否由内容增长驱动（条数增加或正文/思考/工具块变长）；
                    // 手动展开/收起折叠区只改高度，条数与增长键都不变，记为非增长。
                    val grew = size > lastSize || growth > lastGrowth
                    lastSize = size
                    lastGrowth = growth
                    val msgs = curShown
                    val lastMsg = msgs.lastOrNull() as? Message.Assistant
                    // 本轮是否为用户主动发起（发送 / 重生成 / 编辑重发）。主动轮期间不走 MAX
                    // 贴底回退：思考增长只靠下面的补差跟随，条目拉入窗口由末条 id 效果（E 分支）
                    // 锚定；避免发送瞬间跟随协程抢跑把尚未测量的超长回复整树拉进窗口、再被 E 重定位。
                    val isOutgoingTurn = lastMsg != null && lastMsg.id == outgoingReplyId
                    // 主动轮次一旦开始输出正文答案（非空 Text 块），锁定视口：不再跟随答案
                    // 增长置底，交由用户手动下滑查看后续结果。
                    val answerLocked = isOutgoingTurn &&
                        lastMsg.blocks.any { it is ReplyBlock.Text && it.text.isNotEmpty() }
                    // 出正文沿：思考阶段视口锚在思考区附近，正文刚露头时先把本轮回复上移到
                    // 可读区上部，让答案首句避开底部输入框浮层；只定位一次，随后进入锁定，
                    // 不再跟随后续增长置底。用户已上滑接管（Held）时不强行拉回。
                    if (answerLocked && !wasAnswerLocked && viewportMode == ViewportMode.Follow) {
                        val anchorTopExtra = if (windowStart > 0) 1 else 0
                        val lastUserIdx = curVisible.indexOfLast { it is Message.User }
                        val replyShownIdx = lastUserIdx + 1 - windowStart
                        if (lastUserIdx >= 0 && replyShownIdx in msgs.indices) {
                            withFrameNanos { }
                            withFrameNanos { }
                            listState.scrollToItem(replyShownIdx + anchorTopExtra, headAnchorPx)
                        }
                    }
                    wasAnswerLocked = answerLocked
                    if (viewportMode == ViewportMode.Follow && !answerLocked && size > 0 &&
                        !versionSwitchLock && !restoreInFlight) {
                        val info = listState.layoutInfo
                        // 末条下标一律以列表实际布局的条目数为准：窗口化后顶部可能多一条
                        // 「加载更早」行，用它去和 shown.size 比较会永远差 1，导致每帧都走
                        // 跳转分支（日志里 total=81 却反复 stickyJump last=80），
                        // 收起代码块、流式增长时视口就跟不上底部。
                        val total = info.totalItemsCount
                        val lastVis = info.visibleItemsInfo.lastOrNull()
                        if (lastVis != null && total > 0 && lastVis.index == total - 1) {
                            val overflow = (lastVis.offset + lastVis.size - info.viewportEndOffset) + info.afterContentPadding
                            if (overflow > 2) {
                                listState.dispatchRawDelta(overflow.toFloat())
                            }
                            // 内容变矮（收起代码块/折叠区）不在这里处理：MarkdownBody 自己记了
                            // 展开前的锚点并在收起后还原，这里再强制贴底会和它互相拉扯，
                            // 表现为收起时整块内容跳一下。
                        } else if (!isOutgoingTurn && (nearBottom || grew) && total > 0) {
                            // 非末条且原本贴底、或确有内容增长时才回底。
                            // 用户在历史轮手动展开/收起折叠区属于非增长且不在底部，
                            // 不强制拽回底部；视口交由折叠锚点还原与列表自然锚定处理，
                            // 否则收起后整块会被跳到底部，锚点还原协程也随条目滚出屏被中断。
                            DebugLog.logDebug("versionSwitch", "follow bottom nearBottom=$nearBottom grew=$grew " +
                                "size=$size growth=$growth lock=$versionSwitchLock")
                            listState.scrollToItem(total - 1, Int.MAX_VALUE)
                        }
                    }
                }
            }
            // 末条消息 id 变化（发送 / 重生成 / 进入会话产生新末条）时重新定位。
            // 同一条回复流式增长时 id 不变，不重复触发，由上面的粘性增长跟随接管。
            LaunchedEffect(visible.lastOrNull()?.id) {
                // 用户主动切换回复版本：锚点已在切换前存入还原协程，这里跳过回底，
                // 视口保持在切换处，由还原协程把列表落回切换前位置。
                if (versionSwitchPending) {
                    DebugLog.logDebug("versionSwitch", "lastId effect: pending skip bottom")
                    versionSwitchPending = false
                    bottomPositioned = true
                    return@LaunchedEffect
                }
                val msgs = curShown
                // 顶部有「加载更早」行时，消息整体下移一位，下标要加回这一位。
                val topExtra = if (windowStart > 0) 1 else 0
                // 末条即最近一次主动发起产生的回复，才判定为发送 / 重生成 / 编辑重发；
                // 进入 / 切换历史会话时末条是历史回复，id 不匹配，走回底分支。
                val isOutgoing = visible.lastOrNull()?.id != null &&
                    visible.lastOrNull()?.id == outgoingReplyId
                DebugLog.logDebug("anchor", "lastId=${visible.lastOrNull()?.id} outgoing=$outgoingReplyId " +
                    "isOutgoing=$isOutgoing vis=${curVisible.size} shown=${msgs.size} windowStart=$windowStart")
                if (isOutgoing && msgs.isNotEmpty()) {
                    // 主动发送 / 重生成：进入 Follow，思考窗随内容增长上滚、最新思考停在
                    // 可视区底部附近；一旦本轮开始输出正文答案，跟随协程先把正文开头带入可读
                    // 区再锁定视口，不再把结果跟随置底。折叠状态与锚点还原逻辑不在此改动范围内。
                    viewportMode = ViewportMode.Follow
                    val lastUserIdx = curVisible.indexOfLast { it is Message.User }
                    // 路径上提问气泡的下一条即本轮回复；优先锚定回复项，异常时回退提问项。
                    val replyAbsIdx = lastUserIdx + 1
                    val replyShownIdx = replyAbsIdx - windowStart
                    val questionShownIdx = lastUserIdx - windowStart
                    val targetIdx = when {
                        lastUserIdx >= 0 && replyAbsIdx < curVisible.size && replyShownIdx in msgs.indices -> replyShownIdx
                        lastUserIdx >= 0 && questionShownIdx in msgs.indices -> questionShownIdx
                        else -> -1
                    }
                    DebugLog.logDebug("anchor", "outgoing anchor target=$targetIdx replyShown=$replyShownIdx topExtra=$topExtra")
                    if (targetIdx >= 0) {
                        // 中部裁剪重排后目标条目下标 / 测量可能尚未就绪，先等两帧布局落定再定位，
                        // 否则 scrollToItem 落在旧下标上，视口停在被裁掉的旧内容处。
                        withFrameNanos { }
                        withFrameNanos { }
                        // 初始把思考条目放到视口中下部：顶部留出约三分之一高度给上方提问气泡；
                        // 后续思考增长由粘性跟随把思考窗底部带到可视区底部。
                        val viewportH = listState.layoutInfo.viewportSize.height
                        val initialOffset = if (viewportH > 0) (viewportH * 0.32f).toInt() else 0
                        listState.scrollToItem(targetIdx + topExtra, initialOffset)
                    }
                    // 定位完成后解除首帧透明遮罩，否则列表保持 alpha=0 整屏空白。
                    bottomPositioned = true
                } else {
                    DebugLog.logDebug("anchor", "else bottom msgs=${msgs.size} topExtra=$topExtra")
                    // 进入 / 切换历史会话：回到底部并恢复 Follow；此前 Held 接管状态不再卡住。
                    viewportMode = ViewportMode.Follow
                    if (msgs.isNotEmpty()) {
                        listState.scrollToItem(msgs.size - 1 + topExtra, Int.MAX_VALUE)
                    }
                    bottomPositioned = true
                }
            }
            // 往上游到列表顶部（顶部加载行进入前两条）且还有更早的消息时，自动补一页。
            // 头部插入后 LazyColumn 按 key 把当前可见条钉住，画面不会跳。
            LaunchedEffect(windowStart) {
                if (windowStart <= 0) return@LaunchedEffect
                snapshotFlow { listState.firstVisibleItemIndex }
                    .first { it <= 1 }
                loadedCount += HISTORY_PAGE_SIZE
            }
        }

        // content caveat + input
        ChatInput(
            settings = settings,
            chatStore = chatStore,
            editTarget = editTarget,
            onExitEdit = exitEdit,
            onPreviewRequest = onPreviewRequest,
        )
    }
    }
    // 系统返回键 / 返回手势：这几处浮层原本只能点关闭按钮退出（或点遮罩）。
    // 按声明顺序注册、后注册者优先，所以从最下层开始写，预览放最后。
    // sourcesPanel 的返回在面板内部处理（要带动画），这里不重复注册。
    androidx.activity.compose.BackHandler(enabled = billPanel != null) { billPanel = null }
    androidx.activity.compose.BackHandler(enabled = bubbleMenu != null) { bubbleMenu = null }
    androidx.activity.compose.BackHandler(enabled = assistantMenu != null) { assistantMenu = null }
    // 分享面板、反馈面板、划词浮层自己已有 PredictiveBackHandler（带跟手动效），这里不重复注册。
    androidx.activity.compose.BackHandler(enabled = previewRequest != null) { previewRequest = null }
    sourcesPanel?.let { SearchSourcesPanel(it, numbered = true) { sourcesPanel = null } }
    billPanel?.let { (bmsg, ctxTokens) -> UsageBillPanel(bmsg, ctxTokens) { billPanel = null } }
    val voiceStatus by VoiceInput.status.collectAsState()
    val voiceCanceling by VoiceInput.canceling.collectAsState()
    io.github.lijiahua1024.dsnative.ui.DrawerGestureBlocker(
        sourcesPanel != null || bubbleMenu != null || assistantMenu != null ||
            feedbackTarget != null || shareSession != null || editTarget != null ||
            selectTextTarget != null || billPanel != null ||
            voiceStatus != VoiceInput.Status.IDLE
    )
    if (voiceStatus != VoiceInput.Status.IDLE) {
        VoiceOverlay(canceling = voiceCanceling) { VoiceInput.level() }
    }
    if (session != null) {
        ContentCaveatOverlay(c)
    }
    bubbleMenu?.let { (bmsg, rect) ->
        val density = androidx.compose.ui.platform.LocalDensity.current
        var overlayPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var overlayH by remember { mutableIntStateOf(0) }
        var menuH by remember { mutableIntStateOf(0) }
        val winW = androidx.compose.ui.platform.LocalView.current.width.toFloat()
        val endPad = with(density) { (winW - rect.right - 22f).coerceAtLeast(0f).toDp() }
        val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val marginPx = with(density) { 8.dp.toPx() }
        val topPad = with(density) {
            clampMenuTopPx(rect.top - overlayPos.y + 97f, overlayH, menuH, navBottomPx, marginPx).toDp()
        }
        Box(Modifier.fillMaxSize()
            .onPlaced {
                overlayPos = it.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                overlayH = it.size.height
            }) {
            Box(Modifier.fillMaxSize().clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { bubbleMenu = null })
            // ref .menu: min-width 124px, padding 4px, r12, menu bg + 层叠阴影
            androidx.compose.material3.Surface(
                color = c.menu, shape = RoundedCornerShape(12.dp),
                // ref .menu: box-shadow 0 12px 32px rgba(0,0,0,.08) + 0 0 1px .2
                shadowElevation = 16.dp,
                modifier = Modifier.align(Alignment.TopEnd)
                    .padding(end = endPad)
                    .offset(y = topPad)
                    .width(136.dp)
                    .onPlaced { menuH = it.size.height },
            ) {
                Column(Modifier.padding(4.dp)) {
                    MenuOption(Strings.get("copy"), R.drawable.ic_copy, c.labelPrimary) {
                        val cb = rootCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cb.setPrimaryClip(android.content.ClipData.newPlainText("msg", bmsg.content))
                        DsToast.show(Strings.get("copied"))
                        bubbleMenu = null
                    }
                    if (bmsg.content.isNotEmpty()) {
                        MenuOption(Strings.get("androidSelectText"), R.drawable.ic_select_text, c.labelPrimary) {
                            bubbleMenu = null
                            selectTextTarget = bmsg.content
                        }
                    }
                    MenuOption(Strings.get("androidEditMessage"), R.drawable.ic_edit, c.labelPrimary) {
                        bubbleMenu = null
                        DebugLog.log("edit", "enter id=${bmsg.id}")
                        chatStore.setEditTarget(activeId, bmsg.id)
                        editTarget = bmsg
                    }
                    MenuOption(Strings.get("share"), R.drawable.ic_share, c.labelPrimary) {
                        bubbleMenu = null
                        session?.let { shareSession = it }
                    }
                }
            }
        }
    }
    assistantMenu?.let { (amsg, rect) ->
        val density = androidx.compose.ui.platform.LocalDensity.current
        var overlayPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        var overlayH by remember { mutableIntStateOf(0) }
        var menuH by remember { mutableIntStateOf(0) }
        val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val marginPx = with(density) { 8.dp.toPx() }
        val topPad = with(density) {
            clampMenuTopPx(
                rawTopPx = (rect.top - overlayPos.y + 40f).coerceAtLeast(marginPx),
                containerHeightPx = overlayH,
                menuHeightPx = menuH,
                bottomInsetPx = navBottomPx,
                marginPx = marginPx,
            ).toDp()
        }
        Box(Modifier.fillMaxSize()
            .onPlaced {
                overlayPos = it.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                overlayH = it.size.height
            }) {
            Box(Modifier.fillMaxSize().clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }) { assistantMenu = null })
            Surface(
                color = c.menu,
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 16.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 24.dp)
                    .offset(y = topPad)
                    .width(154.dp)
                    .onPlaced { menuH = it.size.height },
            ) {
                Column(Modifier.padding(4.dp)) {
                    val replyTxt = replyText(amsg)
                    val formattedCopy = formattedAssistantCopyText(amsg)
                    val sid = session?.id ?: ""
                    MenuOption(Strings.get("copy"), R.drawable.ic_copy, c.labelPrimary) {
                        val cb = rootCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cb.setPrimaryClip(android.content.ClipData.newPlainText("reply", formattedCopy))
                        DsToast.show(Strings.get("copied"))
                        assistantMenu = null
                    }
                    if (formattedCopy.isNotEmpty()) {
                        MenuOption(Strings.get("androidSelectText"), R.drawable.ic_select_text, c.labelPrimary) {
                            assistantMenu = null
                            selectTextTarget = formattedCopy
                        }
                    }
                    MenuOption(Strings.get("regenerate"), R.drawable.ic_refresh, c.labelPrimary) {
                        if (sid.isNotEmpty()) chatStore.regenerateReply(sid, amsg.id)
                        assistantMenu = null
                    }
                    MenuOption(
                        Strings.get("like"),
                        if (amsg.reaction == "like") R.drawable.ic_thumb_up_filled else R.drawable.ic_thumb_up,
                        if (amsg.reaction == "like") c.brandText else c.labelPrimary,
                    ) {
                        if (sid.isNotEmpty()) {
                            chatStore.setReplyReaction(sid, amsg.id, if (amsg.reaction == "like") null else "like")
                        }
                        assistantMenu = null
                    }
                    MenuOption(
                        Strings.get("dislike"),
                        if (amsg.reaction == "dislike") R.drawable.ic_thumb_down_filled else R.drawable.ic_thumb_down,
                        if (amsg.reaction == "dislike") c.brandText else c.labelPrimary,
                    ) {
                        assistantMenu = null
                        if (amsg.reaction == "dislike" && sid.isNotEmpty()) {
                            chatStore.setReplyReaction(sid, amsg.id, null)
                        } else {
                            feedbackTarget = amsg to FeedbackSheetVariant.FEEDBACK
                        }
                    }
                    if (replyTxt.isNotEmpty() && amsg.stopReason != "refusal") {
                        MenuOption(Strings.get("ttsPlay"), R.drawable.ic_speaker, c.labelPrimary) {
                            val audioManager = rootCtx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                            ReadAloud.toggle(
                                amsg.id, replyTxt,
                                settings.apiKey.value ?: "", settings.ttsVoice.value,
                                { key -> DsToast.show(Strings.get(key)) },
                                {
                                    if (audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) {
                                        DsToast.show(Strings.get("readAloudLowVolume"))
                                    }
                                },
                            )
                            assistantMenu = null
                        }
                        MenuOption(Strings.get("share"), R.drawable.ic_share, c.labelPrimary) {
                            assistantMenu = null
                            session?.let { shareSession = it }
                        }
                    }
                    MenuOption(Strings.get("report"), R.drawable.ic_flag, c.labelPrimary) {
                        assistantMenu = null
                        feedbackTarget = amsg to FeedbackSheetVariant.REPORT
                    }
                }
            }
        }
    }
    feedbackTarget?.let { (amsg, variant) ->
        val sid = session?.id ?: ""
        MessageFeedbackSheetOverlay(
            variant = variant,
            onClose = { feedbackTarget = null },
            onSubmit = { _, _ ->
                if (variant == FeedbackSheetVariant.FEEDBACK && sid.isNotEmpty()) {
                    chatStore.setReplyReaction(sid, amsg.id, "dislike")
                }
                feedbackTarget = null
                DsToast.show(Strings.get("feedbackSubmitted"))
            },
        )
    }
    shareSession?.let { s ->
        MessageShareOverlay(session = s, onClose = { shareSession = null })
    }
    selectTextTarget?.let { selectedText ->
        TextSelectionOverlay(
            text = selectedText,
            onClose = { selectTextTarget = null },
        )
    }
    previewRequest?.let { req ->
        io.github.lijiahua1024.dsnative.ui.input.ImagePreviewOverlay(
            req,
            onDismiss = { previewRequest = null },
        )
    }
    fullscreen?.let { fs ->
        FullscreenOverlay(fs, onDismiss = { fullscreen = null })
    }
    }
    }
}

@Composable
fun Welcome(modifier: Modifier = Modifier, coldStart: Boolean = false, identity: Any? = null) {
    val c = DsTheme.colors
    val greeting = remember(coldStart, identity) { Strings.welcomeGreeting(coldStart) }
    Column(
        modifier = modifier.fillMaxWidth().offset(y = (-8).dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.whale),
            null,
            tint = c.brandPrimary,
            modifier = Modifier.size(42.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            greeting,
            fontSize = 21.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.Medium,
            color = c.labelPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 225.dp),
        )
    }
}

/** Android toast overlay — ref [data-android] .toast: centered at 50%, r16,
 * bg rgb(32 32 32 / 86%), no border/shadow, 14/22 text */
object DsToast {
    val message = MutableStateFlow<String?>(null)
    fun show(text: String) { message.value = text }
}

@Composable
fun DsToastHost() {
    val text by DsToast.message.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(text) {
        if (text != null) { kotlinx.coroutines.delay(3000); DsToast.message.value = null }
    }
    if (text != null) {
        // ref [data-android] .toast: top 50% translateY(-50%) of the viewport —
        // measured centre = screen-centre + ~31 device px. Our host's Box centres
        // on the main layer (which starts below the status band), so the offset
        // must pull the toast back up to y≈1201.
        // ref Toast.module enter 0.2s ease-in-out: opacity 0->1 + translateY(-8px)
        val enter = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(text) { enter.animateTo(1f, androidx.compose.animation.core.tween(200)) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text!!, fontSize = 14.sp, lineHeight = 22.sp, color = Color(0xFFF7F9FC),
                modifier = Modifier.offset(y = (-11.8).dp)
                    .graphicsLayer { alpha = enter.value; translationY = -8.dp.toPx() * (1f - enter.value) }
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xDB202020))
                    .padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
}

private class CoordsRef(var coords: androidx.compose.ui.layout.LayoutCoordinates? = null)

@Composable
private fun BoxScope.ContentCaveatOverlay(c: io.github.lijiahua1024.dsnative.theme.DsColors) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeInsets = WindowInsets.ime
    val keyboardOpen by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    if (!keyboardOpen) {
        Text(
            Strings.get("androidContentCaveat"),
            fontSize = 11.sp, lineHeight = 16.sp,
            color = c.labelTertiary.copy(alpha = 0.26f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp),
        )
    }
}

@Composable
fun BranchSwitcher(
    sessionId: String,
    siblingIds: List<String>,
    activeMessageId: String?,
    chatStore: ChatStore,
    onBeforeSwitch: () -> Unit = {},
) {
    if (siblingIds.size <= 1) return
    val index = siblingIds.indexOf(activeMessageId).coerceAtLeast(0)
    val activeColor = Color(0xFF8E9094)
    val disabledColor = Color(0xFFD4D4D4)
    Row(Modifier.padding(end = 5.dp).height(32.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = index > 0,
            onClick = { onBeforeSwitch(); chatStore.selectVersion(sessionId, siblingIds[index - 1]) },
            modifier = Modifier.size(28.dp)) {
            Icon(painterResource(R.drawable.ic_chevron_right), null,
                tint = if (index > 0) activeColor else disabledColor,
                modifier = Modifier.size(13.dp).rotate(180f)
                    .semantics { contentDescription = Strings.get("previousMessage") })
        }
        Box(Modifier.semantics {
            contentDescription = Strings.get(
                "messageBranchCount", "index" to index + 1, "total" to siblingIds.size)
        }) {
            Text("${index + 1} / ${siblingIds.size}", fontSize = 13.sp, lineHeight = 16.sp,
                color = activeColor)
        }
        IconButton(enabled = index < siblingIds.size - 1,
            onClick = { onBeforeSwitch(); chatStore.selectVersion(sessionId, siblingIds[index + 1]) },
            modifier = Modifier.size(28.dp)) {
            Icon(painterResource(R.drawable.ic_chevron_right), null,
                tint = if (index < siblingIds.size - 1) activeColor else disabledColor,
                modifier = Modifier.size(13.dp)
                    .semantics { contentDescription = Strings.get("nextMessage") })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun UserBubble(
    msg: Message.User,
    sessionId: String,
    siblingIds: List<String>,
    uploadReply: Message.Assistant?,
    chatStore: ChatStore,
    listState: LazyListState,
    itemIndex: Int,
    anchorMap: MutableMap<String, Pair<Int, Int>>,
    onMenu: (Message.User, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> },
    onBeforeSwitchVersion: () -> Unit = {},
    onPreviewRequest: (io.github.lijiahua1024.dsnative.ui.input.PreviewRequest) -> Unit = {},
) {
    val c = DsTheme.colors
    val coordsRef = remember { CoordsRef() }
    // 长按菜单挂在附件/气泡上弹出消息级「修改/分享」。手势检测器下沉到每个文件项/气泡
    // 自身（combinedClickable），避免外层容器与内层图片 clickable 竞争导致长按被吞掉。
    val openMenu: () -> Unit = {
        val coords = coordsRef.coords
        val rect = if (coords != null && coords.isAttached) {
            val p = coords.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
            androidx.compose.ui.geometry.Rect(
                p.x, p.y, p.x + coords.size.width, p.y + coords.size.height,
            )
        } else androidx.compose.ui.geometry.Rect.Zero
        onMenu(msg, rect)
    }
    Column(Modifier.fillMaxWidth().padding(top = 11.38.dp)) {
        // ref .files: wrap 行右对齐 gap 10px mb 8px；混排文档时缩略图 64px
        if (msg.files.isNotEmpty()) {
            val hasDoc = msg.files.any { !it.isImage }
            val imgSize = if (hasDoc) 64.dp else 120.dp
            // 外层容器只负责记录整行坐标，长按/点击手势在各文件项内部处理。
            Box(
                Modifier
                    .onPlaced { coordsRef.coords = it }
            ) {
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.fillMaxWidth().padding(
                        start = 20.dp,
                        end = 20.dp,
                        bottom = if (msg.content.isNotEmpty()) 12.dp else 0.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    msg.files.forEach { file ->
                        MessageFileView(sessionId, file, uploadReply, imgSize, chatStore, onLongClick = openMenu, onPreviewRequest = onPreviewRequest)
                    }
                }
            }
        }
        if (msg.content.isNotEmpty()) {
            // ref UserMessage: FOLD_LINES=4，按字符宽度估算行数，超过 4 行才显示折叠按钮
            val needsFold = remember(msg.content) { estimateUserBubbleLines(msg.content) > 4 }
            // 折叠默认态与轮次无关：超长气泡（needsFold）初始折叠，短气泡不折叠；
            // 折叠按钮对所有轮次可用，用户可自由展开/收起，手动选择优先并跨重组/回收保留。
            // key 只取消息 id：重发生成全新消息 id，新气泡按自身内容取默认态，不继承旧手动态。
            var collapsed by rememberSaveable(msg.id) { mutableStateOf(needsFold) }
            val foldController = LocalFoldAnchor.current
            // 展开前锚点存会话级 [anchorMap]，收起后的还原协程也挂在会话级常驻作用域：
            // 条目被窗口化回收 / 子树重建都不会打断还原，锚点不随条目丢失。
            // 官方安卓气泡四角等圆角；不再沿用 web 版右下角 4dp 尖角尾。
            val bubbleShape = RoundedCornerShape(22.dp)
            Box(Modifier.fillMaxWidth().padding(start = 48.dp, end = 16.dp)) {
                Column(
                    Modifier.align(Alignment.TopEnd)
                        .clip(bubbleShape)
                        .background(c.bubble),
                ) {
                    Box(
                        Modifier
                            .onPlaced { coordsRef.coords = it }
                            // 仅挂长按检测器弹菜单，不注册 tap 检测器；与折叠按钮 clickable 互不竞争
                            // （对齐 Web：气泡本体只响应长按 contextmenu，折叠按钮 stopPropagation）。
                            .pointerInput(msg.id) {
                                detectTapGestures(onLongPress = { openMenu() })
                            }
                            .padding(horizontal = 14.93.dp, vertical = 10.13.dp),
                    ) {
                        Text(
                            msg.content,
                            fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, color = c.labelPrimary,
                            fontFamily = DsTheme.fontFamily,
                            maxLines = if (needsFold && collapsed) 4 else Int.MAX_VALUE,
                            overflow = TextOverflow.Clip,
                        )
                    }
                    // ref .foldToggle：整行可点、右对齐；白色圆形纯图标按钮，方向随展开态翻转。
                    // 所有轮次均显示按钮，手动展开/收起自由切换，不被最新/历史轮次限制。
                    if (needsFold) {
                        Row(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .shadow(1.5.dp, androidx.compose.foundation.shape.RoundedCornerShape(50))
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                    .background(c.buttonElevatedFill)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        // 当前为折叠态即即将展开：先记录展开前列表锚点，供收起时回滚。
                                        val curIdx = listState.firstVisibleItemIndex
                                        val curOff = listState.firstVisibleItemScrollOffset
                                        val vis = listState.layoutInfo.visibleItemsInfo
                                        val expanding = collapsed
                                        if (expanding) {
                                            anchorMap[msg.id] = curIdx to curOff
                                            DebugLog.logDebug("foldAnchor", "bubble expand idx=$itemIndex " +
                                                "recordAnchor=($curIdx,$curOff) " +
                                                "vis=${vis.firstOrNull()?.index}..${vis.lastOrNull()?.index}")
                                        } else {
                                            DebugLog.logDebug("foldAnchor", "bubble collapse idx=$itemIndex " +
                                                "anchor=${anchorMap[msg.id]} cur=($curIdx,$curOff) " +
                                                "vis=${vis.firstOrNull()?.index}..${vis.lastOrNull()?.index}")
                                            foldController?.requestRestore(msg.id)
                                        }
                                        collapsed = !collapsed
                                    }
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_chevron_down_14), null,
                                    tint = c.labelSecondary,
                                    modifier = Modifier.size(17.dp).rotate(if (collapsed) 0f else 180f),
                                )
                            }
                        }
                    }
                }
            }
        }
        // 回复版本分页器：附着在用户提问气泡旁，不在助手回复操作行内显示。
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            BranchSwitcher(sessionId, siblingIds, msg.selectedChildId, chatStore, onBeforeSwitchVersion)
        }
        Spacer(Modifier.height(10.37.dp))
    }
}

/** ref estimateLineCount：按 360dp 屏宽核算气泡文本可用宽 ≈266dp、字号 15；全角/中日韩按 1em，拉丁/数字/符号按 0.55em 估行。 */
private fun estimateUserBubbleLines(text: String, fontSize: Int = 15): Int {
    val charsPerLine = 266.0 / fontSize
    var lines = 1
    var current = 0.0
    fun isWide(ch: Char): Boolean {
        val cp = ch.code
        return cp in 0x2E80..0x9FFF || cp in 0xF900..0xFDEF ||
            cp in 0x3000..0x303F || cp in 0xFF00..0xFFEF
    }
    for (ch in text) {
        if (ch == '\n') { lines += 1; current = 0.0; continue }
        val width = if (isWide(ch)) 1.0 else 0.55
        if (current + width > charsPerLine) { lines += 1; current = width } else current += width
    }
    return lines
}

/** ref getExtension：大写扩展名。 */
private fun fileExt(name: String) =
    name.substringAfterLast('.', "").uppercase()

/** ref formatSize：<1024 为 "N B"，KB/MB/GB <10 保留一位小数。 */
private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.size - 1) { value /= 1024; unit++ }
    return "${if (value < 10) "%.1f".format(value) else value.toInt()} ${units[unit]}"
}

private fun fileIconRes(ext: String): Int = when {
    ext in setOf("JPG", "JPEG", "PNG", "GIF", "WEBP", "BMP", "SVG", "HEIC", "TIF", "TIFF") ->
        R.drawable.ic_file_image
    ext == "PDF" -> R.drawable.ic_file_pdf
    ext in setOf("XLS", "XLSX", "CSV") -> R.drawable.ic_file_table
    ext in setOf("PPT", "PPTX") -> R.drawable.ic_file_ppt
    else -> R.drawable.ic_file_other
}

/**
 * ref MessageFile：图片显示缩略图（纯图片 120px，混排 64px），其余显示 FileCard。
 * 补传中的卡片显示 spinner，补传失败显示重试图标（retryable）或错误文案。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageFileView(
    sessionId: String,
    file: FileAttachment,
    reply: Message.Assistant?,
    imgSize: androidx.compose.ui.unit.Dp,
    chatStore: ChatStore,
    onLongClick: () -> Unit = {},
    onPreviewRequest: (io.github.lijiahua1024.dsnative.ui.input.PreviewRequest) -> Unit = {},
) {
    val c = DsTheme.colors
    val uploadError = reply?.takeIf { it.error?.kind == "upload" }
    val uploading = file.serverId == null && reply?.status == ReplyStatus.PENDING

    if (file.isImage) {
        // ref Web MessageFile：点击打开预览；长按 contextmenu 冒泡到消息级菜单。
        // Compose 下长按与点击同挂在文件项自身的 combinedClickable 上，避免被外层/内层
        // 另一套 tap 检测器吞掉长按手势。
        Box(Modifier.size(imgSize)
            .clip(RoundedCornerShape(16.dp))
            .background(c.markdownPlaceholder)
            .border(1.dp, if (uploadError != null) c.stateErrorPrimary else c.borderL2,
                RoundedCornerShape(16.dp))
            .combinedClickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = {
                    if (uploadError != null) chatStore.retryUpload(sessionId, uploadError.id)
                    else onPreviewRequest(
                        io.github.lijiahua1024.dsnative.ui.input.PreviewRequest(
                            item = DraftAttachment(file.id, file.name, file.mimeType, file.isImage,
                                file.localPath ?: ""),
                            onConfirmCrop = { cropped ->
                                chatStore.addDraftAttachments(sessionId, listOf(cropped))
                                chatStore.requestFocusComposer()
                            },
                            onDownload = {},
                        )
                    )
                },
                onLongClick = onLongClick)) {
            file.localPath?.let { io.github.lijiahua1024.dsnative.ui.input.orientedThumbFor(it, 320) }
                ?.let { Image(it, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (uploading) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White,
                        strokeWidth = 2.dp)
                }
            } else if (uploadError != null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                        .clickable { chatStore.retryUpload(sessionId, uploadError.id) },
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_refresh), null, tint = Color.White,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    } else {
        // ref FileCard .card：240px min-h64 pad 0/12/0/14 r16 border l2 bg input-major
        Row(Modifier.width(240.dp).defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, if (uploadError != null) c.stateErrorPrimary else c.borderL2,
                RoundedCornerShape(16.dp))
            .background(c.inputMajor)
            .combinedClickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = { if (uploadError != null) chatStore.retryUpload(sessionId, uploadError.id) },
                onLongClick = onLongClick)
            .padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).padding(end = 0.dp), contentAlignment = Alignment.Center) {
                when {
                    uploading -> CircularProgressIndicator(Modifier.size(16.dp),
                        color = c.labelTertiary, strokeWidth = 2.dp)
                    uploadError != null -> Icon(painterResource(R.drawable.ic_refresh), null,
                        tint = c.labelSecondary, modifier = Modifier.size(18.dp))
                    else -> Icon(painterResource(fileIconRes(fileExt(file.name))), null,
                        tint = Color.Unspecified, modifier = Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(file.name, fontSize = 14.sp, lineHeight = 22.sp,
                    fontWeight = FontWeight.W400, color = c.labelPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        uploading -> Strings.get("uploadFileStatusUploading")
                        uploadError != null -> Strings.get("uploadFileStatusFailed")
                        else -> listOf(fileExt(file.name), formatFileSize(file.size))
                            .filter { it.isNotEmpty() }.joinToString(" ")
                    },
                    fontSize = 12.sp, lineHeight = 18.sp,
                    color = if (uploadError != null) c.stateErrorPrimary else c.labelTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MenuOption(label: String, icon: Int, tint: Color, onClick: () -> Unit) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bgColor = if (isPressed) {
        if (DsTheme.colors.dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)
    } else {
        Color.Transparent
    }

    Row(
        Modifier
            .fillMaxWidth() // 🌟 撑满整行
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor) // 极淡背景色
            .clickable(
                interactionSource = interactionSource,
                indication = null, // 关水波纹
                onClick = onClick
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 14.sp, lineHeight = 24.sp, color = tint)
    }
}

@Composable
fun WaitingDots() {
    val c = DsTheme.colors
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "waiting")
    Row(
        Modifier.height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (index in 0..2) {
            val alpha by transition.animateFloat(
                initialValue = 0.3f, targetValue = 0.3f, label = "dot$index",
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.keyframes {
                        durationMillis = 900
                        0.3f at 0
                        1.0f at 297   // 33%
                        1.0f at 594   // 66%
                        0.3f at 900
                    },
                    initialStartOffset = androidx.compose.animation.core.StartOffset(index * 100)
                )
            )
            Box(Modifier.size(6.dp).alpha(alpha).background(c.labelDimmed, androidx.compose.foundation.shape.CircleShape))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AssistantView(
    msg: Message.Assistant,
    sessionId: String,
    chatStore: ChatStore,
    listState: LazyListState,
    isLast: Boolean = false,
    fresh: Boolean = false,
    onOpenSettings: () -> Unit = {},
    foldThinking: Boolean = true,
    onOpenMenu: (Message.Assistant, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> },
    onFeedback: (Message.Assistant, FeedbackSheetVariant) -> Unit = { _, _ -> },
    onShare: () -> Unit = {},
    onOpenBill: (Message.Assistant) -> Unit = {},
) {
    val c = DsTheme.colors
    val ctx = LocalContext.current
    val sources = remember(msg.blocks) {
        val t0 = System.nanoTime()
        val r = searchSources(msg.blocks)
        FrameTrace.record("srcSearch", System.nanoTime() - t0)
        r
    }
    // 是否已有非空正文：父层算一次下传给思考块，避免每个思考块各自遍历 blocks；
    // 按 msg（@Immutable 引用）memoize，条目重复重组时不重复遍历 blocks、不重复拼全文跑正则。
    val hasResponse = remember(msg) {
        msg.blocks.any { it is ReplyBlock.Text && it.text.isNotEmpty() }
    }
    val openSources = LocalOpenSources.current
    val hasFinishedReply = remember(msg) {
        // 判空等价于「存在非空正文块」：复用块级扫描，避免为取 isNotEmpty() 拼接整条全文
        // String 再跑 stripProjectName 逐行扫描（长消息组合期一次 25KB 拼接 + 分配，GC 源之一）。
        (msg.status == ReplyStatus.DONE || msg.status == ReplyStatus.STOPPED) &&
            msg.blocks.any { it is ReplyBlock.Text && it.text.isNotBlank() }
    }
    val coordsRef = remember { CoordsRef() }
    // 消息级测量透传包装：内部各块分片套 Guard，整条消息按固有高度完整渲染，不做高度封顶。
    IntrinsicHeightGuard {
    Column(
        Modifier
            .onSizeChanged {
                io.github.lijiahua1024.dsnative.data.FrameTrace.recordHeight(
                    "assistant", it.height, "msg=${msg.id.take(8)} blocks=${msg.blocks.size}")
            }
            .retainHeightWhileStreaming(msg.status == ReplyStatus.STREAMING)
            .fillMaxWidth()
            .padding(start = 24.dp, end = 19.dp)
            .then(
                if (hasFinishedReply) {
                    Modifier
                        .onPlaced { coordsRef.coords = it }
                        // 只挂长按检测器弹菜单：父级不注册 tap 检测器，避免与思考块标题/内容行
                        // 内层 clickable 竞争吞掉点击（对齐 Web：内容区仅响应长按 contextmenu）。
                        .pointerInput(msg.id) {
                            detectTapGestures(
                                onLongPress = {
                                    val rect = coordsRef.coords?.takeIf { it.isAttached }?.boundsInWindow()
                                        ?: androidx.compose.ui.geometry.Rect.Zero
                                    onOpenMenu(msg, rect)
                                },
                            )
                        }
                } else Modifier,
            ),
    ) {
    CompositionLocalProvider(LocalSources provides sources) {
        val mergeCache = remember { MergeShellCache() }
        val merged = mergeAdjacentTextIncremental(mergeCache.merged, mergeCache.blocks, msg.blocks)
        mergeCache.blocks = msg.blocks
        mergeCache.merged = merged
        val markerCache = remember { MarkerShellCache() }
        val renderBlocks = run {
            val t0 = System.nanoTime()
            val r = withCitationMarkersIncremental(markerCache.out, markerCache.blocks, merged, sources)
            markerCache.blocks = merged
            markerCache.out = r
            FrameTrace.record("renderBlocks", System.nanoTime() - t0)
            r
        }
        if (msg.status != ReplyStatus.STREAMING && DebugLog.enabled) {
            fun summ(i: Int, b: ReplyBlock): String = when (b) {
                is ReplyBlock.Text -> "t$i(len=${b.text.length},cite=${b.citations.size},tpl=${b.isTemplate},h=${b.text.take(25)},tail=${b.text.takeLast(25)})"
                is ReplyBlock.Thinking -> "think$i"
                is ReplyBlock.Tool -> "tool$i"
                else -> "?$i"
            }
            DebugLog.logDebug("tailDiag", "msg ${msg.id.take(8)} raw=${msg.blocks.size} " +
                msg.blocks.mapIndexed(::summ).joinToString(" | "))
            DebugLog.logDebug("tailDiag", "msg ${msg.id.take(8)} merged=${renderBlocks.size} " +
                renderBlocks.mapIndexed(::summ).joinToString(" | "))
        }
        // 官方口径：检索/浏览步骤不在正文、也不在思考展开区显示；来源统一由正文末尾的
        // 来源条汇总回看。Tool 块整体跳过，不逐条铺开搜索/浏览过程。
        var prevWasStep = false
        var bi = 0
        while (bi < renderBlocks.size) {
            when (val block = renderBlocks[bi]) {
                is ReplyBlock.Tool -> { bi++; continue }
                is ReplyBlock.Thinking -> ThinkingBlock(
                    block = block,
                    messageId = msg.id,
                    status = msg.status,
                    hasResponse = hasResponse,
                    foldThinking = foldThinking,
                ).also { prevWasStep = true }
                is ReplyBlock.Text -> {
                    AssistantTextBlock(
                        block = block,
                        streaming = msg.status == ReplyStatus.STREAMING,
                        fresh = fresh,
                        listState = listState,
                        anchorPrefix = msg.id,
                        topPadding = prevWasStep,
                    )
                    prevWasStep = false
                }
            }
            bi++
        }
        if (msg.status != ReplyStatus.STREAMING && msg.status != ReplyStatus.ERROR && sources.isNotEmpty()) {
            SourcesSummary(sources) { openSources(sources) }
        }
        when (msg.status) {
            // ref .waiting: three 6px dots fading in a 34px row
            ReplyStatus.PENDING -> WaitingDots()
            ReplyStatus.STREAMING -> if (msg.blocks.isEmpty()) WaitingDots()
            ReplyStatus.ERROR -> {
                // ref .notice: warning icon + 14/22 error text + inline brand action
                val action = when (msg.error?.status) {
                    401 -> "changeApiKey"
                    402 -> "topUp"
                    else -> null
                }
                Row(Modifier.padding(top = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_warning), null, tint = c.stateErrorPrimary,
                        modifier = Modifier.padding(top = 4.dp).size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append(msg.error?.let { errorText(it) } ?: Strings.get("unknownError"))
                        if (action != null) {
                            append(' ')
                            withStyle(
                                androidx.compose.ui.text.SpanStyle(color = c.brandPrimary)) {
                                append(Strings.get(action))
                            }
                        }
                    }, fontSize = 14.sp, lineHeight = 22.sp, color = c.stateErrorPrimary,
                        modifier = Modifier.clickable(action != null) {
                            if (msg.error?.status == 402) {
                                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://platform.deepseek.com/top_up")))
                            } else onOpenSettings()
                        })
                }
                // ref .bottom for an error reply: copy + regenerate icons only
                Row(Modifier.padding(top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    IconButton({
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("reply",
                            msg.error?.let { errorText(it) } ?: Strings.get("unknownError")))
                        DsToast.show(Strings.get("copied"))
                    }, modifier = Modifier.size(32.dp)) {
                        Icon(painterResource(R.drawable.ic_copy), Strings.get("copy"), tint = c.labelTertiary, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.weight(1f))
                IconButton({
                    if (chatStore.canContinueReply(msg)) chatStore.continueReply(sessionId, msg.id)
                    else chatStore.regenerateReply(sessionId, msg.id)
                }, modifier = Modifier.size(32.dp)) {
                        Icon(painterResource(R.drawable.ic_refresh), null, tint = c.labelTertiary, modifier = Modifier.size(17.dp))
                    }
                }
            }
            else -> {}
        }
        if (msg.status == ReplyStatus.DONE || msg.status == ReplyStatus.STOPPED) {
            Row(Modifier.fillMaxWidth().offset(x = (-6).dp).padding(top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                val clipboard = remember(ctx) {
                    ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                }
                val audioManager = remember(ctx) {
                    ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                }
                val iconTint = if (c.dark) c.labelTertiary else Color(0xFF8E9094)
                IconButton({
                    val txt = formattedAssistantCopyText(msg)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("reply", txt))
                    DsToast.show(Strings.get("copied"))
                }, modifier = Modifier.size(32.dp)) {
                    Icon(painterResource(R.drawable.ic_copy), Strings.get("copy"), tint = c.labelTertiary, modifier = Modifier.size(17.dp))
                }
                val liked = msg.reaction == "like"
                val disliked = msg.reaction == "dislike"
                IconButton(
                    onClick = { chatStore.setReplyReaction(sessionId, msg.id, if (liked) null else "like") },
                    modifier = Modifier.size(32.dp).semantics {
                        contentDescription = Strings.get("like")
                    },
                ) {
                    Icon(
                        painterResource(if (liked) R.drawable.ic_thumb_up_filled else R.drawable.ic_thumb_up),
                                Strings.get("like"),
                                tint = if (liked) c.brandText else iconTint,
                                modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = {
                        if (disliked) chatStore.setReplyReaction(sessionId, msg.id, null)
                        else onFeedback(msg, FeedbackSheetVariant.FEEDBACK)
                    },
                    modifier = Modifier.size(32.dp).semantics {
                        contentDescription = Strings.get("dislike")
                    },
                ) {
                    Icon(
                        painterResource(if (disliked) R.drawable.ic_thumb_down_filled else R.drawable.ic_thumb_down),
                        Strings.get("dislike"),
                        tint = if (disliked) c.brandText else iconTint,
                        modifier = Modifier.size(17.dp),
                    )
                }
                run {
                    // ref ReadAloudButton + ReadingBars: loading/playing 竖条动画,
                    // повторный тап по читаемой = стоп (stopReadAloud).
                    val readId by io.github.lijiahua1024.dsnative.data.ReadAloud.messageId.collectAsState()
                    val readStatus by io.github.lijiahua1024.dsnative.data.ReadAloud.status.collectAsState()
                    val reading = readId == msg.id && readStatus !=
                        io.github.lijiahua1024.dsnative.data.ReadAloud.Status.IDLE
                    IconButton({
                        io.github.lijiahua1024.dsnative.data.ReadAloud.toggle(
                            msg.id, replyText(msg),
                            chatStore.settings.apiKey.value ?: "",
                            chatStore.settings.ttsVoice.value,
                            { key -> DsToast.show(Strings.get(key)) },
                            { if (audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) DsToast.show(Strings.get("readAloudLowVolume")) },
                        )
                    }, modifier = Modifier.size(32.dp)) {
                        if (reading) {
                            ReadingBars(readStatus ==
                                io.github.lijiahua1024.dsnative.data.ReadAloud.Status.PLAYING)
                        } else {
                            Icon(painterResource(R.drawable.ic_speaker), Strings.get("ttsPlay"),
                                tint = iconTint, modifier = Modifier.size(17.dp))
                        }
                    }
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_share), Strings.get("share"), tint = iconTint, modifier = Modifier.size(17.dp))
                }
                IconButton(
                    onClick = { onOpenBill(msg) },
                    enabled = msg.usage != null,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_usage_outline_20), Strings.get("usageTitle"),
                        tint = if (msg.usage != null) iconTint else iconTint.copy(alpha = 0.4f),
                        modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton({ chatStore.regenerateReply(sessionId, msg.id) }, modifier = Modifier.size(32.dp)) {
                    Icon(painterResource(R.drawable.ic_refresh), Strings.get("regenerate"), tint = iconTint, modifier = Modifier.size(17.dp))
                }
                }
                // ref .continueButton：outlined s（h32 pill 1px l2 border 14/22 w400），margin-left:auto
                if (isLast && chatStore.canContinueReply(msg)) {
                    Spacer(Modifier.width(8.dp))
                    // 官方 toggleable 按压口径：整体 alpha 0.45、indication=null，不挂灰 ripple。
                    val contSrc = remember { MutableInteractionSource() }
                    val contPressed by contSrc.collectIsPressedAsState()
                    Row(
                        Modifier.height(32.dp).widthIn(min = 58.dp)
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, c.borderL2, RoundedCornerShape(50))
                            .alpha(DsTheme.pressAlpha(contPressed, 0.45f))
                            .clickable(interactionSource = contSrc, indication = null) {
                                chatStore.continueReply(sessionId, msg.id)
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(Strings.get("continueGenerating"), fontSize = 14.sp,
                            lineHeight = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.W400,
                            color = c.labelPrimary)
                    }
                }
            }
        }
    }
    }
    }
}

/** 切段前缀增量缓存：记住上一份清洗后文本与其切段结果，供追加帧复用已闭合前段。 */
private class ChunkShellCache(
    var text: String = "",
    var chunks: List<String> = emptyList()
)

/** 相邻正文合并前缀增量缓存：记住上一份原始块列表与其折叠结果，供追加帧复用前段。 */
private class MergeShellCache(
    var blocks: List<ReplyBlock> = emptyList(),
    var merged: List<ReplyBlock> = emptyList()
)

/** 角标标记前缀增量缓存：记住上一份折叠块列表与其带标记结果，供追加帧复用前段。 */
private class MarkerShellCache(
    var blocks: List<ReplyBlock> = emptyList(),
    var out: List<ReplyBlock> = emptyList()
)

/**
 * 独立的正文块渲染单元。未变的 Text 块保留原引用时，本 Composable 参数相等即可被跳过重组，
 * 不再随整条消息父层重走一遍 remember 取值与切段分发。
 */
@Composable
private fun AssistantTextBlock(
    block: ReplyBlock.Text,
    streaming: Boolean,
    fresh: Boolean,
    listState: LazyListState,
    anchorPrefix: String,
    topPadding: Boolean,
) {
    val recompT0 = System.nanoTime()
    // 超长正文按「段落边界 + 代码围栏」切段渲染：单段高度远低于 Compose 1.7 Constraints 的
    // 32766px 最小值上限，既不会崩也不会被裁掉，也不需要套内层滚动。普通长度正文只有一段，
    // 行为完全不变。block.text 入库时已由 Store/Archive 清洗，此处为幂等兜底。
    // 壳层拆分观测：strip / chunk 只在重算时打点，命中不记；与 textBlockMs、mdBodyRecompMs
    // 并列，把正文块组合成本拆成「清洗正则 / 切分 / 子树组合」三段定位去向。
    val chunks: List<String>
    if (streaming) {
        // 流式正文持续追加：条目级增量缓存复用已闭合前缀，只切块开放尾部。
        val chunkCache = remember { ChunkShellCache() }
        val ct = remember(block.text) {
            val t0 = System.nanoTime()
            val r = stripProjectName(block.text)
            FrameTrace.record("stripProjectNameMs", System.nanoTime() - t0, "len=${block.text.length}")
            r
        }
        val ch = remember(ct) {
            val t0 = System.nanoTime()
            val prev = chunkCache
            val r = chunkMarkdownTextIncremental(prev.chunks, prev.text, ct)
            prev.text = ct
            prev.chunks = r
            FrameTrace.record("chunkMs", System.nanoTime() - t0, "len=${ct.length}")
            r
        }
        chunks = ch
    } else {
        // 历史静态正文：清洗与切块是只依赖原文的纯派生，结果进进程级缓存；条目被 LazyColumn
        // 回收后滚回直接复用，免重复跑清洗正则与逐行切块。
        val hit = synchronized(shellDeriveCache) { shellDeriveCache.get(block.text) }
        if (hit != null) {
            chunks = hit.chunks
        } else {
            val t0s = System.nanoTime()
            val ct = stripProjectName(block.text)
            FrameTrace.record("stripProjectNameMs", System.nanoTime() - t0s, "len=${block.text.length}")
            val t0c = System.nanoTime()
            val ch = chunkMarkdownText(ct)
            FrameTrace.record("chunkMs", System.nanoTime() - t0c, "len=${ct.length}")
            synchronized(shellDeriveCache) { shellDeriveCache.put(block.text, ShellDeriveEntry(ch)) }
            chunks = ch
        }
    }
    chunks.forEachIndexed { index, chunk ->
        MarkdownBody(
            chunk,
            Modifier.padding(top = if (index == 0 && topPadding) 5.dp else 0.dp),
            streaming = streaming,
            // fresh 是「是否最新主动轮」的轮次标记，与切段序号无关：后续段仍属同一主动轮，
            // 否则未达超长阈值的代码块会被当成历史轮默认折叠。段序只用于顶部内边距。
            fresh = fresh,
            listState = listState,
            anchorPrefix = anchorPrefix,
        )
    }
    FrameTrace.record("textBlockMs", System.nanoTime() - recompT0)
}

internal fun clampMenuTopPx(
    rawTopPx: Float,
    containerHeightPx: Int,
    menuHeightPx: Int,
    bottomInsetPx: Float,
    marginPx: Float,
): Float {
    val safeMin = marginPx.coerceAtLeast(0f)
    if (containerHeightPx <= 0 || menuHeightPx <= 0) return rawTopPx.coerceAtLeast(safeMin)
    val safeMax = (containerHeightPx - bottomInsetPx - menuHeightPx - marginPx).coerceAtLeast(safeMin)
    return rawTopPx.coerceIn(safeMin, safeMax)
}

internal fun replyGrowthKey(msg: Message.Assistant): Int =
    msg.blocks.sumOf { block ->
        when (block) {
            is ReplyBlock.Text -> block.text.length
            is ReplyBlock.Thinking -> block.thinking.length
            is ReplyBlock.Tool -> block.payload.toString().length
        }
    } + msg.blocks.size

internal fun thinkingDurationSeconds(
    block: ReplyBlock.Thinking,
    now: Long = System.currentTimeMillis(),
): Long? {
    block.elapsedSeconds?.let { secs ->
        return maxOf(1L, secs)
    }
    val start = block.startedAt ?: return null
    val end = block.endedAt ?: now
    return maxOf(1L, kotlin.math.round((end - start) / 1000.0).toLong())
}

internal fun shouldAutoReadOnDone(
    wasStreaming: Boolean,
    isLast: Boolean,
    msg: Message.Assistant?,
    autoRead: Boolean,
): Boolean {
    if (!wasStreaming || !isLast || !autoRead || msg == null) return false
    if (msg.status != ReplyStatus.DONE || msg.stopReason != "end_turn") return false
    return replyText(msg).isNotBlank()
}

internal fun defaultThinkingExpanded(foldThinking: Boolean, hasResponse: Boolean): Boolean =
    !foldThinking || !hasResponse

@Composable
fun ThinkingBlock(block: ReplyBlock.Thinking, messageId: String, status: ReplyStatus, hasResponse: Boolean, foldThinking: Boolean = true) {
    val recompT0 = System.nanoTime()
    val c = DsTheme.colors
    // override 用 rememberSaveable 双布尔：流式中条目可能被 LazyColumn 回收/重排，
    // 普通 remember 会随之丢失，override 退回 null 后 expanded 又回到默认 true，
    // 表现正是「点了立刻恢复原状 = 没反应」。
    var ovSet by rememberSaveable(messageId) { mutableStateOf(false) }
    var ovVal by rememberSaveable(messageId) { mutableStateOf(false) }
    val override: Boolean? = if (ovSet) ovVal else null
    val expanded = override ?: defaultThinkingExpanded(foldThinking, hasResponse)
    val title = when {
        status == ReplyStatus.STREAMING && !hasResponse -> Strings.get("messageThinking")
        status == ReplyStatus.STOPPED && !hasResponse -> Strings.get("messageThinkStopped")
        else -> {
            val secs = thinkingDurationSeconds(block)
            if (secs == null) Strings.get("thinkingSwitch")
            else Strings.get(if (secs == 1L) "messageThinkDuration" else "messageThinkDurationPlural", "count" to secs)
        }
    }
    // ref ReplyArea.module.css: disclosure grid-rows 0fr->1fr 220ms cubic-bezier(0.2,0,0,1),
    // chevron transform 220ms, .area margin-bottom 5->24px 220ms, steps opacity 160ms
    val discEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val chevDeg by androidx.compose.animation.core.animateFloatAsState(
        if (expanded) 90f else 0f,
        androidx.compose.animation.core.tween(220, easing = discEase), label = "chev")
    val areaPad by androidx.compose.animation.core.animateDpAsState(
        if (expanded) 24.dp else 5.dp,
        androidx.compose.animation.core.tween(220, easing = discEase), label = "areaPad")
    // ref .titleText.shimmer: 流式未出正文时标题文本扫光
    // 1.5s linear infinite（gradient bg-position 100%->0，宽 400%）
    val titleActive = status == ReplyStatus.STREAMING && !hasResponse
    // ref ReplyArea.tsx: previewActive = android && thinking && titleActive（流式未出正文阶段）
    val previewActive = titleActive
    // 预览态是否已由用户点开为全文（previewFull）。与 override 解耦：override 只管整体收缩，
    // previewFull 只管「128dp 预览窗口」是否升级为全文，两者互不覆盖，任何一次点击都只改一个。
    var previewFull by rememberSaveable(messageId) { mutableStateOf(false) }
    var previewOverflow by remember(messageId) { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val previewHeightPx = with(LocalDensity.current) { 128.dp.toPx().toInt() }
    LaunchedEffect(previewActive) { if (!previewActive) previewFull = false }
    // 预览态跟随滚动到最新思考（对齐 Web follow rAF 滚到底）
    LaunchedEffect(block.thinking, previewActive, previewFull, override) {
        if (previewActive && !previewFull && override != false) scrollState.scrollTo(scrollState.maxValue)
    }
    // 思考小步渐进释放（对齐官方 trickle）：store 全文是快速累积的目标值，这里按 tick 逐批
    // 追赶已显示长度，平稳期小步呈现、积压时加速追平；非流式 / 历史消息直接显示全文。
    // 思考全文入库时已清洗，此处幂等兜底；包 remember 避免重组时重复跑累积全文正则。
    val thinkingFull = remember(block.thinking) { stripProjectName(block.thinking) }
    val thinkingStreaming = status == ReplyStatus.STREAMING
    var targetLen by remember(messageId) { mutableStateOf(thinkingFull.length) }
    targetLen = thinkingFull.length
    var revealedLen by remember(messageId) { mutableStateOf(thinkingFull.length) }
    LaunchedEffect(thinkingStreaming, messageId) {
        if (!thinkingStreaming) {
            revealedLen = targetLen
            return@LaunchedEffect
        }
        while (true) {
            kotlinx.coroutines.delay(THINK_TRICKLE_INTERVAL_MS)
            if (revealedLen >= targetLen) continue
            val gap = targetLen - revealedLen
            val step = when {
                gap > 40 -> 6
                gap > 16 -> 4
                else -> THINK_TRICKLE_CHARS_PER_TICK
            }
            revealedLen = minOf(targetLen, revealedLen + step)
        }
    }
    if (revealedLen > targetLen) revealedLen = targetLen
    val visibleThinking = thinkingFull.take(revealedLen.coerceIn(0, targetLen))
    val inPreview = previewActive && expanded && !previewFull
    val titleColor = c.thinkingDot
    val titleStyle = if (titleActive) {
        val shimmer = androidx.compose.animation.core.rememberInfiniteTransition(label = "thinkShimmer")
        val p = shimmer.animateFloat(0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(1500,
                    easing = androidx.compose.animation.core.LinearEasing)),
            label = "thinkShimmerP")
        val dim = titleColor.copy(alpha = 0.15f)
        val w = 320f
        TextStyle(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                0.34f to titleColor, 0.5f to dim, 0.66f to titleColor,
                start = androidx.compose.ui.geometry.Offset(-3f * w * (1f - p.value), 0f),
                end = androidx.compose.ui.geometry.Offset(-3f * w * (1f - p.value) + 4f * w, 0f)),
            fontSize = 14.sp,
        )
    } else {
        TextStyle(color = titleColor, fontSize = 14.sp)
    }
    Column {
        // 点击 = 状态机。思考进行中(previewActive)只在 预览 ↔ 全文 间切换，不写 override；
        // 完全收起/展开仅在非思考阶段（已出正文 / 结束后）生效。
        // 关键修正：不再用 previewOverflow 当点击门控。它由 heightIn(128dp) 内部的 onSizeChanged
        // 回写，而该 Column 自身高度已被父约束钳在 128dp，取值随测量圆整/动画中间帧抖动，
        // 导致同一按钮「有时切全文、有时收起」，表现为时好时坏点不上。
        val onToggle: () -> Unit = {
            when {
                // 思考进行中：预览 ↔ 全文，保持可见，不进入完全收起空白态
                previewActive -> previewFull = !previewFull
                // 非思考阶段：真正的收起，并复位预览升级，下次展开重新从预览开始
                expanded -> {
                    ovSet = true
                    ovVal = false
                    previewFull = false
                }
                // 收起：展开
                else -> {
                    ovSet = true
                    ovVal = true
                    previewFull = false
                }
            }
        }
        val toggle by rememberUpdatedState(onToggle)
        Row(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(messageId) {
                    // 自己实现 tap：按下立即 consume 并锁定该 pointer，容差放宽到 2×touchSlop，
                    // 抬手才切换。避免 detectTapGestures/clickable 在列表轻微位移或重组时把
                    // 手势判成取消，造成「点了没反应」。
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (ch.changedToUpIgnoreConsumed()) {
                                ch.consume()
                                toggle()
                                break
                            }
                            if (!ch.pressed) break
                            if ((ch.position - down.position).getDistance() >
                                viewConfiguration.touchSlop * 2) break
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = titleStyle)
            Spacer(Modifier.width(thinkArrowGap(title)))
            val arrowTint = c.thinkingDot
            when {
                previewActive && expanded && !previewFull -> {
                    // ref .previewIcon：14dp 容器内两个 down chevron；首项 top -4 rotate 180 成 ∧，
                    // 次项 top +4 成 ∨，left 对齐，两箭头尖端在中部相对。
                    Box(Modifier.size(14.dp)) {
                        Icon(painterResource(R.drawable.ic_chevron_down_14), null, tint = arrowTint,
                            modifier = Modifier.align(Alignment.TopStart).size(14.dp)
                                .offset(y = (-4).dp).rotate(180f))
                        Icon(painterResource(R.drawable.ic_chevron_down_14), null, tint = arrowTint,
                            modifier = Modifier.align(Alignment.TopStart).size(14.dp)
                                .offset(y = 4.dp))
                    }
                }
                // 单箭头必须与双箭头同源同几何：ic_chevron_right 与 ic_chevron_down_14 在各自
                // 14dp 视口内的图形留白不同，直接换图标会让「已思考 ›」比「正在思考 ⌃⌄」看起来
                // 更远。这里统一用 down chevron 旋转：展开 chevDeg=90 → 0°(向下)，收起 0 → -90°(向右)。
                else -> Icon(painterResource(R.drawable.ic_chevron_down_14), null, tint = arrowTint,
                    modifier = Modifier.size(14.dp).rotate(chevDeg - 90f))
            }
        }
        AnimatedVisibility(expanded,
            enter = androidx.compose.animation.expandVertically(
                androidx.compose.animation.core.tween(220, easing = discEase))
                + androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(160)),
            exit = androidx.compose.animation.shrinkVertically(
                androidx.compose.animation.core.tween(220, easing = discEase))
                + androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(160))) {
            // 竖线等高背景层：matchParentSize 跟随内容层尺寸（条目高度约束为无限时
            // fillMaxHeight 会退化为 minHeight=0 致竖条不显示）；Canvas 仅左侧画 1dp 竖线，不铺整行。
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 24.dp)) {
                    IntrinsicHeightGuard {
                        Box(
                            Modifier.then(
                                if (inPreview) Modifier.heightIn(max = 128.dp) else Modifier
                            )
                        ) {
                            Column(
                                Modifier
                                    .then(if (inPreview) Modifier.verticalScroll(scrollState) else Modifier)
                                    .onSizeChanged { size -> previewOverflow = size.height > previewHeightPx }
                            ) {
                                Text(
                                    thinkingPlainText(visibleThinking),
                                    fontSize = 13.sp, lineHeight = 20.sp, color = c.thinkingText,
                                    softWrap = true,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                                )
                            }
                            // ref .previewFade：预览超出时底部渐变淡出到会话背景
                            if (inPreview && previewOverflow) {
                                Box(
                                    Modifier.matchParentSize().background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.65f to Color.Transparent,
                                            1f to c.bgBase
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
                androidx.compose.foundation.Canvas(
                    Modifier.matchParentSize().align(Alignment.TopStart)
                ) {
                    val x = 7.5.dp.toPx()
                    val top = 4.dp.toPx()
                    drawLine(
                        color = c.thinkingLine,
                        start = androidx.compose.ui.geometry.Offset(x, top),
                        end = androidx.compose.ui.geometry.Offset(x, size.height - top),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }
        Spacer(Modifier.height(areaPad))
    }
    FrameTrace.record("thinkBlockMs", System.nanoTime() - recompT0)
}

/**
 * 思考正文纯文本平铺：剥离行内反引号与独立围栏行（```），避免 markdown 标记裸露；
 * 文字内容保留，由 Text 软换行自然落排。完整结构化 markdown 渲染待真机布局验证后接入。
 */
private fun thinkingPlainText(raw: String): String {
    if (raw.isEmpty()) return raw
    val lines = raw.lineSequence().map { line ->
        if (line.trimStart().startsWith("```")) {
            ""
        } else {
            // 剥离加粗标记 ** 与行内反引号，避免 markdown 符号裸露；文字内容保留平铺
            line.replace("**", "").replace("`", "")
        }
    }.toList()
    return lines.joinToString("\n").trimEnd()
}

private fun errorText(e: ReplyError): String {
    if (e.kind == "too_long") return Strings.get("replyInputTooLong")
    val key = when (e.status) {
        401, 403 -> "replyInvalidApiKey"
        402 -> "replyInsufficientBalance"
        429 -> "replyRateLimited"
        500, 503 -> "completionServerBusyToast"
        else -> when (e.kind) {
            "stream" -> "replyRefused"
            "network" -> "commonNetworkErrorToast"
            else -> return unknownErrorWithDetail(e)
        }
    }
    return Strings.get(key, "message" to e.message)
}

/** 兜底“未知错误”附带可定位的 kind/status，避免真因被完全隐藏。 */
private fun unknownErrorWithDetail(e: ReplyError): String {
    val base = Strings.get("unknownError")
    val detail = listOfNotNull(
        e.status?.let { "HTTP $it" },
        e.kind.takeIf { it.isNotEmpty() && it != "unknown" },
    )
    return if (detail.isEmpty()) base else "$base（${detail.joinToString("·")}）"
}

/**
 * 超长 Markdown 正文切段：按行累加到 [maxChars] 就切一刀，切口落在代码围栏内时先补 ``` 收尾、
 * 下一段用原围栏行（含语言）重开，保证每一段自身仍是合法 Markdown。
 * 目的：单段排版高度远低于 Compose 1.7 Constraints 的 32766px 最小值上限。
 */
// 分段加载窗口起点：总条数减去已装载条数，不足一页时从 0 开始（即全量）。
internal fun historyWindowStart(total: Int, loaded: Int): Int = (total - loaded).coerceAtLeast(0)

// 顶部分段加载行：还有更早消息时出现的提示条，点击或滚到这里都会补一页。
@Composable
private fun LoadEarlierRow(remaining: Int, onLoad: () -> Unit) {
    val c = DsTheme.colors
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth()
            .padding(top = 3.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .clickable(src, indication = null) { onLoad() }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Text(
                "加载更早的 $remaining 条消息",
                fontSize = 12.sp,
                color = c.labelSecondary,
            )
        }
    }
}

internal fun chunkMarkdownText(text: String, maxChars: Int = CHUNK_TARGET_CHARS): List<String> {
    if (text.length <= maxChars) return listOf(text)
    val out = ArrayList<String>()
    val sb = StringBuilder()
    // 当前开启围栏的标记字符（` 或 ~）；null 表示不在围栏内。
    // 代码围栏是不可分割单元：整体保留在同一段内，不在围栏内部下刀切成多张代码卡片，
    // 也不设超长兜底放开——超长代码由代码块自身折叠 / 展开处理。
    var openFenceCh: Char? = null
    // 表格连续行整体视为不可切分单元：若在表格中部切断，后一块缺表头/分隔行，
    // 单独解析不会被识别为表格，整段退化成裸露 | 竖线的普通段落。
    var inTable = false
    // 用 lineSequence 惰性逐行，避免长正文每帧 split('\n') 一次性建成整份行列表数组。
    for (line in text.lineSequence()) {
        val trimmed = line.trimStart()
        val fenceCh = when {
            trimmed.startsWith("```") -> '`'
            trimmed.startsWith("~~~") -> '~'
            else -> null
        }
        if (fenceCh != null) {
            openFenceCh = if (openFenceCh == null) fenceCh else null
        }
        val isTableLine = trimmed.startsWith("|")
        if (isTableLine) inTable = true
        else if (line.isNotBlank()) inTable = false
        sb.append(line).append('\n')
        // 表格仅在膨胀到阈值 3 倍这种极端情况才兜底放开；代码围栏任何情况下都不在内部下刀。
        val tableOverflow = inTable && sb.length >= maxChars * 3
        if (sb.length >= maxChars && fenceCh == null &&
            openFenceCh == null &&
            (!inTable || tableOverflow)) {
            val piece = sb.toString().trim('\n')
            if (piece.isNotEmpty()) out.add(piece)
            sb.setLength(0)
            inTable = false
        }
    }
    val rest = sb.toString().trim('\n')
    if (rest.isNotEmpty()) out.add(rest)
    return out.ifEmpty { listOf(text) }
}

/**
 * 切段前缀增量缓存：流式正文是纯追加（text + delta），已切出的闭合段边界不受后续追加影响
 * （下刀处围栏已闭合、表格已结束或溢出、长度阈值只增不减）。复用前 n-1 个稳定段，仅对
 * 开放尾部（新文本中前段之后的剩余部分）重新切段。以下任一不满足即回退全量切段兜底：
 * 新文本不是旧文本前缀、历史只有单段、复用段拼接不是新文本前缀。
 * 与全量 [chunkMarkdownText] 输出口径一致，不改变切段边界与围栏/表格保护规则。
 */
internal fun chunkMarkdownTextIncremental(
    prevChunks: List<String>,
    prevText: String,
    newText: String,
    maxChars: Int = CHUNK_TARGET_CHARS
): List<String> {
    if (prevText.isEmpty() || newText.length < prevText.length ||
        !newText.startsWith(prevText) || prevChunks.size <= 1
    ) {
        return chunkMarkdownText(newText, maxChars)
    }
    val stable = prevChunks.subList(0, prevChunks.size - 1)
    val stableJoined = stable.joinToString("\n")
    if (!newText.startsWith(stableJoined)) {
        return chunkMarkdownText(newText, maxChars)
    }
    val tailInput = newText.substring(stableJoined.length).trimStart('\n')
    val tailChunks = chunkMarkdownText(tailInput, maxChars)
    return stable + tailChunks
}
