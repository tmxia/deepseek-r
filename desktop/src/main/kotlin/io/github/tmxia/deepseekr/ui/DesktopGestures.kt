package io.github.tmxia.deepseekr.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.onClick
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton

/** 桌面端无侧边栏手势拖拽冲突，抽屉排除区为空实现；接入桌面侧边栏后再补节点总线。 */
fun Modifier.excludeFromDrawerGesture(): Modifier = this

/**
 * 桌面端鼠标右键（次要按键）回调，替代安卓长按唤起上下文/操作菜单。仅桌面工程使用；
 * 安卓端仍走 onLongPress/onLongClick。回调经 rememberUpdatedState 取最新值，避免
 * 重组时 lambda 变化导致监听器重建；matcher 限定鼠标右键，不影响左键点击与滚动。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier {
    val current by rememberUpdatedState(onClick)
    return this.onClick(
        matcher = PointerMatcher.mouse(PointerButton.Secondary),
        onClick = { current() },
    )
}
