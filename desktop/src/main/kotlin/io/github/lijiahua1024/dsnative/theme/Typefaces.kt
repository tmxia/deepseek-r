package io.github.lijiahua1024.dsnative.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import io.github.lijiahua1024.dsnative.data.FontFamilyPreference

/**
 * 字体族出口，签名与安卓端对齐。
 *
 * 桌面端自定义 ttf（SF Pro / 苹方衍生 / SF Mono 四档）须经 compose-resources 的
 * `Res.font` 管线装载（androidx Font 工厂在 JVM 端不暴露 File/URL 重载）；该接入随
 * compose-resources 资源专项落地，本阶段先回退系统默认/等宽族，不改变出口与调用契约。
 */
@Composable
fun bodyFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) FontFamily.Default else FontFamily.Default

@Composable
fun monoFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) FontFamily.Monospace else FontFamily.Monospace
