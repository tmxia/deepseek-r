package io.github.tmxia.deepseekr.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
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
import io.github.tmxia.deepseekr.data.MainThreadWatchdog
import io.github.tmxia.deepseekr.data.MemoryStore
import io.github.tmxia.deepseekr.data.RoleStore
import io.github.tmxia.deepseekr.data.SettingsStore
import io.github.tmxia.deepseekr.shared.platform.Platform
import io.github.tmxia.deepseekr.ui.App
import io.github.tmxia.deepseekr.ui.session.prewarmMarkdownParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Toolkit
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
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main + CrashLog.exceptionHandler) }

    var tBoot0 = 0L
    var tBoot1 = 0L
    var tBoot2 = 0L
    var tBoot3 = 0L
    val settings = remember {
        CrashLog.install(null)
        MainThreadWatchdog.start()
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

    // 窗口位置/尺寸记忆：退出时把浮动状态下的边界落盘，下次启动恢复上次窗口位置与大小；
    // 最大化/最小化状态不记位置（避免恢复到已拔掉的副屏或异常坐标）。
    val windowKv = remember { Platform.kvStore("window") }
    val screenSize = Toolkit.getDefaultToolkit().screenSize
    val minW = 960
    val minH = 600
    val savedW = windowKv.getInt("width", 1280).coerceIn(minW, screenSize.width.coerceAtLeast(minW))
    val savedH = windowKv.getInt("height", 800).coerceIn(minH, screenSize.height.coerceAtLeast(minH))
    val savedX = windowKv.getString("x", null)?.toFloatOrNull()
    val savedY = windowKv.getString("y", null)?.toFloatOrNull()
    val positionValid = savedX != null && savedY != null &&
        savedX >= 0f && savedY >= 0f &&
        savedX < screenSize.width - 80f && savedY < screenSize.height - 80f
    val savedPosition = when {
        positionValid -> WindowPosition(savedX!!.dp, savedY!!.dp)
        else -> WindowPosition.PlatformDefault
    }
    DebugLog.persist(
        "window",
        "restore saved=${savedW}x${savedH} x=$savedX y=$savedY valid=$positionValid pos=${savedPosition::class.simpleName}",
    )
    val windowState = rememberWindowState(
        size = DpSize(savedW.dp, savedH.dp),
        position = savedPosition,
    )

    // 关闭时直接以 AWT 帧的真实边界为准：WindowState.position/size 是 Compose 的请求态，
    // 关闭瞬间可能尚未回写为 Absolute，旧逻辑把尺寸/位置一起包在 Absolute 判断里，非 Absolute
    // 时整组边界都不落盘，表现为窗口记忆失效。这里在 Window 作用域内绑定 AWT 句柄与密度，
    // persist 时读 AWT bounds，尺寸与位置解耦写入，不再受 position 类型限制。
    var awtWindow: java.awt.Frame? = null
    var awtDensity = 1f

    // 仅浮动状态记录边界；最大化时 bounds 是还原前旧值，不落盘以免下次恢复到异常坐标。
    // 位置直读 AWT 真实坐标（WindowState.position 关闭瞬间可能未回写 Absolute）；尺寸沿用
    // WindowState.size 的内容尺寸口径，避免把标题栏/边框外框高度算进窗口尺寸造成累积偏大。
    fun persistWindowBounds() = runCatching {
        val w = awtWindow ?: run {
            DebugLog.persist("window", "persist skipped: awt window unavailable")
            return@runCatching
        }
        if (w.extendedState and Frame.MAXIMIZED_BOTH != 0) {
            DebugLog.persist("window", "persist skipped: maximized")
            return@runCatching
        }
        val b: Rectangle = w.bounds
        val d = awtDensity.coerceAtLeast(1f)
        val sizeW = windowState.size.width.value.toInt()
        val sizeH = windowState.size.height.value.toInt()
        if (sizeW < minW || sizeH < minH) {
            DebugLog.persist("window", "persist skipped: too small w=$sizeW h=$sizeH")
            return@runCatching
        }
        val x = b.x / d
        val y = b.y / d
        windowKv.putString("x", x.toString())
        windowKv.putString("y", y.toString())
        windowKv.putInt("width", sizeW)
        windowKv.putInt("height", sizeH)
        DebugLog.persist(
            "window",
            "persisted px=${b.x},${b.y} size=${sizeW}x${sizeH} dp=${x.toInt()},${y.toInt()} density=$d",
        )
    }.onFailure {
        DebugLog.persist("window", "persist failed: ${it.javaClass.simpleName}: ${it.message}")
    }

    // 同步落盘窗口边界与会话（异步 persist 来不及完成时不丢结束态）。
    fun persistBlocking() {
        persistWindowBounds()
        chatStore.persistAllBlocking()
    }

    // 真正退出：先落盘，再退出应用。托盘"退出"菜单与非 Windows 关窗都走这里。
    fun exitApp() {
        persistBlocking()
        exitApplication()
    }

    // 后台预热 markdown 解析器与核心矢量图标；与 app onCreate 的 prewarmMarkdownParser /
    // preloadVectorIcons 对齐。图标解析结果由 IconLoader 按文件名缓存，预热仅提前缓存时机，不改渲染结果。
    // 后台预热一条到 API 原点的连接，前置冷建连成本；失败静默，不阻塞首帧。
    scope.launch(Dispatchers.IO) {
        io.github.tmxia.deepseekr.api.warmUpConnection(settings.apiKey.value)
    }
    scope.launch(Dispatchers.Default) {
        prewarmMarkdownParser()
        io.github.tmxia.deepseekr.theme.IconLoader.preloadCoreIcons()
    }
    // ReadAloud.init / MMKV / Platform.attachContext 为 android 句柄初始化，桌面占位空实现兜底。

    Window(
        onCloseRequest = {
            if (TrayController.isSupported && settings.trayEnabled.value) {
                // Windows 托盘常驻：关闭按钮先落盘再隐藏到后台，进程保活、会话保留在内存；
                // 真正退出走托盘菜单（exitApp 落盘后退出）。
                persistBlocking()
                awtWindow?.isVisible = false
            } else {
                exitApp()
            }
        },
        title = "DeepSeek-R",
        icon = painterResource("app-icon-256.png"),
        state = windowState,
    ) {
        // 绑定 AWT 帧句柄与密度：供退出时直读真实 bounds 落盘窗口记忆；同时设最小尺寸，
        // 避免被拖成手机窄窗导致侧边栏/抽屉布局错乱。LocalDensity 须在 Composable 上下文读取。
        val density = LocalDensity.current.density
        DisposableEffect(window) {
            awtWindow = window
            awtDensity = density
            window.minimumSize = java.awt.Dimension(960, 600)
            onDispose { }
        }
        // 托盘挂载：跟随常驻开关与语言偏好重建。开关关闭时卸载托盘；语言切换时重建菜单取新文案。
        val trayEnabled by settings.trayEnabled.collectAsState()
        val localePref by settings.localePreference.collectAsState()
        DisposableEffect(window, trayEnabled, localePref) {
            if (TrayController.isSupported && trayEnabled) {
                TrayController.install(frameProvider = { awtWindow }, onExit = { exitApp() })
            } else {
                TrayController.restoreIfHidden(awtWindow)
            }
            onDispose { TrayController.uninstall() }
        }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(300)
            runCatching {
                val b: Rectangle = window.bounds
                DebugLog.persist(
                    "window",
                    "shown bounds px=${b.x},${b.y} size=${b.width}x${b.height} density=$density",
                )
            }
        }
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
                override fun windowLostFocus(e: WindowEvent?) {
                    enteredBackground = true
                    MainThreadWatchdog.visible = false
                }
                override fun windowGainedFocus(e: WindowEvent?) {
                    MainThreadWatchdog.visible = true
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
