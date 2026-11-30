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
    private val entries = ConcurrentLinkedQueue<String>()

    
    @Volatile
    var enabled: Boolean = false

    fun log(tag: String, message: String) {
        if (!enabled) return
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        entries.add("[$stamp][$tag] ${redactSecrets(message)}")
        while (entries.size > MAX) entries.poll()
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
