package io.github.tmxia.deepseekr.data

import android.content.Context
import io.github.tmxia.deepseekr.api.redactSecrets
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


object CrashLog {
    private const val DIR = "crash"
    private const val FILE = "crash.log"
    private const val MAX_BYTES = 256 * 1024

    @Volatile
    private var appContext: Context? = null

    /** 崩溃时抓取的 UI 现场（会话 id、消息数、是否流式、可见范围等），由会话页注入。 */
    @Volatile
    var contextProvider: (() -> String)? = null

    fun install(context: Context) {
        appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            record(throwable, "uncaught:${thread.name}")
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 供各独立协程作用域挂载的统一异常处理器：协程未捕获异常写入 crash.log。 */
    val exceptionHandler: CoroutineExceptionHandler = CoroutineExceptionHandler { _, t ->
        record(t, "coroutine")
    }

    /**
     * 统一落盘入口：未捕获线程异常、协程作用域异常等都走这里，保证崩溃栈 + UI 现场
     * + 最近日志被写入同一个 crash.log。任何附加信息失败都不影响崩溃栈本身落盘。
     */
    fun record(throwable: Throwable, source: String) {
        runCatching {
            DebugLog.exception("crash", throwable)
            val base = appContext?.filesDir ?: return@runCatching
            val dir = File(base, DIR).apply { mkdirs() }
            val file = File(dir, FILE)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(Date())
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            // release 包栈被 R8 混淆，类名不可读；附上最近日志与 UI 现场才能定位。
            val extra = buildString {
                runCatching { contextProvider?.invoke() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { appendLine().appendLine("----- ui-context -----").appendLine(it) }
                val logs = DebugLog.recent(200)
                if (logs.isNotEmpty()) {
                    appendLine().appendLine("----- recent-log (${logs.size}) -----")
                    appendLine(logs.joinToString("\n"))
                }
            }
            val rawEntry = "===== $stamp | $source =====\n$sw$extra\n\n"
            val entry = redactSecrets(rawEntry)
            if (file.exists() && file.length() > MAX_BYTES) {
                file.writeText(entry)
            } else {
                file.appendText(entry)
            }
        }
    }


    fun readAll(): String = runCatching {
        val base = appContext?.filesDir ?: return ""
        val file = File(base, DIR).resolve(FILE)
        if (file.exists()) file.readText().trim() else ""
    }.getOrDefault("")

    /** 清空崩溃记录文件（设置页"清空日志"调用）。 */
    fun clear() = runCatching {
        val base = appContext?.filesDir ?: return@runCatching
        val file = File(base, DIR).resolve(FILE)
        if (file.exists()) file.delete()
    }
}
