package io.github.tmxia.deepseekr.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import io.github.tmxia.deepseekr.api.ApiBase
import io.github.tmxia.deepseekr.api.ApiOrigin
import io.github.tmxia.deepseekr.data.ChatStore
import io.github.tmxia.deepseekr.data.CrashLog
import io.github.tmxia.deepseekr.data.DebugLog
import io.github.tmxia.deepseekr.data.KvMigrator
import io.github.tmxia.deepseekr.data.MemoryStore
import io.github.tmxia.deepseekr.data.RoleStore
import io.github.tmxia.deepseekr.data.SettingsStore
import io.github.tmxia.deepseekr.ui.App
import io.github.tmxia.deepseekr.ui.session.prewarmMarkdownParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.imageio.ImageIO

/**
 * 桌面独立工程入口。对齐 Android DeepSeekApp.onCreate 的初始化顺序：崩溃捕获 →
 * API 起源 → 旧数据迁移 → 设置/记忆/角色库 → 调试开关 → 会话存储，随后装配 [App]。
 * 桌面无 Application/Activity 句柄，平台句柄类入参传 null，由各平台副本空实现兜底。
 */
fun main() {
    // 冷启动分段计时：入口 → 装配 settings/Store → 构造 ChatStore → 首帧进入 Window，
    // 落盘 boot-trace 供真机复跑定位阻塞阶段（单位 ms）。
    val t0 = System.nanoTime()
    application {
    // 渲染后端：Windows 上 skiko 默认 DirectX。部分显卡/驱动的 D3D 在 Skia 下会出现渲染
    // 瑕疵（界面子树成片空白、遮罩揭罩后不重绘），JetBrains 官方 workaround 即改走 OPENGL/
    // SOFTWARE。这里在未被环境变量/系统属性显式指定时，Windows 默认走 OPENGL 硬件后端；
    // 需要回退 D3D 或强制 SOFTWARE 时由 SKIKO_RENDER_API / skiko.renderApi 覆盖。
    // 必须在 skiko 渲染上下文创建（首个 Window）之前设置。
    runCatching {
        val explicit = System.getenv("SKIKO_RENDER_API")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("skiko.renderApi")
        when {
            !explicit.isNullOrBlank() -> System.setProperty("skiko.renderApi", explicit)
            System.getProperty("os.name", "").startsWith("Windows") ->
                System.setProperty("skiko.renderApi", "OPENGL")
        }
    }
    // 启动诊断：落盘 OS/JVM/生效渲染后端/环境覆盖来源，便于真机复跑后判定白屏是否与
    // 后端类别相关、以及安装包是否为本轮新包（build 标记）。
    runCatching {
        val api = System.getProperty("skiko.renderApi") ?: "(unset)"
        DebugLog.persist(
            "boot",
            "os=${System.getProperty("os.name")} ${System.getProperty("os.arch")} " +
                "jvm=${System.getProperty("java.version")} renderApi=$api " +
                "env=${System.getenv("SKIKO_RENDER_API") ?: "-"} build=boot-diag-20261217",
        )
    }
    // 启动期扫描 ImageIO 服务注册表，全局注册 TwelveMonkeys webp reader（头像/附件解码均可发现）。
    runCatching { ImageIO.scanForPlugins() }
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    var tBoot0 = 0L
    var tBoot1 = 0L
    var tBoot2 = 0L
    var tBoot3 = 0L
    val settings = remember {
        CrashLog.install(null)
        ApiOrigin.init(null)
        ApiBase.originProvider = { ApiOrigin.get() }
        KvMigrator.migrateLegacySp(null)
        tBoot0 = System.nanoTime()
        val store = SettingsStore()
        tBoot1 = System.nanoTime()
        MemoryStore.init()
        tBoot2 = System.nanoTime()
        RoleStore.init()
        tBoot3 = System.nanoTime()
        DebugLog.enabled = store.debugMode.value
        store
    }
    val t1 = System.nanoTime()
    val chatStore = remember { ChatStore(settings, scope) }
    val t2 = System.nanoTime()

    // 后台预热 markdown 解析器与核心矢量图标；与 app onCreate 的 prewarmMarkdownParser /
    // preloadVectorIcons 对齐。图标解析结果由 IconLoader 按文件名缓存，预热仅提前缓存时机，不改渲染结果。
    scope.launch(Dispatchers.Default) {
        prewarmMarkdownParser()
        io.github.tmxia.deepseekr.theme.IconLoader.preloadCoreIcons()
    }
    // ReadAloud.init / MMKV / Platform.attachContext 为 android 句柄初始化，桌面占位空实现兜底。

    Window(
        onCloseRequest = {
            // 对齐 app onStop：关闭前同步兜底落盘，异步 persist 来不及完成时结束态与流式渐进内容不丢。
            chatStore.persistAllBlocking()
            exitApplication()
        },
        title = "DeepSeek-R",
        icon = painterResource("app-icon-256.png"),
        state = rememberWindowState(size = DpSize(1280.dp, 800.dp)),
    ) {
        // 桌面窗口最小尺寸，避免被拖成手机窄窗导致侧边栏/抽屉布局错乱。
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(960, 600) }
        // 首帧进入 Window：汇总入口→settings/Store→ChatStore→首帧各段耗时（ms），落盘 boot-trace。
        LaunchedEffect(Unit) {
            val t3 = System.nanoTime()
            runCatching {
                fun ms(n: Long) = (n / 1_000_000).toString()
                DebugLog.persist(
                    "boot-trace",
                    "total=${ms(t3 - t0)} settings=${ms(t1 - t0)} chatStore=${ms(t2 - t1)} firstFrame=${ms(t3 - t2)} " +
                        "| preInit=${ms(tBoot0 - t0)} store=${ms(tBoot1 - tBoot0)} " +
                        "memory=${ms(tBoot2 - tBoot1)} role=${ms(tBoot3 - tBoot2)}",
                )
            }
        }
        // 对齐 app Activity 回前台：窗口失焦（切走/最小化）标记 enteredBackground，重新获焦时
        // 恢复本地中断、可续写的流式回复；首启获焦未失焦不触发，等价 onCreate 不调 recover。
        var enteredBackground by remember { mutableStateOf(false) }
        DisposableEffect(window) {
            val listener = object : WindowAdapter() {
                override fun windowLostFocus(e: WindowEvent?) { enteredBackground = true }
                override fun windowGainedFocus(e: WindowEvent?) {
                    if (enteredBackground) {
                        enteredBackground = false
                        chatStore.recoverInterruptedStreams()
                    }
                }
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        App(settings, chatStore)
    }
    }
}
