package io.github.lijiahua1024.dsnative.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap

private val preloadedVectors = ConcurrentHashMap<Int, ImageVector>()


fun preloadVectorIcons(context: android.content.Context, vararg ids: Int) {
    val res = context.resources
    val theme = context.theme
    for (id in ids) {
        if (!preloadedVectors.containsKey(id)) {
            runCatching { ImageVector.vectorResource(theme, res, id) }
                .getOrNull()
                ?.let { preloadedVectors[id] = it }
        }
    }
}

@Composable
fun dsPainterResource(resId: Int): Painter {
    val cached = preloadedVectors[resId]
    if (cached != null) return rememberVectorPainter(cached)
    return androidx.compose.ui.res.painterResource(resId)
}


val LocalDsFontFamily = androidx.compose.runtime.staticCompositionLocalOf<
        androidx.compose.ui.text.font.FontFamily> {
    androidx.compose.ui.text.font.FontFamily.Default
}
val LocalDsMonoFamily = androidx.compose.runtime.staticCompositionLocalOf<
        androidx.compose.ui.text.font.FontFamily> {
    androidx.compose.ui.text.font.FontFamily.Monospace
}
val LocalDsBodyTypeface = androidx.compose.runtime.staticCompositionLocalOf<
        android.graphics.Typeface?> { null }

object DsTheme {
    val colors: DsColors
        @androidx.compose.runtime.Composable get() = LocalDsColors.current
    val fontFamily: androidx.compose.ui.text.font.FontFamily
        @androidx.compose.runtime.Composable get() = LocalDsFontFamily.current
    val monoFamily: androidx.compose.ui.text.font.FontFamily
        @androidx.compose.runtime.Composable get() = LocalDsMonoFamily.current
    val bodyTypeface: android.graphics.Typeface?
        @androidx.compose.runtime.Composable get() = LocalDsBodyTypeface.current

    

    @androidx.compose.runtime.Composable
    fun pressTint(pressed: Boolean, color: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color =
        androidx.compose.animation.animateColorAsState(
            if (pressed) color else color.copy(alpha = 0f),
            androidx.compose.animation.core.tween(200), label = "pressTint",
        ).value

    
    @androidx.compose.runtime.Composable
    fun pressAlpha(pressed: Boolean, pressedAlpha: Float, restAlpha: Float = 1f): Float =
        androidx.compose.animation.core.animateFloatAsState(
            if (pressed) pressedAlpha else restAlpha,
            androidx.compose.animation.core.tween(200), label = "pressAlpha",
        ).value
}


fun Modifier.softShadow(
    cornerRadius: Dp,
    blurRadius: Dp,
    offsetY: Dp = 0.dp,
    offsetX: Dp = 0.dp,
    color: Color = Color.Black.copy(alpha = 0.08f),
): Modifier = if (color.alpha <= 0f) this else this.drawWithCache {
    val paint = androidx.compose.ui.graphics.Paint().also { p ->
        val fw = p.asFrameworkPaint()
        fw.isAntiAlias = true
        fw.color = color.toArgb()
        fw.maskFilter = android.graphics.BlurMaskFilter(
            blurRadius.toPx().coerceAtLeast(1f),
            android.graphics.BlurMaskFilter.Blur.NORMAL,
        )
    }
    val dx = offsetX.toPx()
    val dy = offsetY.toPx()
    val r = cornerRadius.toPx()
    onDrawBehind {
        drawIntoCanvas { canvas ->
            canvas.drawRoundRect(dx, dy, size.width + dx, size.height + dy, r, r, paint)
        }
    }
}

@androidx.compose.runtime.Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun DsTheme(
    colors: DsColors,
    bodyFamily: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily.Default,
    monoFamily: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
    bodyTypeface: android.graphics.Typeface? = null,
    content: @androidx.compose.runtime.Composable () -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDsColors provides colors,
        LocalDsFontFamily provides bodyFamily,
        LocalDsMonoFamily provides monoFamily,
        LocalDsBodyTypeface provides bodyTypeface,
        androidx.compose.material3.LocalTextStyle provides
            androidx.compose.ui.text.TextStyle(fontFamily = bodyFamily),
        androidx.compose.material3.LocalMinimumInteractiveComponentEnforcement provides false,
    ) { content() }
}
