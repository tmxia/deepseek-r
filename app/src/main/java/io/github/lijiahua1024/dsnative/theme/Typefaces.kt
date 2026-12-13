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
 * - 西文/数字/半角标点：Onest（打包三档 400/500/700，x-height 贴近 SF Pro）
 * - 简体中文：打包苹方衍生三档（可变轴实例化 + GB2312 子集），同字重排在 Onest 之后回退命中
 *   正文 450（Regular+50）、强调 550（Medium+50）、粗体 750（Bold+50）
 * - 代码等宽：系统默认 Monospace（未打包等宽字体）
 * 注：苹方档为 Apple 专有字形衍生，版权风险由项目自行承担，见 assets/fonts/LICENSE-FONTS.txt。
 */
private val iosBodyFamily = FontFamily(
    Font(R.font.onest_regular, FontWeight.Normal),
    Font(R.font.pf_sc_regular, FontWeight.Normal),
    Font(R.font.onest_medium, FontWeight.Medium),
    Font(R.font.pf_sc_medium, FontWeight.Medium),
    Font(R.font.onest_bold, FontWeight.Bold),
    Font(R.font.pf_sc_bold, FontWeight.Bold),
)

@Composable
fun bodyFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosBodyFamily else FontFamily.Default

@Composable
fun monoFontFamily(pref: FontFamilyPreference): FontFamily = FontFamily.Monospace

/**
 * 原生输入框（EditText 桥接）使用的正文 Typeface。
 * 取打包苹方中文正文档（轴值 450）；缺字形（西文、希腊、生僻字等）由系统 Paint 自动回退。
 * 返回 null 时调用方使用 Typeface.DEFAULT。
 * 注：29+ 的 CustomFallbackBuilder 自定义回退链在当前编译 stub 下不可用，
 * 原生输入框字族一致性列入真机复核。
 */
@Composable
fun bodyTypeface(pref: FontFamilyPreference): Typeface? {
    if (pref != FontFamilyPreference.IOS) return null
    val ctx = LocalContext.current
    return remember(pref) {
        runCatching { ResourcesCompat.getFont(ctx, R.font.pf_sc_regular) }.getOrNull()
    }
}
