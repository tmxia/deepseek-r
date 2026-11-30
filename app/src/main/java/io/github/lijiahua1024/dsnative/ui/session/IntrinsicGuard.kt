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

// 封顶命中计数，仅用于日志节流：每 60 次落一条，避免刷爆 200 条崩溃取证缓冲。
private var capHits = 0

private val IntrinsicHeightGuardPolicy = object : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        // 父级在垂直方向未设上限时（LazyColumn/滚动容器），约束会把 Inf 哨兵值一路带下去，
        // 内容超长时子树会算出三万多像素的高度再被塞进 Constraints，触发
        // "Can't represent a width of ... and height of ... in Constraints" 崩溃。
        // 这里对下传约束封顶；父级若已给出固定/更大下限则尊重原约束。
        val didCap = constraints.maxHeight > INTRINSIC_HEIGHT_CAP_PX &&
            constraints.minHeight <= INTRINSIC_HEIGHT_CAP_PX
        val capped = if (didCap) {
            Constraints(
                minWidth = constraints.minWidth,
                maxWidth = constraints.maxWidth,
                minHeight = constraints.minHeight,
                maxHeight = INTRINSIC_HEIGHT_CAP_PX,
            )
        } else constraints
        val placeable = measurables.firstOrNull()?.measure(capped)
        if (didCap) {
            // 崩溃取证：命中封顶说明确实存在「无限高父级 + 超长内容」路径。
            // 记录父级上限与子树实际高度，下次崩溃可用它证实/证伪三万级尺寸来源。
            if (capHits++ % 60 == 0) {
                io.github.lijiahua1024.dsnative.data.DebugLog.log(
                    "intrinsicCap",
                    "parentMaxH=${constraints.maxHeight} minH=${constraints.minHeight} " +
                        "childH=${placeable?.height} n=$capHits",
                )
            }
        }
        return layout(placeable?.width ?: 0, placeable?.height ?: 0) {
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
