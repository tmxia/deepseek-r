package io.github.tmxia.deepseekr.data

import java.awt.EventQueue
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 主线程阻塞（ANR）现场采集，对齐 Android MainThreadWatchdog。
 *
 * 未捕获异常走 [CrashLog]；主线程被长时间阻塞、死循环或卡在同步锁上时不会抛异常，
 * 崩溃处理器抓不到，卡死瞬间主线程堆栈随之丢失，重启后日志里看不到本次现场。
 *
 * 本看门狗是纯后台观测，不拦截、不改变任何交互与渲染节奏：主线程（AWT 事件线程）
 * 每帧回填心跳时间戳，后台调度线程周期核对，超过阈值未响应时把主线程当时堆栈连同
 * UI 现场、最近日志按崩溃记录格式落盘。同一轮连续阻塞只记一次，心跳恢复后复位。
 * 窗口失焦（切走 / 最小化 / 隐藏到托盘）期间跳过检测，避免把后台挂起误报成阻塞。
 */
object MainThreadWatchdog {
    private const val CHECK_INTERVAL_MS = 500L
    private const val BLOCK_THRESHOLD_MS = 3000L

    private var scheduler: ScheduledExecutorService? = null

    /** AWT 事件线程引用，在心跳首次于事件线程执行时记录。 */
    @Volatile
    private var mainThread: Thread? = null

    /** 主线程最近一次轮到心跳的时刻（nanoTime 单调计时，不受墙钟回拨影响）。 */
    @Volatile
    private var lastHeartbeatNanos = System.nanoTime()

    /** 本轮阻塞是否已记过现场，避免同一轮卡死重复落盘。 */
    @Volatile
    private var stuck = false

    /** 窗口是否在前台；失焦期间跳过检测。由窗口焦点回调同步。 */
    @Volatile
    var visible: Boolean = true

    private val heartbeat: Runnable = Runnable {
        mainThread = Thread.currentThread()
        lastHeartbeatNanos = System.nanoTime()
        // 主线程重新轮到执行即视为恢复：解除本轮已记录标记，允许下次再报。
        if (stuck) stuck = false
        EventQueue.invokeLater(heartbeat)
    }

    fun start() {
        if (scheduler != null) return
        mainThread = Thread.currentThread()
        EventQueue.invokeLater(heartbeat)
        scheduler = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "main-watchdog").apply { isDaemon = true }
        }.also { exec ->
            exec.scheduleWithFixedDelay(
                ::check,
                CHECK_INTERVAL_MS,
                CHECK_INTERVAL_MS,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun check() {
        if (!visible) return
        val gapNanos = System.nanoTime() - lastHeartbeatNanos
        if (gapNanos < BLOCK_THRESHOLD_MS * 1_000_000L) {
            stuck = false
            return
        }
        if (stuck) return
        stuck = true
        val gapMs = gapNanos / 1_000_000L
        val trace = Throwable("main-thread blocked ${gapMs}ms").apply {
            mainThread?.let { stackTrace = it.stackTrace }
        }
        CrashLog.record(trace, "main-block:${gapMs}ms")
    }
}
