package io.github.lijiahua1024.dsnative.ui.session

import io.github.lijiahua1024.dsnative.shared.platform.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 轻提示桥：Android 端由 SessionView 监听 message StateFlow 渲染 Toast；
 * 桌面端先保留同一状态出口（供后续 Toast 浮层订阅），show 同时落到 Platform.toast 兜底输出。
 */
object DsToast {
    val message: StateFlow<String?> = MutableStateFlow(null)

    fun show(text: String) {
        (message as MutableStateFlow<String?>).value = text
        Platform.toast(text)
    }

    fun clear() {
        (message as MutableStateFlow<String?>).value = null
    }
}
