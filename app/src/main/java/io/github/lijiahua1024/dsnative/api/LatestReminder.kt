package io.github.lijiahua1024.dsnative.api

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

fun latestReminderText(
    isZh: Boolean,
    now: Date = Date(),
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        this.timeZone = timeZone
    }.format(now)
    val weekdayLocale = if (isZh) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
    val weekday = SimpleDateFormat("EEEE", weekdayLocale).apply {
        this.timeZone = timeZone
    }.format(now)
    val language = if (isZh) "中文" else "English"
    return "$date,$weekday,,App,$language"
}
