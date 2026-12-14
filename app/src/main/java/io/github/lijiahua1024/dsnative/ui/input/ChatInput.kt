package io.github.lijiahua1024.dsnative.ui.input

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.annotation.SuppressLint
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import io.github.lijiahua1024.dsnative.theme.dsPainterResource as painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.ChatStore
import io.github.lijiahua1024.dsnative.data.DraftAttachment
import io.github.lijiahua1024.dsnative.data.DebugLog
import io.github.lijiahua1024.dsnative.data.Message
import io.github.lijiahua1024.dsnative.data.SettingsStore
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.theme.softShadow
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






@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun ChatInput(
    settings: SettingsStore,
    chatStore: ChatStore,
    editTarget: Message.User? = null,
    onExitEdit: () -> Unit = {},
    onPreviewRequest: (io.github.lijiahua1024.dsnative.ui.input.PreviewRequest) -> Unit = {},
) {
    val c = DsTheme.colors
    val activeId by chatStore.activeId.collectAsStateWithLifecycle()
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
    val context = LocalContext.current
    val editTextRef = remember { mutableStateOf<android.widget.EditText?>(null) }
    val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
        as android.view.inputmethod.InputMethodManager
    fun composerRequestFocus() {
        val e = editTextRef.value
        e?.requestFocus()
        imm.showSoftInput(e, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }
    fun composerClearFocus(reason: String = "unknown") {
        val e = editTextRef.value
        val stack = Thread.currentThread().stackTrace.drop(3).take(6)
            .joinToString("|") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
        DebugLog.log("input", "clearFocus reason=$reason focused=$focused stack=$stack")
        val activity = context as? android.app.Activity
        // 对齐官方 CustomEditText / fw：先清焦，再隐藏输入法。若先 hide 后 clearFocus，
        // 清焦触发的焦点重分配会把输入法重新挂回，导致键盘收不下去。
        e?.clearFocus()
        val token = e?.rootView?.windowToken
            ?: activity?.window?.decorView?.windowToken
        imm.hideSoftInputFromWindow(token, android.view.inputmethod.InputMethodManager.HIDE_NOT_ALWAYS)
    }
    val holdScope = androidx.compose.runtime.rememberCoroutineScope()
    
    
    
    val sendDraftAndHide: (String) -> Unit = { draft ->
        val teardown = runCatching {
            composerClearFocus("send")
        }.exceptionOrNull()
        if (teardown != null) DebugLog.exception("input", teardown)
        chatStore.setDraft(activeId, draft)
        chatStore.sendMessage(activeId)
        text = ""
    }
    val thinking by settings.thinking.collectAsStateWithLifecycle()
    val search by settings.search.collectAsStateWithLifecycle()
    val isStreaming by remember(chatStore, activeId) {
        chatStore.streaming.map { activeId != null && it.contains(activeId) }.distinctUntilChanged()
    }.collectAsState(initial = chatStore.isStreamingSnapshot(activeId))
    val atts by remember(chatStore, activeId) {
        chatStore.draftAttachments.map { it[activeId] ?: emptyList() }.distinctUntilChanged()
    }.collectAsState(initial = chatStore.draftAttachments(activeId))
    
    
    val canSend = (text.isNotBlank() || atts.isNotEmpty()) && !isStreaming
    
    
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
        runCatching { composerClearFocus("cancelEdit") }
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
            runCatching { composerClearFocus("editExit") }
                .exceptionOrNull()?.let { DebugLog.exception("input", it) }
        }
    }
    
    androidx.activity.compose.BackHandler(enabled = editing) { cancelEdit() }
    fun submitEdit() {
        val t = editTarget ?: return
        val sid = activeId ?: return
        val nextFiles = atts.mapNotNull { d ->
            t.files.firstOrNull { it.id == d.id } ?: run {
                val len = try { java.io.File(d.localPath).length() } catch (_: Exception) { 0L }
                d.toFileAttachment(len)
            }
        }
        runCatching { composerClearFocus("submitEdit") }
        chatStore.editMessage(sid, t.id, text.trim(), nextFiles)
        chatStore.clearDraft(sid)
        onExitEdit()
    }
    var showAttachments by remember { mutableStateOf(false) }
    
    var replaceTarget by remember { mutableStateOf<DraftAttachment?>(null) }
    
    androidx.activity.compose.BackHandler(enabled = showAttachments) {
        showAttachments = false
    }
    val inputScope = rememberCoroutineScope()

    var mediaGranted by remember { mutableStateOf(false) }
    val mediaPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        mediaGranted = grants[android.Manifest.permission.READ_MEDIA_IMAGES] == true ||
            grants[android.Manifest.permission.READ_EXTERNAL_STORAGE] == true ||
            grants[android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
    }
    var askedForPhotos by remember { mutableStateOf(false) }
    LaunchedEffect(showAttachments) {
        if (!showAttachments) return@LaunchedEffect
        val sdk = android.os.Build.VERSION.SDK_INT
        val imagesPerm = if (sdk >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(
            context, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val has = granted(imagesPerm) ||
            (sdk >= 34 && granted(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        if (!has && !askedForPhotos) {
            askedForPhotos = true
            val perms = if (sdk >= 34) arrayOf(
                imagesPerm, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                else arrayOf(imagesPerm)
            mediaPermission.launch(perms)
        } else {
            mediaGranted = has
        }
    }
    val photos by produceState<List<RecentPhoto>>(emptyList(), showAttachments, mediaGranted) {
        value = if (showAttachments && mediaGranted) queryRecentPhotos(context) else emptyList()
    }
    val addFiles: (List<android.net.Uri>, Boolean) -> Unit = { uris, focusAfter ->
        inputScope.launch {
            val items = uris.mapNotNull { importToDraft(context, it) }
            if (items.isNotEmpty()) chatStore.addDraftAttachments(activeId, items)
            if (focusAfter) chatStore.requestFocusComposer()
        }
    }
    val pickImages = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isEmpty()) {
            chatStore.requestFocusComposer()
            return@rememberLauncherForActivityResult
        }
        val target = replaceTarget
        replaceTarget = null
        if (target != null) {
            inputScope.launch {
                uris.firstOrNull()?.let { importToDraft(context, it) }?.let {
                    chatStore.replaceDraftAttachment(activeId, target.id, it)
                }
            }
        } else {
            addFiles(uris, true)
        }
    }
    val openDocs = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) addFiles(uris, false) }
    val openWeChatDocs = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val data = result.data
            val uris = buildList {
                data?.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let(::add)
                }
                if (isEmpty()) data?.data?.let(::add)
            }
            if (uris.isNotEmpty()) addFiles(uris, false)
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
                runCatching { composerClearFocus("blankTap") }
                    .exceptionOrNull()?.let { DebugLog.exception("input", it) }
            }
        }
    }
    var cameraFile by remember { mutableStateOf<java.io.File?>(null) }
    val takePicture = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { ok ->
        val file = cameraFile
        cameraFile = null
        if (file != null) {
            inputScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                if (ok && file.exists() && file.length() > 0L) {
                    val att = DraftAttachment(
                        id = java.util.UUID.randomUUID().toString(),
                        name = file.name,
                        mimeType = "image/jpeg",
                        isImage = true,
                        localPath = file.absolutePath,
                    )
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        chatStore.addDraftAttachments(activeId, listOf(att))
                    }
                } else {
                    file.delete()
                }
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
        io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get(key))
    }
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) VoiceInput.start(context)
        else android.widget.Toast.makeText(
            context, Strings.get("androidMicPermissionDenied"), android.widget.Toast.LENGTH_SHORT
        ).show()
    }
    val tryStartVoice = {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context,
                android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            VoiceInput.start(context)
        } else {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val keyboardOpen by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    // 生命周期观测：pause/resume 打点；回前台仅对「离开前曾聚焦、View 层焦被断开」的
    // 情况延迟一帧弱补焦点与键盘。焦点/连接本身交给框架，不做 insets 驱动的清焦。
    val inputLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(inputLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val activity = context as? android.app.Activity
            val e = editTextRef.value
            val curFocus = activity?.window?.currentFocus
            val winThis = curFocus === e
            val winFocus = curFocus?.javaClass?.simpleName
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    DebugLog.log("input", "pause pid=${android.os.Process.myPid()} " +
                        "focused=$focused editing=$editing viewFocused=${e?.isFocused} " +
                        "kb=$keyboardOpen textLen=${text.length} " +
                        "attached=${e?.isAttachedToWindow} cursor=${e?.isCursorVisible} win=$winFocus winThis=$winThis accepting=${imm.isAcceptingText()}")
                }
                Lifecycle.Event.ON_RESUME -> {
                    DebugLog.log("input", "resume pid=${android.os.Process.myPid()} " +
                        "focused=$focused editing=$editing viewFocused=${e?.isFocused} " +
                        "kb=$keyboardOpen textLen=${text.length} " +
                        "attached=${e?.isAttachedToWindow} cursor=${e?.isCursorVisible} win=$winFocus winThis=$winThis accepting=${imm.isAcceptingText()}")
                    // 对齐官方输入链：前后台零生命周期干预，焦点与输入连接完全交框架自动保留重连，
                    // 不在 resume 后补 requestFocus/showSoftInput——补偿落在框架焦点/连接重连
                    // 窗口期易误判，二次拉起键盘、重设焦点会与框架竞争，造成光标/键盘二次弹收、
                    // 卡片二次上抬的跳闪。250ms 后仅观测焦点/连接状态，不做任何取焦干预。
                    if (focused && e != null) {
                        inputScope.launch {
                            kotlinx.coroutines.delay(250)
                            val v = editTextRef.value
                            val af = activity?.window?.currentFocus
                            DebugLog.log("input", "resume-lag viewFocused=${v?.isFocused} " +
                                "attached=${v?.isAttachedToWindow} cursor=${v?.isCursorVisible} " +
                                "winThis=${af === v} accepting=${imm.isAcceptingText()}")
                        }
                    }
                }
                else -> {}
            }
        }
        inputLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { inputLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val cardShape = InputCardShape
    val cardBorder = if (c.dark) Color(0xFF333333) else Color.Black.copy(alpha = 0.055f)
    // 避让取 ime 与导航栏 inset 的较大值（union 不叠加双倍）：键盘弹起时由 ime 上推，
    // 常态由导航栏 inset 托底；收键盘时两组 inset 随系统动画平滑交接，避免按
    // keyboardOpen 二值在 11dp/27dp 间阶跃造成「先下坠再抬高」。
    val avoidInsets = imeInsets.union(WindowInsets.navigationBars)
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
            showSuggestions = !editing && text.isBlank() && atts.any { it.isImage },
            canSend = canSend,
            onRemove = { chatStore.removeDraftAttachment(activeId, it.id) },
            onPreview = { att ->
                onPreviewRequest(
                    io.github.lijiahua1024.dsnative.ui.input.PreviewRequest(
                        item = att,
                        onConfirmCrop = { cropped ->
                            chatStore.replaceDraftAttachment(activeId, att.id, cropped)
                            chatStore.requestFocusComposer()
                        },
                        onDownload = {},
                        onReplace = {
                            replaceTarget = att
                            try {
                                pickImages.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (_: android.content.ActivityNotFoundException) {
                                io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("androidWeChatOpenFailed"))
                            }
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
            NativeEditField(
                text = text,
                onValueChange = { text = it; chatStore.setDraft(activeId, it) },
                textColor = c.labelPrimary,
                hint = fieldHint,
                hintColor = c.labelCaption,
                cursorColor = c.brandText,
                typeface = DsTheme.bodyTypeface,
                maxLines = if (editing) EDIT_FIELD_MAX_LINES else 7,
                onFocusChanged = { hasFocus ->
                    focused = hasFocus
                    chatStore.setComposerFocused(hasFocus)
                    if (hasFocus) {
                        focusAt = android.os.SystemClock.uptimeMillis()
                        showAttachments = false
                        // 聚焦后延迟一帧读终态：原生 onFocusChanged 回调与 IME 连接建立、
                        // 窗口焦点归属不在同一帧。分层读数判定光标缺失落在哪一层——
                        // 连接未建(accepting=false) / 窗口焦点未归属本框(winThis=false) /
                        // 选区无效(sel=-1) / 光标可见性或 drawable 异常。
                        inputScope.launch {
                            kotlinx.coroutines.delay(120)
                            val v = editTextRef.value
                            val af = (context as? android.app.Activity)?.window?.currentFocus
                            val drawableOk = if (android.os.Build.VERSION.SDK_INT >= 29)
                                v?.textCursorDrawable != null else "n/a"
                            DebugLog.log(
                                "input",
                                "focus-lag viewFocused=${v?.isFocused} attached=${v?.isAttachedToWindow} " +
                                    "cursor=${v?.isCursorVisible} sel=${v?.selectionStart}/${v?.selectionEnd} " +
                                    "drawable=$drawableOk " +
                                    "winThis=${af === v} win=${af?.javaClass?.simpleName} " +
                                    "accepting=${imm.isAcceptingText()}"
                            )
                        }
                    }
                },
                onViewReady = { editTextRef.value = it },
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = if (editing) EditFieldMaxHeight else NormalFieldMaxHeight)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val arm = text.isEmpty() &&
                                (!focused || android.os.SystemClock.uptimeMillis() - focusAt < 300)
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
                    },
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
                    .clickable(attSrc, null) {
                        if (!showAttachments) {
                            runCatching {
                                composerClearFocus("attachments")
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
                    importToDraft(context, photo.uri, photo.id)?.let {
                        chatStore.addDraftAttachments(activeId, listOf(it))
                    }
                }
            }
        },
        onCamera = {
            showAttachments = false
            val dir = attachDir(context)
            val f = java.io.File(dir, "camera-${System.currentTimeMillis()}.jpg")
            val u = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", f)
            cameraFile = f
            try {
                takePicture.launch(u)
            } catch (_: android.content.ActivityNotFoundException) {
                cameraFile = null
                f.delete()
                io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("androidCameraUnavailable"))
            }
        },
        onGallery = {
            showAttachments = false
            try {
                pickImages.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            } catch (_: android.content.ActivityNotFoundException) {
                io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("uploadFileStatusFailed"))
            }
        },
        onFiles = {
            showAttachments = false
            try {
                openDocs.launch(arrayOf("*/*"))
            } catch (_: android.content.ActivityNotFoundException) {
                io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("uploadFileStatusFailed"))
            }
        },
        onWeChatFiles = {
            showAttachments = false
            val installed = context.packageManager.getLaunchIntentForPackage("com.tencent.mm") != null
            if (!installed) {
                io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("androidWeChatNotInstalled"))
            } else {
                val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
                    type = "*/*"
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        putExtra(
                            android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                            android.net.Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FWeiXin"),
                        )
                    }
                }
                try {
                    openWeChatDocs.launch(intent)
                } catch (_: android.content.ActivityNotFoundException) {
                    io.github.lijiahua1024.dsnative.ui.session.DsToast.show(Strings.get("androidWeChatOpenFailed"))
                }
            }
        },
    )
    }
}

@Composable
internal fun TogglePill(label: String, on: Boolean, onClick: () -> Unit, icon: Int) {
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
