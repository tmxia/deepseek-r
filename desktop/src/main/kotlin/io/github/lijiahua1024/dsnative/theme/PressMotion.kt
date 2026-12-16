package io.github.lijiahua1024.dsnative.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 按压态颜色过渡：按下显示原色，松开淡出到透明。跨端复用。 */
@Composable
fun pressTint(pressed: Boolean, color: Color): Color =
    animateColorAsState(
        if (pressed) color else color.copy(alpha = 0f),
        tween(200),
        label = "pressTint",
    ).value

/** 按压态透明度过渡：按下用 [pressedAlpha]，松开回到 [restAlpha]。跨端复用。 */
@Composable
fun pressAlpha(pressed: Boolean, pressedAlpha: Float, restAlpha: Float = 1f): Float =
    animateFloatAsState(
        if (pressed) pressedAlpha else restAlpha,
        tween(200),
        label = "pressAlpha",
    ).value
