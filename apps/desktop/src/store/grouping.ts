// 会话历史按时间分组：今天 / 昨天 / 近 7 天 / 近 30 天 / 更早（yyyy-MM）。对齐 Kotlin SessionGrouping。
import type { SessionSummary } from '../models/types'

const DAY = 86_400_000

function startOfDay(ts: number): number {
  const d = new Date(ts)
  d.setHours(0, 0, 0, 0)
  return d.getTime()
}

function monthLabel(ts: number): string {
  const d = new Date(ts)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
}

export interface SessionGroup {
  label: string
  items: SessionSummary[]
}

export function groupSessions(sessions: SessionSummary[], now: number): SessionGroup[] {
  if (sessions.length === 0) return []
  const groups: SessionGroup[] = []
  for (const session of sessions) {
    const diff = Math.floor((now - startOfDay(session.updatedAt)) / DAY)
    const label =
      diff <= 0 ? '今天' : diff <= 1 ? '昨天' : diff < 7 ? '近 7 天' : diff < 30 ? '近 30 天' : monthLabel(session.updatedAt)
    const last = groups[groups.length - 1]
    if (last && last.label === label) last.items.push(session)
    else groups.push({ label, items: [session] })
  }
  return groups
}
