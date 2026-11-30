package io.github.lijiahua1024.dsnative.data

import java.util.concurrent.ConcurrentHashMap
import java.util.Locale







object FrameTrace {
    private class Acc(var count: Int = 0, var totalNanos: Long = 0L, var maxNanos: Long = 0L)

    private val acc = ConcurrentHashMap<String, Acc>()

    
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
    }
}
