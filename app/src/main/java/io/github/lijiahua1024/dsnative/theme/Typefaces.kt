package io.github.lijiahua1024.dsnative.theme

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.data.FontFamilyPreference

/**
 * iOS 观感套装：
 * - 西文/数字/标点（正文）：Onest（比例体，x-height 与 SF 重合，字怀开阔、笔画柔和）
 * - 简体中文：Noto Sans SC 全量（近苹方）
 * - 代码等宽：SF Mono（Apple 专有等宽字体；本项目按自身决策打包，版权风险由项目承担）
 * 其余语言/生僻字交由系统字体回退。
 */
private val iosBodyFamily = FontFamily(
    Font(R.font.onest_regular, FontWeight.Normal),
    Font(R.font.onest_medium, FontWeight.Medium),
    Font(R.font.onest_bold, FontWeight.Bold),
    Font(R.font.noto_sc_regular, FontWeight.Normal),
    Font(R.font.noto_sc_bold, FontWeight.Bold),
)

private val iosMonoFamily = FontFamily(
    Font(R.font.sf_mono_regular, FontWeight.Normal),
    Font(R.font.sf_mono_medium, FontWeight.Medium),
    Font(R.font.sf_mono_bold, FontWeight.Bold),
)

@Composable
fun bodyFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosBodyFamily else FontFamily.Default

@Composable
fun monoFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosMonoFamily else FontFamily.Monospace

/**
 * 原生输入框（EditText 桥接）使用的正文 Typeface。
 * 取 Onest 作为主字体；缺字形（中文、希腊等）由系统 Paint 自动回退到设备字体。
 * 返回 null 时调用方使用 Typeface.DEFAULT。
 * 注：29+ 的 CustomFallbackBuilder 自定义回退链在当前编译 stub 下不可用，
 * 中文 Noto 套装主要作用于 Compose 正文/代码层；原生输入框字族一致性列入真机复核。
 */
@Composable
fun bodyTypeface(pref: FontFamilyPreference): Typeface? {
    if (pref != FontFamilyPreference.IOS) return null
    val ctx = LocalContext.current
    return remember(pref) {
        runCatching { ResourcesCompat.getFont(ctx, R.font.onest_regular) }.getOrNull()
    }
}
