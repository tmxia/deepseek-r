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
 * iOS 观感开源套装（均为 SIL OFL 可商用字体，不含任何苹果专有字体）：
 * - 西文/数字/标点：Inter（高 x-height，屏幕中性人文）
 * - 简体中文：Noto Sans SC 全量（近苹方）
 * - 代码等宽：Geist Mono（近 SF Mono；Inter 无官方等宽，故保留）
 * 其余语言/生僻字交由系统字体回退。
 */
private val iosBodyFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.noto_sc_regular, FontWeight.Normal),
    Font(R.font.noto_sc_bold, FontWeight.Bold),
)

private val iosMonoFamily = FontFamily(
    Font(R.font.geistmono_regular, FontWeight.Normal),
    Font(R.font.geistmono_medium, FontWeight.Medium),
    Font(R.font.geistmono_bold, FontWeight.Bold),
)

@Composable
fun bodyFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosBodyFamily else FontFamily.Default

@Composable
fun monoFontFamily(pref: FontFamilyPreference): FontFamily =
    if (pref == FontFamilyPreference.IOS) iosMonoFamily else FontFamily.Monospace

/**
 * 原生输入框（EditText 桥接）使用的正文 Typeface。
 * 取 Inter 作为主字体；缺字形（中文、希腊等）由系统 Paint 自动回退到设备字体。
 * 返回 null 时调用方使用 Typeface.DEFAULT。
 * 注：29+ 的 CustomFallbackBuilder 自定义回退链在当前编译 stub 下不可用，
 * 中文 Noto 套装主要作用于 Compose 正文/代码层；原生输入框字族一致性列入真机复核。
 */
@Composable
fun bodyTypeface(pref: FontFamilyPreference): Typeface? {
    if (pref != FontFamilyPreference.IOS) return null
    val ctx = LocalContext.current
    return remember(pref) {
        runCatching { ResourcesCompat.getFont(ctx, R.font.inter_regular) }.getOrNull()
    }
}
