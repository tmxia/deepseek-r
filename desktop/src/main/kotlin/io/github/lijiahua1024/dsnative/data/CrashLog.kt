package io.github.lijiahua1024.dsnative.data

import io.github.lijiahua1024.dsnative.api.redactSecrets
import io.github.lijiahua1024.dsnative.shared.platform.Platform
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

    /** 崩溃时抓取的 UI 现场（会话 id、消息数、是否流式、可见范围等），由会话页注入。 */
    @Volatile
    var contextProvider: (() -> String)? = null

    private fun crashDir(): File = File(Platform.paths.filesDir, DIR).apply { mkdirs() }

    fun install(context: Any?) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                DebugLog.exception("crash", throwable)
                val file = File(crashDir(), FILE)
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(Date())
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                // 附上最近日志与 UI 现场才能定位。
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
                val rawEntry = "===== $stamp | thread=${thread.name} =====\n$sw$extra\n\n"
                val entry = redactSecrets(rawEntry)
                if (file.exists() && file.length() > MAX_BYTES) {
                    file.writeText(entry)
                } else {
                    file.appendText(entry)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }


    fun readAll(): String = runCatching {
        val file = File(crashDir(), FILE)
        if (file.exists()) file.readText().trim() else ""
    }.getOrDefault("")
}
