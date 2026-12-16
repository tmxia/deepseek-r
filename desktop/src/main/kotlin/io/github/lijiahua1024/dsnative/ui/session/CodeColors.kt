package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.ui.graphics.Color
import io.github.lijiahua1024.dsnative.theme.DsColors

internal class CodeColors(
    val plain: Color,
    val comment: Color,
    val keyword: Color,
    val function: Color,
    val string: Color,
    val number: Color,
    val boolean: Color,
    val property: Color,
    val className: Color,
)

// 分类对齐 hljs token 名：root/comment/keyword/title.function_/string/number/attr/title.class_。
// 亮色 plain 按官方 APK 截图实测墨色定标为近黑；其余 token 沿用 Atom One Light/Dark 分类色。
internal fun codeColors(c: DsColors): CodeColors =
    if (c.dark) CodeColors(
        plain = Color(0xFFABB2BF), comment = Color(0xFF5C6370),
        keyword = Color(0xFFC678DD), function = Color(0xFF61AEEE),
        string = Color(0xFF98C379), number = Color(0xFFD19A66),
        boolean = Color(0xFF61AEEE), property = Color(0xFFD19A66),
        className = Color(0xFFE6C07B),
    ) else CodeColors(
        plain = Color(0xFF1B1C1F), comment = Color(0xFFA0A1A7),
        keyword = Color(0xFFA626A4), function = Color(0xFF4078F2),
        string = Color(0xFF50A14F), number = Color(0xFF986801),
        boolean = Color(0xFF4078F2), property = Color(0xFF986801),
        className = Color(0xFF4078F2),
    )
