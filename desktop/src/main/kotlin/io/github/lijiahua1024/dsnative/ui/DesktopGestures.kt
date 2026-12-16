package io.github.lijiahua1024.dsnative.ui

import androidx.compose.ui.Modifier

/** 桌面端无侧边栏手势拖拽冲突，抽屉排除区为空实现；接入桌面侧边栏后再补节点总线。 */
fun Modifier.excludeFromDrawerGesture(): Modifier = this
