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













private const val INTRINSIC_HEIGHT_CAP_PX = 32000

private val IntrinsicHeightGuardPolicy = object : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        // 父级在垂直方向未设上限时（LazyColumn/滚动容器），约束会把 Inf 哨兵值一路带下去，
        // 内容超长时子树会算出三万多像素的高度再被塞进 Constraints，触发
        // "Can't represent a width of ... and height of ... in Constraints" 崩溃。
        // 下传约束的高限/下限与回传高度一律钳到上限，不论父级是否给出无限高或偏高下限，
        // 避免越界高度从 Guard 层透出去。父级已给的固定/更小约束不受影响。
        val cap = INTRINSIC_HEIGHT_CAP_PX
        val maxH = constraints.maxHeight.coerceAtMost(cap)
        val minH = constraints.minHeight.coerceAtMost(maxH)
        val capped = Constraints(
            minWidth = constraints.minWidth,
            maxWidth = constraints.maxWidth,
            minHeight = minH,
            maxHeight = maxH,
        )
        val placeable = measurables.firstOrNull()?.measure(capped)
        val childH = (placeable?.height ?: 0).coerceAtMost(cap)
        io.github.lijiahua1024.dsnative.data.FrameTrace.recordHeight("guardBody", childH)
        if (constraints.maxHeight > cap) {
            io.github.lijiahua1024.dsnative.data.DebugLog.log(
                "trace",
                "guardCap origMaxH=${constraints.maxHeight} childH=$childH",
            )
        }
        return layout(placeable?.width ?: 0, childH) {
            placeable?.placeRelative(0, 0)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.firstOrNull()
        ?.minIntrinsicHeight(width)
        ?.coerceAtMost(INTRINSIC_HEIGHT_CAP_PX) ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.firstOrNull()
        ?.maxIntrinsicHeight(width)
        ?.coerceAtMost(INTRINSIC_HEIGHT_CAP_PX) ?: 0
}





@Composable
internal fun IntrinsicHeightGuard(content: @Composable () -> Unit) {
    Layout(content = content, measurePolicy = IntrinsicHeightGuardPolicy)
}
