package io.github.tmxia.deepseekr.ui.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import io.github.tmxia.deepseekr.theme.dsPainterResource as painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tmxia.deepseekr.R
import io.github.tmxia.deepseekr.data.Message
import io.github.tmxia.deepseekr.data.ReplyBlock
import io.github.tmxia.deepseekr.data.Session
import io.github.tmxia.deepseekr.data.stripProjectName
import io.github.tmxia.deepseekr.data.visibleMessages
import io.github.tmxia.deepseekr.theme.DsColors
import io.github.tmxia.deepseekr.theme.DsTheme
import io.github.tmxia.deepseekr.theme.Strings
import io.github.tmxia.deepseekr.ui.DrawerGestureBlocker
import io.github.tmxia.deepseekr.ui.handCursor
import io.github.tmxia.deepseekr.data.replyText
import io.github.tmxia.deepseekr.shared.platform.Platform
import io.github.tmxia.deepseekr.ui.input.saveImageToGallery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.text.AttributedString
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min

enum class FeedbackSheetVariant { FEEDBACK, REPORT }

private val FEEDBACK_REASONS = listOf(
    "harmful" to "feedbackHarmful",
    "false" to "feedbackFalse",
    "unhelpful" to "feedbackUnhelpful",
    "other" to "feedbackOther",
)

@Composable
fun MessageFeedbackSheetOverlay(
    variant: FeedbackSheetVariant,
    onClose: () -> Unit,
    onSubmit: (reason: String?, detail: String) -> Unit,
) {
    val c = DsTheme.colors
    var reason by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var sheetH by remember { mutableIntStateOf(1) }
    var closing by remember { mutableStateOf(false) }
    var backFrac by remember { mutableFloatStateOf(0f) }
    val sheetEase = io.github.tmxia.deepseekr.ui.TwoPhaseSpec.SheetEase
    LaunchedEffect(Unit) {
        prog.animateTo(1f, androidx.compose.animation.core.tween(220, easing = sheetEase))
    }
    fun closeAnimated(then: () -> Unit = onClose) {
        if (closing) return
        closing = true
        val dragFrac = if (sheetH > 1) (dragY / sheetH).coerceIn(0f, 1f) else 0f
        val start = (prog.value - dragFrac - backFrac * 0.45f).coerceIn(0f, 1f)
        scope.launch {
            dragY = 0f
            backFrac = 0f
            prog.snapTo(start)
            prog.animateTo(0f, androidx.compose.animation.core.tween(180, easing = sheetEase))
            then()
        }
    }
    // PredictiveBackHandler 回滑回弹在桌面无系统返回手势，去块；backFrac 恒 0。
    val dragFracNow = if (sheetH > 1) (dragY / sheetH).coerceIn(0f, 1f) else 0f
    val eff = (prog.value * (1f - dragFracNow) * (1f - backFrac * 0.65f)).coerceIn(0f, 1f)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f * eff))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { closeAnimated() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            color = c.bgBase,
            shape = RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { sheetH = it.height.coerceAtLeast(1) }
                .graphicsLayer {
                    translationY = ((1f - prog.value) + backFrac * 0.45f) * size.height + dragY
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, d -> dragY = (dragY + d).coerceAtLeast(0f) },
                        onDragEnd = {
                            if (dragY > 100.dp.toPx()) closeAnimated()
                            else {
                                val s = dragY
                                scope.launch {
                                    androidx.compose.animation.core.animate(s, 0f, animationSpec = androidx.compose.animation.core.tween(160)) { v, _ -> dragY = v }
                                }
                            }
                        },
                        onDragCancel = { dragY = 0f },
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 22.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(
                        Strings.get(if (variant == FeedbackSheetVariant.REPORT) "report" else "feedback"),
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.labelPrimary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c.labelTertiary.copy(alpha = 0.09f))
                            .clickable { closeAnimated() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            Strings.get("close"),
                            tint = c.labelPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                if (variant == FeedbackSheetVariant.FEEDBACK) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.5.dp),
                    ) {
                        for ((id, labelKey) in FEEDBACK_REASONS) {
                            val selected = reason == id
                            val chipBg = when {
                                selected && c.dark -> Color(0xFF1E2B40)
                                selected -> Color(0xFFEDF3FE)
                                else -> c.bgBase
                            }
                            val chipBorder = when {
                                selected && c.dark -> Color(0xFF35527C)
                                selected -> Color(0xFFCFDFFF)
                                else -> c.borderL2
                            }
                            val chipText = when {
                                selected && c.dark -> Color(0xFF8BB3FF)
                                selected -> Color(0xFF426EFE)
                                else -> c.labelPrimary
                            }
                            Box(
                                Modifier
                                    .weight(1f, fill = false)
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(25.dp))
                                    .background(chipBg)
                                    .border(1.dp, chipBorder, RoundedCornerShape(25.dp))
                                    .clickable { reason = if (selected) null else id }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    Strings.get(labelKey),
                                    fontSize = 13.sp,
                                    color = chipText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 128.dp, max = 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.labelTertiary.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (detail.isEmpty()) {
                        Text(
                            Strings.get("feedbackPlaceholder"),
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            color = c.labelTertiary,
                        )
                    }
                    BasicTextField(
                        value = detail,
                        onValueChange = { detail = it },
                        textStyle = TextStyle(
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            color = c.labelPrimary,
                            fontFamily = DsTheme.fontFamily,
                        ),
                        cursorBrush = SolidColor(c.brandText),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.8.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .background(c.brandText)
                        .clickable { closeAnimated { onSubmit(reason, detail.trim()) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        Strings.get("submit"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

internal fun selectedShareGroupCount(messages: List<Message>, selectedIds: Set<String>): Int =
    messages.count { it is Message.User && it.id in selectedIds }

internal fun formatShareTranscript(messages: List<Message>, selectedIds: Set<String>): String {
    val parts = ArrayList<String>()
    for (msg in messages) {
        if (msg.id !in selectedIds) continue
        when (msg) {
            is Message.User -> if (msg.content.isNotBlank()) parts.add("User:\n${msg.content.trim()}")
            is Message.Assistant -> {
                val txt = formattedAssistantCopyText(msg).trim()
                if (txt.isNotEmpty()) parts.add("DeepSeek:\n$txt")
            }
        }
    }
    return parts.joinToString("\n\n")
}

/**
 * 分享卡片 PNG 生成：对齐 app generateShareCardPng 固定 1080 宽 / 气泡配色 / 排版间距口径。
 * Android Bitmap/Canvas/TextPaint/StaticLayout 截图链路 → Java2D BufferedImage/Graphics2D/
 * Font/LineBreakMeasurer/TextLayout；字体回退 JRE 逻辑字体，不挂打包 ttf（导出图非界面渲染）。
 */
private suspend fun generateShareCardPng(
    messages: List<Message>,
    selectedIds: Set<String>,
    dark: Boolean,
): File? = withContext(Dispatchers.IO) {
    val chosen = messages.filter { it.id in selectedIds }
    if (chosen.isEmpty()) return@withContext null
    try {
        val width = 1080
        val padX = 56f
        val contentW = (width - padX * 2).toInt()
        val bgColor = java.awt.Color(if (dark) 0xFF151517.toInt() else 0xFFFFFFFF.toInt())
        val textColor = java.awt.Color(if (dark) 0xFFF3F4F6.toInt() else 0xFF0F0F0F.toInt())
        val bubbleBg = java.awt.Color(if (dark) 0xFF282B33.toInt() else 0xFFEDF3FE.toInt())
        val bubbleText = java.awt.Color(if (dark) 0xFFE5E7EB.toInt() else 0xFF262626.toInt())
        val mutedColor = java.awt.Color(if (dark) 0xFF9CA3AF.toInt() else 0xFF8C8C8C.toInt())

        val regular = Font(Font.SANS_SERIF, Font.PLAIN, 40)
        val headerFont = Font(Font.SANS_SERIF, Font.BOLD, 44)
        val footerFont = Font(Font.SANS_SERIF, Font.PLAIN, 30)

        val probe = BufferedImage(width, 480, BufferedImage.TYPE_INT_ARGB)
        val probeG = probe.createGraphics()
        val frc = probeG.fontRenderContext
        probeG.dispose()

        data class BlockDraw(
            val isUser: Boolean,
            val lines: List<TextLayout>,
            val blockW: Float,
            val blockH: Float,
        )
        val blocks = ArrayList<BlockDraw>()
        var totalH = 140f
        for (m in chosen) {
            val txt = when (m) {
                is Message.User -> m.content.trim()
                is Message.Assistant -> replyText(m).trim()
            }
            if (txt.isEmpty()) continue
            val isUser = m is Message.User
            val maxW = if (isUser) (contentW * 0.78f).toFloat() else contentW.toFloat()
            val font = if (isUser) Font(Font.SANS_SERIF, Font.PLAIN, 40) else regular
            val attr = AttributedString(txt)
            attr.addAttribute(TextAttribute.FONT, font)
            val measurer = LineBreakMeasurer(attr.iterator, frc)
            val lines = ArrayList<TextLayout>()
            var blockW = 0f
            while (measurer.position < txt.length) {
                val tl = measurer.nextLayout(maxW.toFloat())
                lines.add(tl)
                blockW = max(blockW, tl.advance)
            }
            if (lines.isEmpty()) continue
            val blockH = lines.sumOf { (it.ascent + it.descent + it.leading).toDouble() }.toFloat()
            blocks.add(BlockDraw(isUser, lines, blockW, blockH))
            totalH += blockH + (if (isUser) 96f else 56f)
        }
        probe.flush()
        totalH += 100f
        val height = min(8192, max(480, totalH.toInt()))

        val bmp = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g2d = bmp.createGraphics()
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2d.color = bgColor
        g2d.fillRect(0, 0, width, height)

        g2d.color = java.awt.Color(0xFF4D6BFE.toInt())
        g2d.font = headerFont
        g2d.drawString("DeepSeek", padX, 86f)

        var y = 140f
        for (b in blocks) {
            if (y > height - 90f) break
            if (b.isUser) {
                val bw = b.blockW + 64f
                val bh = b.blockH + 52f
                val left = width - padX - bw
                g2d.color = bubbleBg
                g2d.fill(RoundRectangle2D.Float(left, y, bw, bh, 36f, 36f))
                g2d.color = bubbleText
                g2d.font = Font(Font.SANS_SERIF, Font.PLAIN, 40)
                val tx = left + 32f
                var baseline = y + 26f + b.lines.first().ascent
                for (tl in b.lines) {
                    tl.draw(g2d, tx, baseline)
                    baseline += tl.ascent + tl.descent + tl.leading
                }
                y += bh + 40f
            } else {
                g2d.color = textColor
                g2d.font = regular
                var baseline = y + b.lines.first().ascent
                for (tl in b.lines) {
                    tl.draw(g2d, padX, baseline)
                    baseline += tl.ascent + tl.descent + tl.leading
                }
                y += b.blockH + 48f
            }
        }
        g2d.color = mutedColor
        g2d.font = footerFont
        g2d.drawString(Strings.get("androidContentCaveat"), padX, height - 38f)
        g2d.dispose()

        val shareDir = File(Platform.paths.cacheDir, "share").apply { mkdirs() }
        val outFile = File(shareDir, "deepseek_share_${System.currentTimeMillis()}.png")
        ImageIO.write(bmp, "png", outFile)
        bmp.flush()
        outFile
    } catch (_: Exception) {
        null
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MessageShareOverlay(
    session: Session,
    onClose: () -> Unit,
    showCitations: Boolean = true,
) {
    val c = DsTheme.colors
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val messages = remember(session) { visibleMessages(session) }
    val listState = rememberLazyListState()
    var selectedIds by remember(session.id) {
        mutableStateOf(messages.map { it.id }.toSet())
    }
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var backFrac by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, androidx.compose.animation.core.tween(220, easing = io.github.tmxia.deepseekr.ui.TwoPhaseSpec.FadeInEase))
    }
    fun closeAnimated() {
        if (closing) return
        closing = true
        scope.launch {
            val s = (enter.value * (1f - backFrac)).coerceIn(0f, 1f)
            enter.snapTo(s)
            backFrac = 0f
            enter.animateTo(0f, androidx.compose.animation.core.tween(180))
            onClose()
        }
    }
    // PredictiveBackHandler 回滑回弹在桌面无系统返回手势，去块；backFrac 恒 0。
    DrawerGestureBlocker(true)

    val allSelected = messages.isNotEmpty() && selectedIds.size == messages.size
    val selectedGroups = selectedShareGroupCount(messages, selectedIds)
    val blue = Color(0xFF3C6CFC)
    val eff = (enter.value * (1f - backFrac)).coerceIn(0f, 1f)

    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = eff
                translationX = (1f - eff) * 40.dp.toPx()
            }
            .background(c.bgBase)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        selectedIds = if (allSelected) emptySet() else messages.map { it.id }.toSet()
                    }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShareCheckCircle(checked = allSelected, blue = blue)
                Text(
                    Strings.get("selectAll"),
                    fontSize = 16.sp,
                    color = c.labelPrimary,
                )
            }
        }

        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                val checked = msg.id in selectedIds
                val pressSrc = remember { MutableInteractionSource() }
                val pressed by pressSrc.collectIsPressedAsState()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (pressed) DsTheme.pressTint(pressed, c.interactiveBgHover)
                            else Color.Transparent,
                        )
                        .handCursor()
                        .combinedClickable(pressSrc, null) {
                            selectedIds = if (checked) selectedIds - msg.id else selectedIds + msg.id
                        },
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(Modifier.padding(top = 10.dp, end = 14.dp)) {
                        ShareCheckCircle(checked = checked, blue = blue)
                    }
                    if (msg is Message.User) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            Box(
                                Modifier
                                    .widthIn(max = 290.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(if (c.dark) c.bubble else Color(0xFFEDF3FE))
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                            ) {
                                Text(
                                    msg.content,
                                    // 与聊天正文/「选择文本」覆盖层同号，避免分享预览里字号被放大
                                    fontSize = 14.sp,
                                    lineHeight = 22.sp,
                                    color = if (c.dark) c.labelPrimary else c.labelSecondary,
                                )
                            }
                        }
                    } else if (msg is Message.Assistant) {
                        // 复用主界面 blocks → 合并 → 引用标记 → MarkdownBody 渲染链路，
                        // 避免分享预览把 **、###、--- 等 markdown 标记裸露成纯文本。
                        val sources = remember(msg.blocks) { searchSources(msg.blocks) }
                        val renderBlocks = remember(msg.blocks, sources, showCitations) {
                            if (showCitations) withCitationMarkers(mergeAdjacentText(msg.blocks), sources)
                            else mergeAdjacentText(msg.blocks)
                        }
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            renderBlocks.forEach { block ->
                                when (block) {
                                    is ReplyBlock.Tool, is ReplyBlock.Thinking -> {}
                                    is ReplyBlock.Text -> {
                                        val cleanText = remember(block.text) { stripProjectName(block.text) }
                                        val chunks = remember(cleanText) { chunkMarkdownText(cleanText) }
                                        chunks.forEach { chunk ->
                                            MarkdownBody(
                                                chunk,
                                                listState = listState,
                                                anchorPrefix = msg.id,
                                                static = true,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 36.dp, top = 6.dp)
                        .alpha(0.32f),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_copy), null, tint = c.labelTertiary, modifier = Modifier.size(18.dp))
                    Icon(painterResource(R.drawable.ic_thumb_up), null, tint = c.labelTertiary, modifier = Modifier.size(18.dp))
                    Icon(painterResource(R.drawable.ic_thumb_down), null, tint = c.labelTertiary, modifier = Modifier.size(18.dp))
                    Icon(painterResource(R.drawable.ic_speaker), null, tint = c.labelTertiary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.weight(1f))
                    Icon(painterResource(R.drawable.ic_refresh), null, tint = c.labelTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(c.bgBase)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    Strings.get("selectedGroups", "count" to selectedGroups),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal,
                    color = c.labelPrimary,
                    modifier = Modifier.align(Alignment.Center),
                )
                IconButton(
                    onClick = { closeAnimated() },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        Strings.get("back"),
                        tint = c.labelPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                ShareActionItem(
                    label = Strings.get("generateImage"),
                    circleBg = Color(0xFF50A0F8),
                    iconTint = Color.White,
                    iconRes = R.drawable.ic_image_outline,
                ) {
                    scope.launch {
                        val file = generateShareCardPng(messages, selectedIds, c.dark)
                        if (file == null) {
                            DsToast.show(Strings.get("shareImageFailed"))
                            return@launch
                        }
                        // 桌面无系统分享面板（FileProvider/ACTION_SEND_STREAM），等价把卡片图落盘到 Downloads。
                        val ok = saveImageToGallery(file.absolutePath, file.name, "image/png")
                        DsToast.show(
                            if (ok) Strings.get("androidImageSaved") else Strings.get("shareImageFailed")
                        )
                    }
                }
                ShareActionItem(
                    label = Strings.get("copyLink"),
                    circleBg = Color(0xFF4870F8),
                    iconTint = Color.White,
                    iconRes = R.drawable.ic_link,
                ) {
                    val txt = formatShareTranscript(messages, selectedIds)
                    if (txt.isEmpty()) return@ShareActionItem
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(txt))
                    DsToast.show(Strings.get("shareLocalTextCopied"))
                }
                ShareActionItem(
                    label = Strings.get("shareToWeChat"),
                    circleBg = Color(0xFF07C160),
                    iconTint = Color.White,
                    iconRes = R.drawable.ic_wechat,
                ) {
                    // 桌面无微信包探测与定向分享入口，随 #619 接入。
                    DsToast.show(Strings.get("wechatNotInstalled"))
                }
                ShareActionItem(
                    label = Strings.get("moreSharing"),
                    circleBg = if (c.dark) Color(0xFF1E2B40) else Color(0xFFE0E8F8),
                    iconTint = blue,
                    iconRes = R.drawable.ic_ellipsis,
                ) {
                    val txt = formatShareTranscript(messages, selectedIds)
                    if (txt.isEmpty()) return@ShareActionItem
                    // 桌面系统分享 chooser 随 #619 接入；当前回退复制到剪贴板。
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(txt))
                    DsToast.show(Strings.get("shareLocalTextCopied"))
                }
            }
        }
    }
}

@Composable
private fun ShareCheckCircle(checked: Boolean, blue: Color) {
    Box(
        Modifier
            .size(17.dp)
            .clip(CircleShape)
            .then(
                if (checked) Modifier.background(blue)
                else Modifier.border(1.5.dp, blue, CircleShape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                painterResource(R.drawable.ic_check),
                null,
                tint = Color.White,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

@Composable
private fun ShareActionItem(
    label: String,
    circleBg: Color,
    iconTint: Color,
    iconRes: String,
    onClick: () -> Unit,
) {
    val c = DsTheme.colors
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .handCursor()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(45.dp)
                .clip(CircleShape)
                .background(circleBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(iconRes),
                label,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(label, fontSize = 13.sp, color = c.labelPrimary)
    }
}
