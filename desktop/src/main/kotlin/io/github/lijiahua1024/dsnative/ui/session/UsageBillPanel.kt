package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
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
import io.github.lijiahua1024.dsnative.theme.LocalDsColors
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.ui.handCursor
import kotlinx.coroutines.launch
import kotlin.math.min

@Composable
fun UsageBillPanel(
    reply: Message.Assistant,
    contextTokens: Int?,
    onClose: () -> Unit,
) {
    val c = LocalDsColors.current
    val panelEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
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
    val popupPositionProvider = remember {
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
        Box(Modifier.fillMaxSize().padding(bottom = 6.5.dp)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x52000000).copy(alpha = 0x52 / 255f * prog.value))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { requestClose() },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(if (c.dark) Color(0xFF292929) else c.bgBase),
            ) {

                Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                    Text(Strings.get("usageTitle"), fontSize = 16.75.sp, lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold, color = c.labelPrimary)
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 12.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c.interactiveBgHover)
                            .handCursor()
                            .clickable(onClick = requestClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(18.dp)) {
                            val stroke = 1.8.dp.toPx()
                            val s = size.width
                            drawLine(c.labelPrimary, Offset(5.2f / 20f * s, 5.2f / 20f * s),
                                Offset(14.8f / 20f * s, 14.8f / 20f * s), strokeWidth = stroke,
                                cap = StrokeCap.Round)
                            drawLine(c.labelPrimary, Offset(14.8f / 20f * s, 5.2f / 20f * s),
                                Offset(5.2f / 20f * s, 14.8f / 20f * s), strokeWidth = stroke,
                                cap = StrokeCap.Round)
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
    val c = LocalDsColors.current
    Row(Modifier.fillMaxWidth().padding(start = if (indent) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, lineHeight = 20.sp,
            color = if (indent) c.labelSecondary else c.labelPrimary,
            modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, lineHeight = 20.sp, color = c.labelPrimary)
    }
}

/** 千分位逗号格式化；替代 java String.format(Locale.US, "%,d")，跨端复用。 */
private fun fmt(n: Int?): String {
    if (n == null) return "—"
    val negative = n < 0
    val digits = n.toString().trimStart('-')
    val sb = StringBuilder()
    var count = 0
    for (ch in digits.reversed()) {
        if (count > 0 && count % 3 == 0) sb.append(',')
        sb.append(ch)
        count++
    }
    val out = sb.reverse().toString()
    return if (negative) "-$out" else out
}
