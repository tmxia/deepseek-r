package io.github.lijiahua1024.dsnative.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lijiahua1024.dsnative.theme.DsColors
import io.github.lijiahua1024.dsnative.theme.DsTheme
import io.github.lijiahua1024.dsnative.theme.Strings
import io.github.lijiahua1024.dsnative.ui.handCursor
import kotlinx.coroutines.launch

@Composable
internal fun ChoicePopup(
    c: DsColors,
    card: Color,
    muted: Color,
    title: String,
    icon: (@Composable () -> Unit)? = null,
    options: List<Pair<String, String>>,
    selected: String,
    onProgress: (Float) -> Unit = {},
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var next by remember { mutableStateOf(selected) }
    val ov = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    // 桌面无 PredictiveBackHandler 跟手返回手势；dragBack 恒 0，遮罩/卡片不做返回拖拽回弹。
    var dragBack by remember { mutableFloatStateOf(0f) }

    fun dismissAnimated(then: () -> Unit = onDismiss) {
        if (closing) return
        closing = true
        val start = (ov.value * (1f - dragBack)).coerceIn(0f, 1f)
        scope.launch {
            ov.snapTo(start)
            dragBack = 0f
            ov.animateTo(0f, tween(150))
            then()
        }
    }

    LaunchedEffect(Unit) { ov.animateTo(1f, tween(180)) }
    val eff = (ov.value * (1f - dragBack)).coerceIn(0f, 1f)
    LaunchedEffect(eff) { onProgress(eff) }

    // 独立窗口 Popup：遮罩与卡片铺满整个窗口，不受抽屉/子页父级尺寸约束。
    val atWindowOrigin = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ) = androidx.compose.ui.unit.IntOffset(-anchorBounds.left, -anchorBounds.top)
        }
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = atWindowOrigin,
        onDismissRequest = { dismissAnimated() },
        properties = androidx.compose.ui.window.PopupProperties(
            focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true,
        ),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.48f * eff))
                .clickable(interactionSource = remember { MutableInteractionSource() },
                    indication = null) { dismissAnimated() },
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.padding(horizontal = 32.dp).widthIn(max = 294.dp).fillMaxWidth()
                .heightIn(max = 560.dp)
                .graphicsLayer {
                    val s = 0.94f + 0.06f * eff
                    scaleX = s; scaleY = s; alpha = eff
                }
                .clip(RoundedCornerShape(24.dp)).background(card)
                .clickable(enabled = false) {}) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (icon != null) { icon(); Spacer(Modifier.height(6.dp)) }
                    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.labelPrimary)
                }
                Box(Modifier.weight(1f, fill = false).heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())) {
                    Column(Modifier.fillMaxWidth()
                        .drawBehind {
                            val w = 0.7.dp.toPx()
                            drawLine(c.borderL1, androidx.compose.ui.geometry.Offset(0f, 0f),
                                androidx.compose.ui.geometry.Offset(size.width, 0f), w)
                            drawLine(c.borderL1, androidx.compose.ui.geometry.Offset(0f, size.height),
                                androidx.compose.ui.geometry.Offset(size.width, size.height), w)
                        }) {
                        options.forEach { (id, label) ->
                            val checked = next == id
                            val src = remember { MutableInteractionSource() }
                            val pressed by src.collectIsPressedAsState()
                            Row(Modifier.fillMaxWidth().height(48.dp)
                                .padding(horizontal = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(when {
                                    checked -> c.interactiveBgHover
                                    pressed -> DsTheme.pressTint(pressed, c.interactiveBgHover)
                                    else -> Color.Transparent
                                })
                                .handCursor()
                                .clickable(interactionSource = src, indication = null) { next = id }
                                .padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.size(20.dp).clip(CircleShape)
                                    .border(2.dp, if (checked) c.brandPrimary else muted,
                                        CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    if (checked) Box(Modifier.size(10.dp).clip(CircleShape)
                                        .background(c.brandPrimary))
                                }
                                Text(label, fontSize = 16.sp, color = c.labelPrimary)
                            }
                        }
                    }
                }
                val confirmSrc = remember { MutableInteractionSource() }
                val confirmPressed by confirmSrc.collectIsPressedAsState()
                Box(Modifier.fillMaxWidth().height(54.dp)
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (confirmPressed) DsTheme.pressTint(confirmPressed, c.interactiveBgHoverAccent)
                        else Color.Transparent)
                    .handCursor()
                    .clickable(interactionSource = confirmSrc, indication = null)
                    { dismissAnimated { onConfirm(next) } }, contentAlignment = Alignment.Center) {
                    Text(Strings.get("confirm"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.brandText)
                }
            }
        }
    }
}
