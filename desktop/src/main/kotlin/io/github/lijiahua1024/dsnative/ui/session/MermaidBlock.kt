package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.lijiahua1024.dsnative.theme.DsColors
import io.github.lijiahua1024.dsnative.theme.DsTheme

/**
 * Mermaid 图块占位：Android 端走 KCEF/WebView 加载 mermaid.js 渲染并截图；
 * 桌面等价（KCEF + mermaid.js 截图链路）随 #619 专项落地。当前回退到 [highlight] 纯文本代码视图，
 * 保证源码可读、入口不降级缺失。
 */
@Composable
fun MermaidCodeBlock(
    literal: String,
    streaming: Boolean,
    c: DsColors,
    lang: String = "",
    highlight: @Composable (String) -> Unit,
) {
    highlight(literal)
}

/** Mermaid 全屏页占位：渲染链路待 #619；当前仅提示文案，关闭由宿主顶栏/手势触发。 */
@Composable
internal fun MermaidFullscreenPage(
    raw: String,
    lang: String,
    onDismiss: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(DsTheme.colors.bgBase)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Text(
                "Mermaid preview is not available on desktop yet",
                color = DsTheme.colors.labelSecondary,
            )
        }
    }
}
