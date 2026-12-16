package io.github.lijiahua1024.dsnative.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.lijiahua1024.dsnative.data.FontFamilyPreference
import io.github.lijiahua1024.dsnative.res.Res
import io.github.lijiahua1024.dsnative.res.pf_sc_bold
import io.github.lijiahua1024.dsnative.res.pf_sc_medium
import io.github.lijiahua1024.dsnative.res.pf_sc_regular
import io.github.lijiahua1024.dsnative.res.pf_sc_semibold
import io.github.lijiahua1024.dsnative.res.sf_mono_bold
import io.github.lijiahua1024.dsnative.res.sf_mono_medium
import io.github.lijiahua1024.dsnative.res.sf_mono_regular
import io.github.lijiahua1024.dsnative.res.sf_mono_semibold
import io.github.lijiahua1024.dsnative.res.sfpro_bold
import io.github.lijiahua1024.dsnative.res.sfpro_medium
import io.github.lijiahua1024.dsnative.res.sfpro_regular
import io.github.lijiahua1024.dsnative.res.sfpro_semibold
import org.jetbrains.compose.resources.Font

/**
 * iOS 观感套装（比例体沿 wght 轴实例化 450 / 550 / 600 / 750 四档；等宽 450 / 550 / 600 / 750）：
 * - 西文/数字/半角标点：SF Pro 轮廓（取自 PingFang-SF 合并可变字体的拉丁部分，沿 wght 轴实例化）
 * - 简体中文：打包苹方衍生四档（可变轴实例化 + GB2312 子集），同字重排在西文之后回退命中
 * - 代码等宽：打包 SF Mono 四档（相邻官方静态档双档 CFF2 可变轴真插值 450/550/600/750；
 *   个别轮廓拓扑冲突字形回退相邻官方静态轮廓）
 * 注：上述均为 Apple 专有字形衍生，版权风险由项目自行承担，见 LICENSE-FONTS.txt。
 *
 * 注意：compose-resources 的 `Font(FontResource, weight)` 为 @Composable 重载，
 * 字体族只能在 Composable 上下文内构造，不能提升为顶层 val。
 */
@Composable
private fun iosBodyFamily(): FontFamily = FontFamily(
    Font(Res.font.sfpro_regular, FontWeight.Normal),
    Font(Res.font.pf_sc_regular, FontWeight.Normal),
    Font(Res.font.sfpro_medium, FontWeight.Medium),
    Font(Res.font.pf_sc_medium, FontWeight.Medium),
    // SemiBold(600) 独立档：实例化自 PingFang-SF VF wght=600，西文 sfpro 与中文 pf_sc 成对，介于 medium 550 与 bold 750 之间。
    Font(Res.font.sfpro_semibold, FontWeight.SemiBold),
    Font(Res.font.pf_sc_semibold, FontWeight.SemiBold),
    Font(Res.font.sfpro_bold, FontWeight.Bold),
    Font(Res.font.pf_sc_bold, FontWeight.Bold),
)

@Composable
private fun iosMonoFamily(): FontFamily = FontFamily(
    Font(Res.font.sf_mono_regular, FontWeight.Normal),
    Font(Res.font.sf_mono_medium, FontWeight.Medium),
    Font(Res.font.sf_mono_semibold, FontWeight.SemiBold),
    Font(Res.font.sf_mono_bold, FontWeight.Bold),
)

@Composable
fun bodyFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosBodyFamily() else FontFamily.Default

@Composable
fun monoFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosMonoFamily() else FontFamily.Monospace
