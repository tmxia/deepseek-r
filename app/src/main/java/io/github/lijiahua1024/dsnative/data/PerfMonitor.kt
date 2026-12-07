package io.github.lijiahua1024.dsnative.data

import android.view.Choreographer
import java.util.Locale









object PerfMonitor {
    private const val JANK_24_MS = 24.0
    private const val JANK_32_MS = 32.0

    @Volatile
    private var active = false
    private var lastFrameNanos = 0L

    private var frames = 0
    private var totalMs = 0.0
    private var maxMs = 0.0
    private var jank24 = 0
    private var jank32 = 0

    // 本统计窗口内发生过什么（按 tag 计数）。掉帧窗口只有数字没意义，
    // 附上同期事件才能判断是滚动、抽屉动画还是流式重组。
    private val windowEvents = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun note(tag: String) {
        if (tag == "perf") return
        // 不用 merge/getOrDefault：均需 API 24，minSdk 为 23。
        windowEvents[tag] = (windowEvents[tag] ?: 0) + 1
    }

    private val callback: Choreographer.FrameCallback = Choreographer.FrameCallback { frameNanos ->
        if (lastFrameNanos != 0L) {
            val ms = (frameNanos - lastFrameNanos) / 1_000_000.0
            if (ms in 0.1..500.0) {
                frames++
                totalMs += ms
                if (ms > maxMs) maxMs = ms
                if (ms > JANK_24_MS) jank24++
                if (ms > JANK_32_MS) jank32++
            }
        }
        lastFrameNanos = frameNanos
        if (active) Choreographer.getInstance().postFrameCallback(callback)
    }

    fun start() {
        if (active) return
        active = true
        reset()
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        active = false
        lastFrameNanos = 0L
    }

    
    fun snapshot(tag: String) {
        // 不再要求调试模式开启：崩溃报告只带最近 200 条日志，若常态不落帧况，
        // 卡死/闪退现场就没有任何时间线可查。
        if (frames == 0) {
            reset()
            return
        }
        val avg = totalMs / frames
        val events = windowEvents.entries.sortedByDescending { it.value }
            .joinToString(",") { "${it.key}:${it.value}" }
        val recomp = FrameTrace.drainRecomp().entries.joinToString(",") { "${it.key}=${it.value}" }
        DebugLog.log(
            tag,
            "frames=$frames avg=${fmt(avg)}ms max=${fmt(maxMs)}ms " +
                "jank>24=$jank24 jank>32=$jank32" +
                if (events.isNotEmpty()) " events=$events" else "" +
                if (recomp.isNotEmpty()) " recomp=$recomp" else "",
        )
        reset()
    }

    private fun reset() {
        frames = 0
        totalMs = 0.0
        maxMs = 0.0
        jank24 = 0
        jank32 = 0
        windowEvents.clear()
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
}
