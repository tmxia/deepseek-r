package io.github.lijiahua1024.dsnative.data

import io.github.lijiahua1024.dsnative.shared.platform.Platform

/**
 * 会话历史按时间分组：今天 / 昨天 / 近 7 天 / 近 30 天 / 更早（yyyy-MM）。
 * 分组 key 为文案资源 id（前四档）或平台生成的月份标签；相邻同组合并为一段。
 * 当天零点与月份格式化下沉 [Platform]，common 只做毫秒差比较与归并。
 */
fun groupSessions(
    sessions: List<SessionSummary>,
    now: Long,
): List<Pair<String, List<SessionSummary>>> {
    if (sessions.isEmpty()) return emptyList()
    val day = 86_400_000L
    val groups = mutableListOf<Pair<String, MutableList<SessionSummary>>>()
    for (session in sessions) {
        val startOfDay = Platform.startOfDay(session.updatedAt)
        val diff = ((now - startOfDay) / day).toInt()
        val key = when {
            diff <= 0 -> "sessionHistoryTimelineLabelToday"
            diff <= 1 -> "sessionHistoryTimelineLabelYesterday"
            diff < 7 -> "sessionHistoryTimelineLabel7days"
            diff < 30 -> "sessionHistoryTimelineLabel30days"
            else -> Platform.monthLabel(session.updatedAt)
        }
        val last = groups.lastOrNull()
        if (last?.first == key) last.second.add(session)
        else groups.add(key to mutableListOf(session))
    }
    return groups
}
