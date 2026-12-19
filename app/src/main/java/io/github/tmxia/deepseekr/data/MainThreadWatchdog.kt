package io.github.tmxia.deepseekr.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 主线程阻塞（ANR）现场采集。
 *
 * 未捕获异常走 [CrashLog] 落盘；但主线程被长时间阻塞、死循环或卡在同步锁上时不会抛异常，
 * 崩溃处理器抓不到，卡死瞬间的主线程堆栈随之丢失，重启后日志里只剩 warmup、看不到本次现场。
 *
 * 本看门狗是纯后台观测，不拦截、不改变任何交互与渲染节奏：主线程每帧回填心跳时间戳；
 * 后台调度线程周期核对心跳，发现主线程超过阈值未响应时，把主线程当时的堆栈连同 UI 现场、
 * 最近日志按崩溃记录格式落盘。同一轮连续阻塞只记一次，心跳恢复后复位，不重复刷屏。
 *
 * App 退到后台时不检测：后台主线程空闲不代表卡死，避免把后台挂起误报成阻塞。
 */
object MainThreadWatchdog {
    private const val CHECK_INTERVAL_MS = 500L
    private const val BLOCK_THRESHOLD_MS = 3000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainThread: Thread = Looper.getMainLooper().thread
    private var scheduler: ScheduledExecutorService? = null

    /** 主线程最近一次轮到心跳的时刻（uptimeMillis，不受墙钟回拨影响）。 */
    @Volatile
    private var lastHeartbeat = SystemClock.uptimeMillis()

    /** 本轮阻塞是否已记过现场，避免同一轮卡死重复落盘。 */
    @Volatile
    private var stuck = false

    /** App 是否在前台；后台期间跳过检测。由 Application 生命周期回调同步。 */
    @Volatile
    var visible: Boolean = true

    private val heartbeat: Runnable = Runnable {
        lastHeartbeat = SystemClock.uptimeMillis()
        // 主线程重新轮到执行即视为恢复：解除本轮已记录标记，允许下次再报。
        if (stuck) stuck = false
        mainHandler.post(heartbeat)
    }

    fun start() {
        if (scheduler != null) return
        mainHandler.post(heartbeat)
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
        val gap = SystemClock.uptimeMillis() - lastHeartbeat
        if (gap < BLOCK_THRESHOLD_MS) {
            stuck = false
            return
        }
        if (stuck) return
        stuck = true
        val trace = Throwable("main-thread blocked ${gap}ms").apply {
            stackTrace = mainThread.stackTrace
        }
        CrashLog.record(trace, "main-block:${gap}ms")
    }
}
