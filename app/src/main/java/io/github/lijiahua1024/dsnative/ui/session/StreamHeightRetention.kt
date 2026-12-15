package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.max

/**
 * 折叠/收起动作重置高度保留峰值的回调通道。消息根 [retainHeightWhileStreaming] 在子树
 * 注入：内部思考块、代码块等主动收起（含自动派生折叠）导致条目变矮时调用一次，把历史
 * 最大高度清零，条目按固有高度回落；流式继续增长时峰值重新累积，尾片回退防抖不丢。
 */
val LocalRetainHeightReset = compositionLocalOf<(() -> Unit)?> { null }

/**
 * 流式期高度防抖保留（对齐官方 `RetainMinimumHeightWhenStreaming`）。
 *
 * 生成中记住条目已测得的最大高度，放置高度取「子节点高度 / 历史最大高度」的较大值；
 * 文本偶发回退、重排或尾片刷新时条目不随之收缩，避免条目高度抖动与反复 measure。
 * 非流式（生成结束 / 停止 / 错误）不干预，内容按固有高度自然回落。
 *
 * 实现走 [Modifier.layout]：先以原约束 measure 子节点，放置阶段再与历史最大高度取大，
 * 不用 `heightIn` 改写传入约束，避免顶破限高预览与固有高度测量。历史最大高度经
 * [onSizeChanged] 只增不减；条目回收后 remember 状态重建归 0，历史轮次不保留。
 *
 * [resetSignal] 变化时把峰值清零：内部主动折叠（思考折回预览、代码块收起等）使条目持续
 * 变矮，旧峰值不应继续把条目锁在展开旧高、下半残留保留空白；清零后按当前固有高度回落，
 * 之后流式再增长时重新累积，尾片回退防抖不丢。
 */
@Composable
internal fun Modifier.retainHeightWhileStreaming(
    streaming: Boolean,
    resetSignal: Int = 0,
): Modifier {
    if (!streaming) return this
    val maxHeightPx = remember { mutableStateOf(0) }
    LaunchedEffect(resetSignal) { maxHeightPx.value = 0 }
    return this
        .onSizeChanged { size ->
            if (size.height > maxHeightPx.value) {
                maxHeightPx.value = size.height
            }
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val retained = maxHeightPx.value
            val resolved = max(placeable.height, retained)
                .coerceAtMost(constraints.maxHeight)
            layout(placeable.width, resolved) {
                placeable.place(0, 0)
            }
        }
}
