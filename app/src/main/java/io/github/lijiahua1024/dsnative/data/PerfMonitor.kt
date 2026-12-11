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

    // 上一帧堆已用字节；用于掉帧帧旁证 GC：帧内已用堆骤降说明发生了垃圾回收停顿，
    // 段打点合计却远小于帧间隔时，缺口即可归到 GC 而非包裹段。
    private var lastUsedMem = 0L

    private fun usedMem(): Long =
        Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()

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
                // 每帧取走段增量并清空：掉帧帧据此做单帧段归属；普通帧清空避免累积到下一帧。
                val segs = FrameTrace.drainFrame()
                val used = usedMem()
                val memDelta = used - lastUsedMem
                if (ms > JANK_32_MS) {
                    reportJankFrame(ms, segs, memDelta)
                }
                lastUsedMem = used
            } else {
                FrameTrace.drainFrame()
            }
        } else {
            lastUsedMem = usedMem()
        }
        lastFrameNanos = frameNanos
        if (active) Choreographer.getInstance().postFrameCallback(callback)
    }

    private fun reportJankFrame(
        ms: Double,
        segs: Map<String, Pair<Int, Long>>,
        memDelta: Long,
    ) {
        val segTotal = segs.values.sumOf { it.second } / 1_000_000.0
        val top = segs.entries
            .sortedByDescending { it.value.second }
            .take(6)
            .joinToString(",") { (k, v) ->
                val vms = v.second / 1_000_000.0
                "$k=${fmt(vms)}" + if (v.first > 1) "(x${v.first})" else ""
            }
        // 已用堆骤降（>256KB）旁证本帧发生过 GC 回收；段合计远小于帧间隔且堆持平，
        // 则缺口在未被包裹的 Compose 内部子树 measure / 首次组合。
        val gc = if (memDelta < -256L * 1024L) " gc=1" else ""
        DebugLog.logDebug(
            "trace",
            "jankFrame ms=${fmt(ms)} segs=${fmt(segTotal)}${if (top.isNotEmpty()) " [$top]" else ""}" +
                " mem=${memDelta / 1024}KB$gc",
        )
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
