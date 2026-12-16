package io.github.lijiahua1024.dsnative.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

/**
 * 桌面可点击控件悬停时显示手型指针。桌面工程独立使用；安卓端由系统在可点控件上自带光标，
 * 该修饰只在 Compose Desktop 生效。挂在 clickable/可点 Box 的修饰链上即可，不改变点击行为。
 */
fun Modifier.handCursor(): Modifier =
    this.pointerHoverIcon(PointerIcon.Hand)
