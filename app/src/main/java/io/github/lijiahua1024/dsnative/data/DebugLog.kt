package io.github.lijiahua1024.dsnative.data

import io.github.lijiahua1024.dsnative.api.redactSecrets
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue





object DebugLog {
    private const val MAX = 2000
    // 未开调试模式时也保留最近的少量日志：崩溃报告要带上下文，否则 release 混淆栈
    // 之外什么线索都没有，只能靠用户复述现象。
    private const val CRASH_KEEP = 200
    private val entries = ConcurrentLinkedQueue<String>()

    
    @Volatile
    var enabled: Boolean = false

    fun log(tag: String, message: String) {
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        entries.add("[$stamp][$tag] ${redactSecrets(message)}")
        val cap = if (enabled) MAX else CRASH_KEEP
        while (entries.size > cap) entries.poll()
        PerfMonitor.note(tag)
    }

    /**
     * 排查 / 观测类打点：仅在调试模式开启时记录。未开调试直接不落队、不喂帧况统计，
     * 避免高频渲染手势打点挤占崩溃上下文窗口。异常拒绝、生命周期、帧况快照等常态线索仍走 [log]。
     */
    fun logDebug(tag: String, message: String) {
        if (!enabled) return
        log(tag, message)
    }

    /** 最近 [max] 条，供崩溃报告附带上下文。 */
    fun recent(max: Int = CRASH_KEEP): List<String> {
        val all = entries.toList()
        return if (all.size <= max) all else all.subList(all.size - max, all.size)
    }

    fun exception(tag: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        log(tag, "EXCEPTION ${throwable.javaClass.name}: ${throwable.message}\n$sw")
    }

    fun all(): List<String> = entries.toList()

    fun clear() {
        entries.clear()
    }

    fun size(): Int = entries.size
}
