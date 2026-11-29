package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.lijiahua1024.dsnative.api.MODEL_WINDOW_TOKENS
import io.github.lijiahua1024.dsnative.data.Message
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import kotlin.math.min

/**
 * ref 官方回复底部「一摞硬币」账单入口：弹底部 sheet 展示本轮 token 分项与上下文占用。
 * 单价/金额需经开放平台定价核实，本面板不计算金额。
 */
@Composable
fun UsageBillPanel(
    reply: Message.Assistant,
    contextTokens: Int?,
    onClose: () -> Unit,
) {
    val c = DsTheme.colors
    val panelEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        prog.animateTo(1f, androidx.compose.animation.core.tween(240, easing = panelEase))
    }
    val scope = rememberCoroutineScope()
    val requestClose = {
        if (!closing) {
            closing = true
            scope.launch {
                prog.animateTo(0f, androidx.compose.animation.core.tween(240, easing = panelEase))
                onClose()
            }
        }
        Unit
    }
    val popupPositionProvider = androidx.compose.runtime.remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ) = IntOffset(-anchorBounds.left, -anchorBounds.top)
        }
    }
    Popup(
        popupPositionProvider = popupPositionProvider,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
        onDismissRequest = requestClose,
    ) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 6.5.dp)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color(0x52000000).copy(alpha = 0x52 / 255f * prog.value))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { requestClose() },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(if (c.dark) androidx.compose.ui.graphics.Color(0xFF292929) else c.bgBase),
            ) {
                // 头部：56dp 居中标题 + 右侧 30dp 圆形关闭钮
                Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                    Text(Strings.get("usageTitle"), fontSize = 16.75.sp, lineHeight = 24.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = c.labelPrimary)
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 12.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c.interactiveBgHover)
                            .clickable(onClick = requestClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                            val stroke = 1.8.dp.toPx()
                            val s = size.width
                            drawLine(c.labelPrimary, Offset(5.2f / 20f * s, 5.2f / 20f * s),
                                Offset(14.8f / 20f * s, 14.8f / 20f * s), strokeWidth = stroke,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round)
                            drawLine(c.labelPrimary, Offset(14.8f / 20f * s, 5.2f / 20f * s),
                                Offset(5.2f / 20f * s, 14.8f / 20f * s), strokeWidth = stroke,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                    }
                }

                val usage = reply.usage
                if (usage == null) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        Text(Strings.get("usageEmpty"), fontSize = 14.sp, color = c.labelTertiary)
                    }
                } else {
                    val cacheMiss = usage.inputTokens?.let { input ->
                        usage.cacheReadTokens?.let { read -> (input - read).coerceAtLeast(0) }
                    }
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        BillRow(Strings.get("usageOutput"), fmt(usage.outputTokens))
                        BillRow(Strings.get("usageInput"), fmt(usage.inputTokens))
                        BillRow(Strings.get("usageCacheHit"), fmt(usage.cacheReadTokens), indent = true)
                        BillRow(Strings.get("usageCacheMiss"), fmt(cacheMiss), indent = true)
                        BillRow(Strings.get("usageCacheWrite"), fmt(usage.cacheCreationTokens), indent = true)

                        Spacer(Modifier.height(16.dp))
                        Text(Strings.get("usageContext"), fontSize = 14.sp, lineHeight = 20.sp, color = c.labelSecondary)
                        val fraction = contextTokens?.let {
                            min(1f, it.toFloat() / MODEL_WINDOW_TOKENS.toFloat())
                        } ?: 0f
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(c.borderL2),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(fraction)
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(c.brandPrimary),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (contextTokens != null) {
                                    "${fmt(contextTokens)} / ${fmt(MODEL_WINDOW_TOKENS)} (${(fraction * 100).toInt()}%)"
                                } else Strings.get("usageEmpty"),
                                fontSize = 13.sp, lineHeight = 20.sp, color = c.labelTertiary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BillRow(label: String, value: String, indent: Boolean = false) {
    val c = DsTheme.colors
    Row(Modifier.fillMaxWidth().padding(start = if (indent) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, lineHeight = 20.sp,
            color = if (indent) c.labelSecondary else c.labelPrimary,
            modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, lineHeight = 20.sp, color = c.labelPrimary)
    }
}

private fun fmt(n: Int?): String =
    n?.let { String.format(java.util.Locale.US, "%,d", it) } ?: "—"
