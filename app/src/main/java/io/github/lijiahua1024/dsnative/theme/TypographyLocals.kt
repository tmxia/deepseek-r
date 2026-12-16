package io.github.lijiahua1024.dsnative.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily

/** 正文西文/中文字体族；默认兜底系统族，由各端主题装载实际字体后 provides。 */
val LocalDsFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

/** 代码/公式等宽字体族；默认兜底系统等宽族。 */
val LocalDsMonoFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }
