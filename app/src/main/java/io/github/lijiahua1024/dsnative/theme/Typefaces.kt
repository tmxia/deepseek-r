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
 * iOS 观感套装（三族均沿字重轴插值 +50，打包 450 / 550 / 750）：
 * - 西文/数字/半角标点：SF Pro 轮廓（取自 PingFang-SF 合并可变字体的拉丁部分，沿 wght 轴实例化）
 * - 简体中文：打包苹方衍生三档（可变轴实例化 + GB2312 子集），同字重排在西文之后回退命中
 * - 代码等宽：打包 SF Mono 三档（相邻官方静态档双档 CFF2 可变轴真插值 450/550/750；
 *   个别轮廓拓扑冲突字形回退相邻官方静态轮廓）
 * 注：上述均为 Apple 专有字形衍生，版权风险由项目自行承担，见 assets/fonts/LICENSE-FONTS.txt。
 */
private val iosBodyFamily = FontFamily(
    Font(R.font.sfpro_regular, FontWeight.Normal),
    Font(R.font.pf_sc_regular, FontWeight.Normal),
    Font(R.font.sfpro_medium, FontWeight.Medium),
    Font(R.font.pf_sc_medium, FontWeight.Medium),
    // SemiBold 复用中粗档：避免请求 600 时族内无对应条目，平局落到 Bold 粗档而被二次加粗。
    Font(R.font.sfpro_medium, FontWeight.SemiBold),
    Font(R.font.pf_sc_medium, FontWeight.SemiBold),
    Font(R.font.sfpro_bold, FontWeight.Bold),
    Font(R.font.pf_sc_bold, FontWeight.Bold),
)

private val iosMonoFamily = FontFamily(
    Font(R.font.sf_mono_regular, FontWeight.Normal),
    Font(R.font.sf_mono_medium, FontWeight.Medium),
    Font(R.font.sf_mono_medium, FontWeight.SemiBold),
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
