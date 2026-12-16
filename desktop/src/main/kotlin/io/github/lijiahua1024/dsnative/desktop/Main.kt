package io.github.lijiahua1024.dsnative.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.lijiahua1024.dsnative.api.ApiBase
import io.github.lijiahua1024.dsnative.api.ApiOrigin
import io.github.lijiahua1024.dsnative.data.ChatStore
import io.github.lijiahua1024.dsnative.data.CrashLog
import io.github.lijiahua1024.dsnative.data.DebugLog
import io.github.lijiahua1024.dsnative.data.KvMigrator
import io.github.lijiahua1024.dsnative.data.MemoryStore
import io.github.lijiahua1024.dsnative.data.RoleStore
import io.github.lijiahua1024.dsnative.data.SettingsStore
import io.github.lijiahua1024.dsnative.ui.App
import io.github.lijiahua1024.dsnative.ui.session.prewarmMarkdownParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 桌面独立工程入口。对齐 Android DeepSeekApp.onCreate 的初始化顺序：崩溃捕获 →
 * API 起源 → 旧数据迁移 → 设置/记忆/角色库 → 调试开关 → 会话存储，随后装配 [App]。
 * 桌面无 Application/Activity 句柄，平台句柄类入参传 null，由各平台副本空实现兜底。
 */
fun main() = application {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    val settings = remember {
        CrashLog.install(null)
        ApiOrigin.init(null)
        ApiBase.originProvider = { ApiOrigin.get() }
        KvMigrator.migrateLegacySp(null)
        val store = SettingsStore()
        MemoryStore.init()
        RoleStore.init()
        DebugLog.enabled = store.debugMode.value
        store
    }
    val chatStore = remember { ChatStore(settings, scope) }

    // 后台预热 markdown 解析器；与 app onCreate 的 prewarmMarkdownParser 对齐。
    // preloadVectorIcons 依赖 android vector resId 清单，桌面 IconLoader 按需解析并缓存，不做等价预热。
    scope.launch(Dispatchers.Default) { prewarmMarkdownParser() }
    // 前后台切换恢复中断流式（recoverInterruptedStreams）依赖 Activity 生命周期，桌面单窗口等价恢复随 #617；
    // ReadAloud.init / MMKV / Platform.attachContext 为 android 句柄初始化，桌面占位空实现兜底。

    Window(
        onCloseRequest = {
            // 对齐 app onStop：关闭前同步兜底落盘，异步 persist 来不及完成时结束态与流式渐进内容不丢。
            chatStore.persistAllBlocking()
            exitApplication()
        },
        title = "dsnative",
        state = rememberWindowState(),
    ) {
        App(settings, chatStore)
    }
}
