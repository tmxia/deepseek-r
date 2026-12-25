package io.github.tmxia.deepseekr.ui.input

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.tmxia.deepseekr.theme.dsPainterResource as painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.R
import io.github.tmxia.deepseekr.data.ChatStore
import io.github.tmxia.deepseekr.data.DraftAttachment
import io.github.tmxia.deepseekr.data.DebugLog
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.SettingsStore
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.theme.softShadow
import io.github.tmxia.deepseekr.ui.handCursor
import io.github.tmxia.deepseekr.shared.platform.FileDialogs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val InputCardShape = RoundedCornerShape(24.dp)

// 普通态维持 7 行 / 172dp；编辑消息略放宽到 8 行 / 224dp，超出部分在输入框内部竖向滚动，
// 不再把长代码全部摊开撑高卡片。保持普通字体软折行，未引入等宽字体、横向滚动或代码块预览。
private const val EDIT_FIELD_MAX_LINES = 8
private val EditFieldMaxHeight = 224.dp
private val NormalFieldMaxHeight = 172.dp

internal fun showDisabledSend(
    focused: Boolean,
    voiceMode: Boolean,
    canSend: Boolean,
    isStreaming: Boolean,
): Boolean = false


internal fun canSubmitEditedMessage(
    draft: String,
    files: List<*>,
    isStreaming: Boolean,
): Boolean = !isStreaming && (draft.trim().isNotEmpty() || files.isNotEmpty())






@Composable
fun ChatInput(
    settings: SettingsStore,
    chatStore: ChatStore,
    editTarget: Message.User? = null,
    onExitEdit: () -> Unit = {},
    onPreviewRequest: (io.github.tmxia.deepseekr.ui.input.PreviewRequest) -> Unit = {},
) {
    val c = DsTheme.colors
    val activeId by chatStore.activeId.collectAsState()
    var text by remember(activeId) { mutableStateOf(chatStore.draft(activeId)) }
    LaunchedEffect(chatStore, activeId) {
        chatStore.drafts
            .map { it[activeId] ?: "" }
            .distinctUntilChanged()
            .collect { storeDraft ->
                if (text != storeDraft) text = storeDraft
            }
    }
    var focused by remember { mutableStateOf(false) }
    var focusAt by remember { mutableStateOf(0L) }
    // 常规草稿的焦点由 BasicTextField + FocusRequester 管（requestFocus 取焦、freeFocus 清焦）；
    // 超长草稿切到 AWT 编辑器后，焦点必须直接落在真实编辑控件上，FocusRequester 够不到它。
    val composerFocus = remember { FocusRequester() }
    val awtEditor = remember { mutableStateOf<java.awt.Component?>(null) }
    fun composerRequestFocus() {
        val awt = awtEditor.value
        if (awt != null) {
            awt.requestFocusInWindow()
            return
        }
        composerFocus.requestFocus()
    }
    fun composerClearFocus() {
        val awt = awtEditor.value
        if (awt != null) {
            // AWT 编辑器持有焦点时，Compose 的 freeFocus 既够不到它、requester 也尚未 attach，
            // 直接把窗口焦点交还即可。
            if (awt.isFocusOwner) {
                runCatching {
                    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                        .clearGlobalFocusOwner()
                }
            }
            return
        }
        composerFocus.freeFocus()
    }
    val holdScope = androidx.compose.runtime.rememberCoroutineScope()
    
    
    
    val sendDraftAndHide: (String) -> Unit = { draft ->
        val teardown = runCatching {
            composerClearFocus()
        }.exceptionOrNull()
        if (teardown != null) DebugLog.exception("input", teardown)
        holdScope.launch {
            chatStore.setDraft(activeId, draft)
            val sent = chatStore.sendMessage(activeId)
            if (sent) {
                text = ""
            } else {
                // 启动解码/导入期间发送会被拒绝：保留已输入文本并明确提示，
                // 不能在消息未发出时清空输入框。
                text = draft
                io.github.tmxia.deepseekr.ui.session.DsToast.show(
                    Strings.get("sessionLoading")
                )
            }
        }
    }
    val thinking by settings.thinking.collectAsState()
    val search by settings.search.collectAsState()
    val isStreaming by remember(chatStore, activeId) {
        chatStore.streaming.map { activeId != null && it.contains(activeId) }.distinctUntilChanged()
    }.collectAsState(initial = chatStore.isStreamingSnapshot(activeId))
    val atts by remember(chatStore, activeId) {
        chatStore.draftAttachments.map { it[activeId] ?: emptyList() }.distinctUntilChanged()
    }.collectAsState(initial = chatStore.draftAttachments(activeId))
    
    
    // 一次空白判定供「可发送」与「是否显示图片建议」复用；避免每击键对超长文本各扫一遍 isBlank/isNotBlank。
    val hasText = text.isNotBlank()
    val canSend = (hasText || atts.isNotEmpty()) && !isStreaming
    
    
    val editing = editTarget != null
    LaunchedEffect(editTarget?.id) {
        val t = editTarget ?: return@LaunchedEffect
        chatStore.clearDraft(activeId)
        chatStore.setDraft(activeId, t.content)
        chatStore.addDraftAttachments(activeId, t.files.map { f ->
            DraftAttachment(
                id = f.id, name = f.name, mimeType = f.mimeType,
                isImage = f.isImage, localPath = f.localPath ?: "",
            )
        })
    }
    fun cancelEdit() {
        runCatching { composerClearFocus() }
        chatStore.clearDraft(activeId)
        onExitEdit()
    }

    var wasEditing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing) {
            wasEditing = true
            runCatching { composerRequestFocus() }
                .exceptionOrNull()?.let { DebugLog.exception("input", it) }
            // 重建还原编辑态时原生 View 可能尚未附着，延迟一帧补取一次焦点与键盘。
            kotlinx.coroutines.delay(120)
            if (editing) runCatching { composerRequestFocus() }
                .exceptionOrNull()?.let { DebugLog.exception("input", it) }
        } else if (wasEditing) {
            // 编辑态回落（返回键 / 点正文 / 提交）：统一清焦并收回键盘，避免焦点与软键盘残留。
            wasEditing = false
            runCatching { composerClearFocus() }
                .exceptionOrNull()?.let { DebugLog.exception("input", it) }
        }
    }
    
    fun submitEdit() {
        val t = editTarget ?: return
        val sid = activeId ?: return
        val nextFiles = atts.mapNotNull { d ->
            t.files.firstOrNull { it.id == d.id } ?: run {
                val len = try { java.io.File(d.localPath).length() } catch (_: Exception) { 0L }
                d.toFileAttachment(len)
            }
        }
        runCatching { composerClearFocus() }
        chatStore.editMessage(sid, t.id, text.trim(), nextFiles)
        chatStore.clearDraft(sid)
        onExitEdit()
    }
    var showAttachments by remember { mutableStateOf(false) }
    
    var replaceTarget by remember { mutableStateOf<DraftAttachment?>(null) }

    val inputScope = rememberCoroutineScope()

    // 桌面无运行时媒体权限模型，图库/文件选择入口随 #619 FileChooser 落地；占位恒放行。
    val mediaGranted = true
    val photos by produceState<List<RecentPhoto>>(emptyList(), showAttachments) {
        value = if (showAttachments) queryRecentPhotos() else emptyList()
    }
    val addFiles: (List<String>, Boolean) -> Unit = { paths, focusAfter ->
        inputScope.launch {
            val items = paths.mapNotNull { importToDraft(it) }
            if (items.isNotEmpty()) chatStore.addDraftAttachments(activeId, items)
            if (focusAfter) chatStore.requestFocusComposer()
        }
    }
    // 系统选择器：图片/文档走 FileDialogs 多选打开；替换态（replaceTarget 非空）取首项替换原附件，否则入草稿。
    val pickImages: () -> Unit = {
        inputScope.launch {
            val files = FileDialogs.openMultiple(
                Strings.get("profileChooseAvatar"),
                "png", "jpg", "jpeg", "gif", "webp", "bmp",
            )
            if (files.isEmpty()) {
                chatStore.requestFocusComposer()
                return@launch
            }
            val target = replaceTarget
            replaceTarget = null
            if (target != null) {
                files.firstOrNull()?.let { importToDraft(it.absolutePath) }?.let {
                    chatStore.replaceDraftAttachment(activeId, target.id, it)
                    chatStore.requestFocusComposer()
                }
            } else {
                addFiles(files.map { it.absolutePath }, true)
            }
        }
    }
    val openDocs: () -> Unit = {
        inputScope.launch {
            val files = FileDialogs.openMultiple(Strings.get("historyImport"))
            if (files.isNotEmpty()) addFiles(files.map { it.absolutePath }, true)
        }
    }
    val focusRequests by chatStore.focusComposerRequests.collectAsState()
    // 请求计数流是 StateFlow（带 replay）：输入框重新进入组合（切层/组件重建）时会拿到
    // 历史计数，初始基线不是新事件，不能据此取焦弹键盘。记录已处理基线，仅计数真正
    // 自增后才响应，避免打开历史会话误弹键盘。
    val focusHandled = remember { mutableStateOf(focusRequests) }
    LaunchedEffect(focusRequests) {
        if (focusRequests != focusHandled.value) {
            focusHandled.value = focusRequests
            if (focusRequests > 0) {
                if (VoiceInput.enabled.value) VoiceInput.enabled.value = false
                showAttachments = false
                runCatching { composerRequestFocus() }
                    .exceptionOrNull()?.let { DebugLog.exception("input", it) }
            }
        }
    }
    val clearRequests by chatStore.clearComposerRequests.collectAsState()
    val clearHandled = remember { mutableStateOf(clearRequests) }
    LaunchedEffect(clearRequests) {
        if (clearRequests != clearHandled.value) {
            clearHandled.value = clearRequests
            if (clearRequests > 0) {
                if (VoiceInput.enabled.value) VoiceInput.enabled.value = false
                showAttachments = false
                runCatching { composerClearFocus() }
                    .exceptionOrNull()?.let { DebugLog.exception("input", it) }
            }
        }
    }
    val voiceMode by VoiceInput.enabled.collectAsState()
    val voiceStatus by VoiceInput.status.collectAsState()

    VoiceInput.apiKey = { settings.apiKey.value }
    VoiceInput.onText = { t ->
        sendDraftAndHide(t)
    }
    VoiceInput.onError = { key ->
        io.github.tmxia.deepseekr.ui.session.DsToast.show(Strings.get(key))
    }
    // 桌面无运行时录音权限模型；直接调用占位的 VoiceInput.start()，采集链路随 #619。
    val tryStartVoice = { VoiceInput.start() }

    val cardShape = InputCardShape
    val cardBorder = if (c.dark) Color(0xFF333333) else Color.Black.copy(alpha = 0.055f)
    // 桌面无系统输入法/导航栏 inset，避让内边距置零，保留 windowInsetsPadding 出口不破坏布局链。
    val avoidInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
    Column(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(avoidInsets)
            .padding(bottom = if (showAttachments) 10.dp else 11.dp)
    ) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp)
            
            .alpha(if (voiceStatus != VoiceInput.Status.IDLE) 0f else 1f)
            .softShadow(
                cornerRadius = 24.dp,
                blurRadius = 14.dp,
                offsetY = 5.dp,
                color = if (c.dark) Color.Transparent else Color.Black.copy(alpha = 0.08f),
            )
            .clip(cardShape)
            .background(c.inputMajor)
            .border(0.6.dp, cardBorder, cardShape)
    ) {
        if (editing) {
            val closeSrc = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val closePressed by closeSrc.collectIsPressedAsState()
            Row(
                Modifier.fillMaxWidth()
                    .background(if (c.dark) Color(0xFF2C2C2C) else Color(0xFFF5F5F5))
                    .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    Strings.get("editMessageTitle"),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.labelSecondary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.size(26.dp)
                        .clip(CircleShape)
                        .background(if (c.dark) Color(0xFF3E3E3E) else Color(0xFFE9E9E9), CircleShape)
                        .background(DsTheme.pressTint(closePressed, if (c.dark) Color(0xFF525252) else Color(0xFFDCDCDC)), CircleShape)
                        .semantics { contentDescription = Strings.get("discard") }
                        .handCursor()
                        .clickable(closeSrc, indication = null) { cancelEdit() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        Strings.get("discard"),
                        tint = c.labelPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        DraftAttachmentsRow(
            items = atts,
            showSuggestions = !editing && !hasText && atts.any { it.isImage },
            canSend = canSend,
            onRemove = { chatStore.removeDraftAttachment(activeId, it.id) },
            onPreview = { att ->
                onPreviewRequest(
                    io.github.tmxia.deepseekr.ui.input.PreviewRequest(
                        item = att,
                        onConfirmCrop = { cropped ->
                            chatStore.replaceDraftAttachment(activeId, att.id, cropped)
                            chatStore.requestFocusComposer()
                        },
                        onDownload = {},
                        onReplace = {
                            replaceTarget = att
                            pickImages()
                        },
                        onRemove = { chatStore.removeDraftAttachment(activeId, att.id) },
                    )
                )
            },
            onSuggestion = { s ->
                sendDraftAndHide(s)
            },
        )
        if (voiceMode) {
            Box(
                Modifier.fillMaxWidth().height(48.dp)
                    .drawWithContent {
                        drawContent()
                        drawLine(c.labelPrimary.copy(alpha = 0.06f),
                            Offset(0f, size.height), Offset(size.width, size.height), 0.7.dp.toPx())
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val startY = down.position.y
                            tryStartVoice()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull() ?: break
                                if (VoiceInput.status.value == VoiceInput.Status.RECORDING) {
                                    VoiceInput.canceling.value = startY - ch.position.y >= 72.dp.toPx()
                                }
                                if (!ch.pressed) break
                            }
                            if (VoiceInput.canceling.value) VoiceInput.cancel() else VoiceInput.finish()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    Strings.get(if (voiceStatus == VoiceInput.Status.TRANSCRIBING)
                        "voiceInputCancel" else "androidHoldToTalk"),
                    fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.labelPrimary,
                )
            }
        } else {
        Box(
            Modifier.fillMaxWidth()
                .defaultMinSize(minHeight = 58.dp)
                .padding(start = 17.dp, end = 17.dp, top = 16.dp, bottom = 10.dp)
        ) {
            val fieldHint = Strings.get(if (focused) "androidMessageHint" else "androidHoldHint")
            // 按住说话手势只在草稿为空时挂载；已有文字时不挂指针手势，把鼠标/触摸序列完整
            // 交回输入框，保证拖拽划选、双击选词与复制剪切全选等常规文本选择交互可用。
            val holdToTalkModifier = if (text.isEmpty()) {
                Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val arm = !focused || System.currentTimeMillis() - focusAt < 300
                        if (!arm) return@awaitEachGesture
                        val startY = down.position.y
                        var started = false
                        val timer = holdScope.launch {
                            kotlinx.coroutines.delay(380)
                            tryStartVoice(); started = true
                        }
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: break
                            if (started && VoiceInput.status.value == VoiceInput.Status.RECORDING) {
                                VoiceInput.canceling.value = startY - ch.position.y >= 72.dp.toPx()
                            }
                            if (!ch.pressed) break
                            if (!started && kotlin.math.abs(startY - ch.position.y) > 12.dp.toPx()) break
                        }
                        if (!started) timer.cancel()
                        if (started) {
                            if (VoiceInput.canceling.value) VoiceInput.cancel() else VoiceInput.finish()
                        }
                    }
                }
            } else {
                Modifier
            }
            NativeEditField(
                text = text,
                onValueChange = { text = it; chatStore.setDraft(activeId, it) },
                textColor = c.labelPrimary,
                hint = fieldHint,
                hintColor = c.labelCaption,
                fontFamily = DsTheme.fontFamily,
                focusRequester = composerFocus,
                // 超长草稿的 AWT 内核需要卡片底色（SwingPanel 压在 Compose 之上、透不出卡片）。
                background = c.inputMajor,
                onEditorReady = { awtEditor.value = it },
                maxLines = if (editing) EDIT_FIELD_MAX_LINES else 7,
                onFocusChanged = { hasFocus ->
                    focused = hasFocus
                    chatStore.setComposerFocused(hasFocus)
                    if (hasFocus) {
                        focusAt = System.currentTimeMillis()
                        showAttachments = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = if (editing) EditFieldMaxHeight else NormalFieldMaxHeight)
                    .then(holdToTalkModifier),
            )
            var previousVoiceMode by remember { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(voiceMode) {
                if (previousVoiceMode == true && !voiceMode) {
                    runCatching {
                        composerRequestFocus()
                    }.exceptionOrNull()?.let { DebugLog.exception("input", it) }
                }
                previousVoiceMode = voiceMode
            }
        }
        }
        val togglesScroll = rememberScrollState()
        val needToggleFade by remember { derivedStateOf { togglesScroll.maxValue > 0 } }
        Row(
            Modifier.fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = if (voiceMode) 10.dp else 0.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f)
                    .then(
                        if (!needToggleFade) Modifier else Modifier
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithCache {
                                val fadeLeftW = 16.dp.toPx()
                                val fadeRightW = 20.dp.toPx()
                                val leftBrush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color.Black),
                                    startX = 0f,
                                    endX = fadeLeftW,
                                )
                                val rightBrush = Brush.horizontalGradient(
                                    listOf(Color.Black, Color.Transparent),
                                    startX = size.width - fadeRightW,
                                    endX = size.width,
                                )
                                onDrawWithContent {
                                    drawContent()
                                    val overflow = togglesScroll.maxValue > 0
                                    if (overflow && togglesScroll.value > 1) {
                                        drawRect(
                                            brush = leftBrush,
                                            size = Size(fadeLeftW, size.height),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                                    if (overflow && togglesScroll.value < togglesScroll.maxValue - 1) {
                                        drawRect(
                                            brush = rightBrush,
                                            topLeft = Offset(size.width - fadeRightW, 0f),
                                            size = Size(fadeRightW, size.height),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                                }
                            }
                    )
                    .horizontalScroll(togglesScroll),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                TogglePill(Strings.get("thinkingSwitch"), thinking, { settings.setThinking(!thinking) }, R.drawable.ic_think)
                TogglePill(Strings.get("search"), search, { settings.setSearch(!search) }, R.drawable.ic_globe)
            }
            Spacer(Modifier.width(6.dp))
            val attSrc = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val attPressed by attSrc.collectIsPressedAsState()
            Box(
                Modifier.align(Alignment.CenterVertically).size(32.dp)
                    .handCursor()
                    .clickable(attSrc, null) {
                        if (!showAttachments) {
                            runCatching {
                                composerClearFocus()
                            }.exceptionOrNull()?.let { DebugLog.exception("input", it) }
                        }
                        showAttachments = !showAttachments
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(if (showAttachments) R.drawable.ic_close_circle else R.drawable.ic_add_circle),
                    Strings.get(if (showAttachments) "close" else "uploadFile"),
                    tint = c.labelPrimary,
                    modifier = Modifier.size(22.dp)
                        .clip(CircleShape)
                        .background(DsTheme.pressTint(attPressed, c.interactiveBgHover)))
            }
            Spacer(Modifier.width(6.dp))
            val voiceSrc = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val voicePressed by voiceSrc.collectIsPressedAsState()
            val voiceIcon = if (voiceMode) R.drawable.ic_keyboard_circle else R.drawable.ic_voice_circle
            val voiceDesc = Strings.get(if (voiceMode) "androidSwitchToText" else "voiceInput")
            if (!editing && voiceStatus == VoiceInput.Status.RECORDING) {
                val haloEnter = remember { androidx.compose.animation.core.Animatable(0f) }
                val coreEnter = remember { androidx.compose.animation.core.Animatable(0f) }
                val glyphIn = remember { androidx.compose.animation.core.Animatable(0f) }
                val easeOut = androidx.compose.animation.core.CubicBezierEasing(0f, 0f, 0.58f, 1f)
                val breath = androidx.compose.animation.core.rememberInfiniteTransition(label = "haloBreath")
                val haloS = breath.animateFloat(1f, 1.1f,
                    androidx.compose.animation.core.infiniteRepeatable(
                        androidx.compose.animation.core.tween(1800,
                            easing = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f)),
                        androidx.compose.animation.core.RepeatMode.Reverse,
                        androidx.compose.animation.core.StartOffset(150)), label = "haloS")
                LaunchedEffect(Unit) {
                    haloEnter.animateTo(1f, androidx.compose.animation.core.tween(150, easing = easeOut))
                }
                LaunchedEffect(Unit) {
                    coreEnter.animateTo(1f,
                        androidx.compose.animation.core.tween(200, delayMillis = 140, easing = easeOut))
                }
                LaunchedEffect(Unit) {
                    glyphIn.animateTo(1f,
                        androidx.compose.animation.core.tween(100, delayMillis = 260, easing = easeOut))
                }
                Box(
                    Modifier.align(Alignment.CenterVertically).size(32.dp, 32.dp)
                        .handCursor()
                        .clickable(voiceSrc, null) {
                            VoiceInput.cancel()
                            VoiceInput.enabled.value = !VoiceInput.enabled.value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(30.dp)
                        .graphicsLayer {
                            val s = (0.6f + 0.4f * haloEnter.value) * haloS.value
                            scaleX = s; scaleY = s; alpha = 0.2f * haloEnter.value
                        }
                        .clip(CircleShape).background(c.brandPrimary))
                    Box(Modifier.size(27.dp)
                        .graphicsLayer {
                            val s = 0.6f + 0.4f * coreEnter.value
                            scaleX = s; scaleY = s; alpha = 0.75f * coreEnter.value
                        }
                        .clip(CircleShape).background(c.brandPrimary))
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(voiceIcon), null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                                .graphicsLayer { alpha = glyphIn.value })
                    }
                    Box(Modifier.size(22.dp).align(Alignment.Center)
                        .semantics { contentDescription = voiceDesc }) {}
                }
            } else if (!editing) {
                Box(
                    Modifier.align(Alignment.CenterVertically).size(32.dp, 32.dp)
                        .handCursor()
                        .clickable(voiceSrc, null) {
                            VoiceInput.cancel()
                            VoiceInput.enabled.value = !VoiceInput.enabled.value
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(voiceIcon), voiceDesc,
                        tint = c.labelPrimary,
                        modifier = Modifier.size(22.dp)
                            .clip(CircleShape)
                            .background(DsTheme.pressTint(voicePressed, c.interactiveBgHover)))
                }
            }
            Spacer(Modifier.width(6.dp))
            if (canSend || isStreaming) {
                Box(
                    Modifier.align(Alignment.CenterVertically)
                        .size(32.dp, 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(27.dp).clip(CircleShape)
                            .background(c.buttonPrimaryFill)
                            .handCursor()
                            .clickable {
                                when {
                                    isStreaming -> chatStore.stopReply(activeId!!)
                                    editing -> submitEdit()
                                    else -> sendDraftAndHide(text)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(if (isStreaming) R.drawable.ic_stop else R.drawable.ic_send),
                            Strings.get(if (isStreaming) "stopGenerating" else "send"),
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
    
    AttachmentsPanel(
        open = showAttachments,
        photos = photos,
        selectedPhotoIds = atts.mapNotNull { it.recentPhotoId }.toSet(),
        onPhoto = { photo ->
            val existing = atts.firstOrNull { it.recentPhotoId == photo.id }
            if (existing != null) {
                chatStore.removeDraftAttachment(activeId, existing.id)
            } else {
                inputScope.launch {
                    importToDraft(photo.path, photo.id)?.let {
                        chatStore.addDraftAttachments(activeId, listOf(it))
                    }
                }
            }
        },
        onCamera = {
            showAttachments = false
            // 相机拍摄链路随 #619 接入。
            io.github.tmxia.deepseekr.ui.session.DsToast.show(Strings.get("androidCameraUnavailable"))
        },
        onGallery = {
            showAttachments = false
            pickImages()
        },
        onFiles = {
            showAttachments = false
            openDocs()
        },
        onWeChatFiles = {
            showAttachments = false
            // 桌面无微信包探测与 DocumentsContract 快捷入口，随 #619 接入。
            io.github.tmxia.deepseekr.ui.session.DsToast.show(Strings.get("androidWeChatNotInstalled"))
        },
    )
    }
}

@Composable
internal fun TogglePill(label: String, on: Boolean, onClick: () -> Unit, icon: String) {
    val c = DsTheme.colors
    
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.96f else 1f,
        androidx.compose.animation.core.tween(100), label = "togglePress")
    val pillShape = RoundedCornerShape(16.dp)
    val bg = if (on) c.buttonGhostActiveFill else if (c.dark) c.inputMajor else Color.Transparent
    Row(
        Modifier.height(28.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(pillShape)
            .background(bg)
            .border(1.dp, if (on) c.buttonGhostActiveBorder else c.borderL2, pillShape)
            .handCursor()
            .toggleable(
                value = on,
                interactionSource = src,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Checkbox,
            ) { onClick() }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), null,
            tint = if (on) c.brandText else c.labelPrimary,
            modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = FontWeight.Normal,
            color = if (on) c.brandText else c.labelPrimary,
        )
    }
}
