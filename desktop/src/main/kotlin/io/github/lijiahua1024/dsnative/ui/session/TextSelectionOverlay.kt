package io.github.lijiahua1024.dsnative.ui.session

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 划词选择浮层占位。app TextSelectionOverlay.kt（263 行，跟手平移 + 剪贴板操作）尚未平移；
 * 当前空 Box 保证 SessionView 状态链编译贯通。真实划词手柄/菜单/跟手动画随 #619 平移。
 */
@Composable
fun TextSelectionOverlay(
    text: String,
    onClose: () -> Unit,
) {
    Box(Modifier)
}
