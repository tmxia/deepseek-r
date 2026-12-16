package io.github.lijiahua1024.dsnative.theme

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentEnforcement
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 缺失图标时的空 painter，避免组件崩溃；正常打包的图标均由 IconLoader 命中。 */
private val EmptyPainter: Painter = object : Painter() {
    override val intrinsicSize: Size = Size.Unspecified
    override fun DrawScope.onDraw() {}
}

/** 按桌面图标 key（[io.github.lijiahua1024.dsnative.R.drawable]）取 painter，解析结果在 IconLoader 内缓存。 */
@Composable
fun dsPainterResource(name: String): Painter {
    val vector: ImageVector? = remember(name) { IconLoader.imageVector(name) }
    return vector?.let { rememberVectorPainter(it) } ?: EmptyPainter
}

object DsTheme {
    val colors: DsColors
        @Composable get() = LocalDsColors.current
    val fontFamily: FontFamily
        @Composable get() = LocalDsFontFamily.current
    val monoFamily: FontFamily
        @Composable get() = LocalDsMonoFamily.current

    @Composable
    fun pressTint(pressed: Boolean, color: Color): Color =
        io.github.lijiahua1024.dsnative.theme.pressTint(pressed, color)

    @Composable
    fun pressAlpha(pressed: Boolean, pressedAlpha: Float, restAlpha: Float = 1f): Float =
        io.github.lijiahua1024.dsnative.theme.pressAlpha(pressed, pressedAlpha, restAlpha)
}

/**
 * 柔阴影。安卓侧用 BlurMaskFilter 画模糊圆角矩形；桌面无 framework 模糊滤镜，
 * 以 Compose 内置 shadow 按同半径/偏移/颜色兜底，观感接近，不改变交互与布局。
 */
fun Modifier.softShadow(
    cornerRadius: Dp,
    blurRadius: Dp,
    offsetY: Dp = 0.dp,
    offsetX: Dp = 0.dp,
    color: Color = Color.Black.copy(alpha = 0.08f),
): Modifier = if (color.alpha <= 0f) this else this.then(
    Modifier.shadow(
        elevation = blurRadius,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius),
        clip = false,
        ambientColor = color,
        spotColor = color,
    )
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun DsTheme(
    colors: DsColors,
    bodyFamily: FontFamily = FontFamily.Default,
    monoFamily: FontFamily = FontFamily.Monospace,
    content: @Composable () -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDsColors provides colors,
        LocalDsFontFamily provides bodyFamily,
        LocalDsMonoFamily provides monoFamily,
        LocalTextStyle provides TextStyle(fontFamily = bodyFamily),
        LocalMinimumInteractiveComponentEnforcement provides false,
    ) { content() }
}
