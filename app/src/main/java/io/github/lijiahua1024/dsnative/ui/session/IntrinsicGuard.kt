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
        val placeable = measurables.firstOrNull()?.measure(constraints)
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
