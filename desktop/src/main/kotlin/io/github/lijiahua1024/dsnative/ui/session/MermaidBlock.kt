package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.lijiahua1024.dsnative.theme.DsColors
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.ui.handCursor
import io.github.lijiahua1024.dsnative.theme.dsPainterResource
import io.github.lijiahua1024.dsnative.ui.excludeFromDrawerGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Mermaid 图块装配层：接入 g20 [MermaidParser] 解析结果与 g21 [layoutMermaidDiagram] 布局/绘制。
 * 平台映射口径：剪贴板走 [LocalClipboardManager]；全屏经 [LocalFullscreenHost] 上报主窗口覆盖层，
 * host 为空时回退内置 [Dialog]；Bitmap/MediaStore 出图保存归 #619，保存入口保留、回调暂占位。
 */
@Composable
fun MermaidCodeBlock(
    literal: String,
    streaming: Boolean,
    c: DsColors,
    lang: String = "",
    highlight: @Composable (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()

    var tab by remember { mutableIntStateOf(0) }
    var showFullscreen by remember { mutableStateOf(false) }
    val fullscreenHost = LocalFullscreenHost.current

    // 流式期解析移到 Default 后台协程，完成后回填；未就绪时 parsed=null 走占位，
    // 不在主线程回退同步全量解析。历史/只读文本稳定，remember 内同步解析一次。
    val parsed = if (streaming) {
        var asyncParsed by remember { mutableStateOf<MermaidDiagram?>(null) }
        LaunchedEffect(literal, lang) {
            val p = withContext(Dispatchers.Default) {
                parseMermaidCached(literal, lang)
            }
            asyncParsed = p
        }
        asyncParsed
    } else {
        remember(literal, lang) {
            parseMermaidCached(literal, lang)
        }
    }
    val cardBg = if (c.dark) c.markdownCodeBlock else Color(0xFFFAFAFA)
    val segTrackBg = if (c.dark) c.bgLayer3 else Color(0xFFF0F0F0)
    val segActiveBg = if (c.dark) c.bgBase else Color.White
    val actionTint = if (c.dark) c.labelSecondary else Color(0xFF888A90)

    val cardPalette = remember(c.dark) { mermaidPalette(dark = c.dark) }
    val bodyFamily = DsTheme.fontFamily
    val measuredLayout = remember(parsed, streaming, cardPalette, density.density, density.fontScale, bodyFamily) {
        // 流式期不跑图表布局测量：残片尚在生长，逐帧 layout 排版（节点文字测量 + 坐标计算）
        // 属无谓主线程开销；直接置 null 走加载占位，待落定（streaming=false）后再布局出图。
        if (streaming) {
            null
        } else {
            parsed?.let { layoutMermaidDiagram(it, cardPalette, measurer, density, bodyFamily) }
        }
    }

    fun exportDiagramToGallery() {
        // #619：Bitmap 离屏栅格化 + 图片库保存；桌面出图链路接入前保留入口，暂提示不可用。
        DsToast.show(Strings.get("androidImageSaveFailed"))
    }

    fun openFullscreen() {
        if (parsed == null) return
        if (fullscreenHost != null) {
            fullscreenHost.invoke(FullscreenContent.Diagram(literal.trimEnd('\n'), lang))
        } else {
            showFullscreen = true
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg),
    ) {

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(segTrackBg)
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MermaidSegTab(
                    label = Strings.get("mermaidDiagram"),
                    selected = tab == 0,
                    activeBg = segActiveBg,
                    activeColor = c.labelPrimary,
                    inactiveColor = actionTint,
                    onClick = { tab = 0 },
                )
                MermaidSegTab(
                    label = Strings.get("mermaidCode"),
                    selected = tab == 1,
                    activeBg = segActiveBg,
                    activeColor = c.labelPrimary,
                    inactiveColor = actionTint,
                    onClick = { tab = 1 },
                )
            }

            Spacer(Modifier.weight(1f))

            if (tab == 0 && measuredLayout != null) {
                IconButton(
                    onClick = { exportDiagramToGallery() },
                    modifier = Modifier.handCursor().size(34.dp),
                ) {
                    Icon(
                        painter = dsPainterResource(io.github.lijiahua1024.dsnative.R.drawable.ic_download),
                        contentDescription = Strings.get("mermaidSave"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = { openFullscreen() },
                    modifier = Modifier.handCursor().size(34.dp),
                ) {
                    Icon(
                        painter = dsPainterResource(io.github.lijiahua1024.dsnative.R.drawable.ic_fullscreen),
                        contentDescription = Strings.get("mermaidFullscreen"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else if (tab == 1) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(literal))
                        DsToast.show(Strings.get("copied"))
                    },
                    modifier = Modifier.handCursor().size(34.dp),
                ) {
                    Icon(
                        painter = dsPainterResource(io.github.lijiahua1024.dsnative.R.drawable.ic_copy),
                        contentDescription = Strings.get("copy"),
                        tint = actionTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (tab == 1) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            ) {
                highlight(literal)
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (measuredLayout == null) {
                    Text(
                        text = if (streaming) Strings.get("mermaidLoading")
                        else if (literal.isBlank()) Strings.get("mermaidEmpty")
                        else Strings.get("mermaidRenderFail"),
                        fontSize = 14.sp,
                        color = actionTint,
                        modifier = Modifier.padding(vertical = 28.dp),
                    )
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val availW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                        val fitScale = min(1f, availW / measuredLayout.widthPx.coerceAtLeast(1f))
                        if (fitScale >= 0.45f) {
                            val drawW = with(density) {
                                (measuredLayout.widthPx * fitScale).toDp().value.coerceAtMost(2048f).dp
                            }
                            val drawH = with(density) {
                                (measuredLayout.heightPx * fitScale).toDp().value.coerceAtMost(2048f).dp
                            }
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Canvas(
                                    Modifier
                                        .size(drawW, drawH)
                                        .handCursor()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { openFullscreen() },
                                        ),
                                ) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.scale(fitScale, fitScale)
                                    measuredLayout.draw(this)
                                    drawContext.canvas.restore()
                                }
                            }
                        } else {
                            val hScroll = rememberScrollState()
                            val drawW = with(density) {
                                measuredLayout.widthPx.toDp().value.coerceAtMost(2048f).dp
                            }
                            val drawH = with(density) {
                                measuredLayout.heightPx.toDp().value.coerceAtMost(2048f).dp
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(hScroll)
                                    .excludeFromDrawerGesture(),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Canvas(
                                    Modifier
                                        .size(drawW, drawH)
                                        .handCursor()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { openFullscreen() },
                                        ),
                                ) {
                                    measuredLayout.draw(this)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullscreen && parsed != null) {
        MermaidFullscreenDialog(
            raw = literal.trimEnd('\n'),
            lang = lang,
            onDismiss = { showFullscreen = false },
        )
    }
}

@Composable
private fun MermaidSegTab(
    label: String,
    selected: Boolean,
    activeBg: Color,
    activeColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) activeBg else Color.Transparent)
            .handCursor()
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) activeColor else inactiveColor,
        )
    }
}

@Composable
internal fun MermaidFullscreenPage(
    raw: String,
    lang: String,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val palette = remember { mermaidPalette(dark = false) }
    val diagram = remember(raw, lang) { parseMermaidCached(raw, lang) }
    val bodyFamily = DsTheme.fontFamily
    val layout = remember(diagram, density.density, density.fontScale, bodyFamily) {
        diagram?.let { layoutMermaidDiagram(it, palette, measurer, density, bodyFamily) }
    }
    if (diagram == null || layout == null) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)))
        return
    }

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    fun exportToGallery() {
        // #619：Bitmap 离屏栅格化 + 图片库保存；桌面出图链路接入前保留入口，暂提示不可用。
        DsToast.show(Strings.get("androidImageSaveFailed"))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(layout) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (zoom > 1.15f) {
                                zoom = 1f
                                pan = Offset.Zero
                            } else {
                                zoom = 2.2f
                            }
                        },
                    )
                }
                .pointerInput(layout) {
                    detectTransformGestures { _, panDelta, zoomDelta, _ ->
                        val nextZoom = (zoom * zoomDelta).coerceIn(0.6f, 5f)
                        zoom = nextZoom
                        pan += panDelta
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val availW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val availH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f) * 0.72f
                val baseScale = min(
                    availW / layout.widthPx.coerceAtLeast(1f),
                    max(0.55f, availH / layout.heightPx.coerceAtLeast(1f)),
                ).coerceAtMost(1.8f)
                val cardW = with(density) {
                    (layout.widthPx * baseScale).toDp().value.coerceAtMost(2048f).dp
                }
                val cardH = with(density) {
                    (layout.heightPx * baseScale).toDp().value.coerceAtMost(2048f).dp
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationX = pan.x
                            translationY = pan.y
                            scaleX = zoom
                            scaleY = zoom
                        }
                        .background(Color.White)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(cardW, cardH)) {
                        drawContext.canvas.save()
                        drawContext.canvas.scale(baseScale, baseScale)
                        layout.draw(this)
                        drawContext.canvas.restore()
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 8.dp, top = 6.dp),
            ) {
                Icon(
                    painter = dsPainterResource(io.github.lijiahua1024.dsnative.R.drawable.ic_close),
                    contentDescription = Strings.get("close"),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }

            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 58.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF303031))
                    .handCursor()
                    .clickable(onClick = { exportToGallery() })
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = dsPainterResource(io.github.lijiahua1024.dsnative.R.drawable.ic_download),
                    contentDescription = Strings.get("mermaidSave"),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = Strings.get("mermaidSave"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
            }
        }
    }
}

/** 内置回退 Dialog：桌面全屏默认经 [LocalFullscreenHost] 进主窗口覆盖层；无 host 时由此独立窗口承载。 */
@Composable
private fun MermaidFullscreenDialog(
    raw: String,
    lang: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MermaidFullscreenPage(raw = raw, lang = lang, onDismiss = onDismiss)
    }
}
