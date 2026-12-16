package io.github.lijiahua1024.dsnative.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.lijiahua1024.dsnative.data.ChatStore
import io.github.lijiahua1024.dsnative.data.SettingsStore

/**
 * API Key 录入屏占位。app Settings.kt:82 `ApiKeyScreen` 真实表单（本地校验/保存 apiKey）
 * 随 g8 Settings.kt 整段平移；当前空 Box 保证 App 装配层编译贯通。
 */
@Composable
fun ApiKeyScreen(settings: SettingsStore) {
    Box(Modifier)
}

/**
 * 设置页占位。app Settings.kt:175 `AndroidSettings`（主题/语言/模型/语音/安全等级/
 * 头像/登出/日志等整组面板）随 g8 平移；bgAlpha/contentAlpha/contentShiftDp/根回滑回调
 * 形参先对齐签名，真实 TwoPhase 跟随动画随设置页落地。
 */
@Composable
fun AndroidSettings(
    settings: SettingsStore,
    chatStore: ChatStore,
    bgAlpha: () -> Float = { 1f },
    contentAlpha: () -> Float = { 1f },
    contentShiftDp: () -> Float = { 0f },
    onRootBackProgress: (Float) -> Unit = {},
    onRootBackCommit: () -> Unit = {},
    onRootBackCancel: () -> Unit = {},
    onBack: () -> Unit,
) {
    Box(Modifier)
}
