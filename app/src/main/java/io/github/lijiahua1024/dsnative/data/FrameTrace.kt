package io.github.lijiahua1024.dsnative.data

import java.util.concurrent.ConcurrentHashMap
import java.util.Locale







object FrameTrace {
    private class Acc(var count: Int = 0, var totalNanos: Long = 0L, var maxNanos: Long = 0L)

    private val acc = ConcurrentHashMap<String, Acc>()

    // 帧级增量：与窗口累计(acc)并列，每帧由 PerfMonitor drain 一次。用于把单个 >32ms
    // 掉帧拆到「组合 / 测量 / 绘制」各段，而不是 5s 窗口的均值/峰值；未被包裹的段
    // （Compose 内部子树 / GC 停顿）仍不出现，缺口即可旁证为这两类。
    private val frameAcc = ConcurrentHashMap<String, Acc>()

    // 高度分解打点：测量期读取子树实际高度(px)，按节点累计次数与峰值高度，用于长会话
    // 复抓时定位是哪一类块撑高到逼近/超过 Compose Constraints 的 32767px 上限。
    private class HeightAcc(var count: Int = 0, var maxPx: Int = 0)

    private val heightAcc = ConcurrentHashMap<String, HeightAcc>()

    // 重组计数不受 DebugLog 门控：静止长消息页面输入/视口变化时，需要直接看出消息条目
    // 是否被连带重组，以区分「主线程组合重算」与「布局/绘制阶段 measure 重活」。
    private val recompAcc = ConcurrentHashMap<String, Int>()

    fun recordRecomp(node: String) {
        recompAcc[node] = (recompAcc[node] ?: 0) + 1
    }

    /** 取出并清空本窗口内各节点重组次数，附进 perf 快照行。 */
    fun drainRecomp(): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for ((k, v) in recompAcc) out[k] = v
        recompAcc.clear()
        return out
    }

    // 达到该高度(px)即在 trace 里打预警，便于复抓时直接看到逼近越界的块；阈值取上限的一半。
    private const val HEIGHT_WARN_PX = 16000

    fun record(node: String, nanos: Long, extra: String = "") {
        if (!DebugLog.enabled) return
        val a = acc.getOrPut(node) { Acc() }
        synchronized(a) {
            a.count++
            a.totalNanos += nanos
            if (nanos > a.maxNanos) a.maxNanos = nanos
        }
        if (extra.isNotEmpty()) DebugLog.log("trace", "$node $extra")
    }

    /** 取并清空自上一帧以来各段「次数 / 累计纳秒」，供 PerfMonitor 在掉帧帧做段归属。 */
    fun drainFrame(): Map<String, Pair<Int, Long>> {
        if (frameAcc.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Pair<Int, Long>>()
        for ((k, a) in frameAcc) {
            val snap = synchronized(a) {
                val r = a.count to a.totalNanos
                a.count = 0
                a.totalNanos = 0L
                r
            }
            out[k] = snap
        }
        return out
    }

    fun recordHeight(node: String, px: Int, extra: String = "") {
        if (!DebugLog.enabled) return
        val a = heightAcc.getOrPut(node) { HeightAcc() }
        synchronized(a) {
            a.count++
            if (px > a.maxPx) a.maxPx = px
        }
        val warn = if (px >= HEIGHT_WARN_PX) " heightWarn=$px" else ""
        if (extra.isNotEmpty() || warn.isNotEmpty()) {
            DebugLog.log("trace", "$node h=$px$warn $extra".trimEnd())
        }
    }

    
    fun snapshot() {
        if (!DebugLog.enabled) return
        if (acc.isEmpty()) return
        val sb = StringBuilder()
        for ((node, a) in acc) {
            val snapshot = synchronized(a) {
                if (a.count == 0) null else Triple(a.count, a.totalNanos, a.maxNanos)
            } ?: continue
            val (count, total, max) = snapshot
            val avg = total / count / 1_000_000.0
            val maxMs = max / 1_000_000.0
            sb.append(node).append(" n=").append(count)
                .append(" avg=").append(String.format(Locale.US, "%.1f", avg))
                .append("ms max=").append(String.format(Locale.US, "%.1f", maxMs)).append("ms; ")
            synchronized(a) {
                a.count = 0
                a.totalNanos = 0
                a.maxNanos = 0
            }
        }
        if (sb.isNotEmpty()) DebugLog.log("trace", sb.toString())

        val hb = StringBuilder()
        for ((node, a) in heightAcc) {
            val snapshot = synchronized(a) {
                if (a.count == 0) null else Pair(a.count, a.maxPx)
            } ?: continue
            val (count, maxPx) = snapshot
            hb.append(node).append(" hN=").append(count)
                .append(" hMax=").append(maxPx).append("px; ")
            synchronized(a) { a.count = 0; a.maxPx = 0 }
        }
        if (hb.isNotEmpty()) DebugLog.log("trace", hb.toString())
    }
}
