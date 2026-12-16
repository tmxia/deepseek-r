package io.github.lijiahua1024.dsnative.theme

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.FontFamilyPreference

/**
 * 原生输入框（EditText 桥接）使用的正文 Typeface。
 * 加载 `body_family` font family，引用与正文 Compose bodyFamily regular 档同一批打包 ttf：
 * 西文/数字/希腊（sfpro_regular）在前，缺字回退简体中文（pf_sc_regular）。ResourcesCompat
 * 按 SDK 分发多枚回退链：29+ CustomFallbackBuilder、26-28 WeightTypefaceApi26、21-25 反射
 * framework 私有 FontFamily 累加枚；仍缺的生僻字/扩展字形由系统 Paint 自动回退。
 * 返回 null 时调用方使用 Typeface.DEFAULT。
 *
 * 注：Compose 层打包正文体/等宽族已下沉 shared commonMain（见 TypefacesCommon.kt，
 * 经 compose-resources 跨端装载），本函数仅供 android 原生 EditText 桥接，保留 res/font 资源。
 */
@Composable
fun bodyTypeface(pref: FontFamilyPreference): Typeface? {
    if (pref != FontFamilyPreference.IOS) return null
    val ctx = LocalContext.current
    return remember(pref) {
        runCatching { ResourcesCompat.getFont(ctx, R.font.body_family) }.getOrNull()
    }
}
