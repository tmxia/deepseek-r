package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints

/**
 * 测量透传包装：长代码 / 长文本不做任何高度封顶，内容按固有尺寸完整渲染。
 *
 * 历史上这里按 32000px 钳制下传约束与回传高度，是为规避 Constraints 位宽越界闪退；
 * 但封顶会把超出部分硬裁掉，长消息底部代码/文本丢失。越界闪退的真正根治已在渲染链路
 * 上移除 IntrinsicSize 固有测量入口完成，本层不再参与高度钳制，仅原样透传约束、回传
 * 子树尺寸，并保留高度打点用于观测。
 */
private val IntrinsicHeightGuardPolicy = object : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurables.firstOrNull()?.measure(constraints)
        val childH = placeable?.height ?: 0
        io.github.lijiahua1024.dsnative.data.FrameTrace.recordHeight("guardBody", childH)
        return layout(placeable?.width ?: 0, childH) {
            placeable?.placeRelative(0, 0)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.firstOrNull()
        ?.minIntrinsicHeight(width) ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.firstOrNull()
        ?.maxIntrinsicHeight(width) ?: 0
}

@Composable
internal fun IntrinsicHeightGuard(content: @Composable () -> Unit) {
    Layout(content = content, measurePolicy = IntrinsicHeightGuardPolicy)
}
