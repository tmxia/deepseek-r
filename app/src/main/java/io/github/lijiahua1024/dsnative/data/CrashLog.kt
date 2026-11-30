package io.github.lijiahua1024.dsnative.data

import android.content.Context
import io.github.lijiahua1024.dsnative.api.redactSecrets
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

    fun install(context: Context) {
        appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                DebugLog.exception("crash", throwable)
                val dir = File(context.filesDir, DIR).apply { mkdirs() }
                val file = File(dir, FILE)
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(Date())
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val rawEntry = "===== $stamp | thread=${thread.name} =====\n$sw\n\n"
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
        val base = appContext?.filesDir ?: return ""
        val file = File(base, DIR).resolve(FILE)
        if (file.exists()) file.readText().trim() else ""
    }.getOrDefault("")
}
