package io.github.tmxia.deepseekr.data

import io.github.tmxia.deepseekr.api.redactSecrets
import io.github.tmxia.deepseekr.shared.platform.Platform
import java.io.File

object DebugLog {
    private const val MAX = 2000
    // 未开调试模式时也保留最近的少量日志：崩溃报告要带上下文，否则 release 混淆栈
    // 之外什么线索都没有，只能靠用户复述现象。
    private const val CRASH_KEEP = 200
    private val entries = ArrayDeque<String>()

    @Volatile
    var enabled: Boolean = false

    fun log(tag: String, message: String) {
        val stamp = Platform.formatStamp(Platform.currentTimeMillis())
        val line = "[$stamp][$tag] ${redactSecrets(message)}"
        synchronized(entries) {
            entries.addLast(line)
            val cap = if (enabled) MAX else CRASH_KEEP
            while (entries.size > cap) entries.removeFirst()
        }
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
        val all = synchronized(entries) { entries.toList() }
        return if (all.size <= max) all else all.subList(all.size - max, all.size)
    }

    fun exception(tag: String, throwable: Throwable) {
        log(tag, "EXCEPTION ${throwable.javaClass.name}: ${throwable.message}\n${throwable.stackTraceToString()}")
    }

    fun all(): List<String> = synchronized(entries) { entries.toList() }

    fun clear() {
        synchronized(entries) { entries.clear() }
    }

    fun size(): Int = synchronized(entries) { entries.size }

    // 未崩溃的静态排查场景（如历史会话不显示）进程不退出，内存日志取不到；会话选择/可见链/
    // 遮罩揭罩这类关键打点同时追加落盘，便于真机复跑后直接取证。
    private const val PERSIST_FILE = "chat-diag.log"
    private const val PERSIST_MAX_BYTES = 256 * 1024

    fun persist(tag: String, message: String) {
        runCatching {
            val stamp = Platform.formatStamp(Platform.currentTimeMillis())
            val line = "[$stamp][$tag] ${redactSecrets(message)}"
            val f = File(Platform.paths.filesDir, PERSIST_FILE)
            if (f.exists() && f.length() > PERSIST_MAX_BYTES) {
                f.writeText(line + "\n")
            } else {
                f.appendText(line + "\n")
            }
        }
    }
}
