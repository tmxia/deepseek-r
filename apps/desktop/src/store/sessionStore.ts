// 本地存储：本轮先用 localStorage 持久化会话与设置；后续接 Electron 主进程
// 文件落盘（对齐现有 chat/<sessionId>.json 布局），渲染层接口保持不变。
import type { Session, SessionSummary } from '../models/types'

const SESSIONS_KEY = 'dsr.sessions'
const API_KEY_KEY = 'dsr.apiKey'
const ORIGIN_KEY = 'dsr.origin'
const THINKING_KEY = 'dsr.thinking'
const THEME_KEY = 'dsr.theme'
const DRAFT_KEY = 'dsr.draft'

export function loadSessions(): Session[] {
  try {
    const raw = localStorage.getItem(SESSIONS_KEY)
    return raw ? (JSON.parse(raw) as Session[]) : []
  } catch {
    return []
  }
}

export function saveSessions(sessions: Session[]): void {
  localStorage.setItem(SESSIONS_KEY, JSON.stringify(sessions))
}

export function upsertSession(session: Session): void {
  const all = loadSessions()
  const idx = all.findIndex((x) => x.id === session.id)
  if (idx >= 0) all[idx] = session
  else all.push(session)
  saveSessions(all)
}

export function deleteSession(id: string): void {
  saveSessions(loadSessions().filter((x) => x.id !== id))
}

export function summaries(sessions: Session[]): SessionSummary[] {
  return sessions.map(({ id, title, createdAt, updatedAt }) => ({ id, title, createdAt, updatedAt }))
}

export function loadApiKey(): string {
  return localStorage.getItem(API_KEY_KEY) ?? ''
}

export function saveApiKey(v: string): void {
  localStorage.setItem(API_KEY_KEY, v)
}

export function loadOrigin(): string {
  return localStorage.getItem(ORIGIN_KEY) ?? ''
}

export function saveOrigin(v: string): void {
  localStorage.setItem(ORIGIN_KEY, v.trim())
}

export type ThemeMode = 'light' | 'dark' | 'system'

export function loadTheme(): ThemeMode {
  const v = localStorage.getItem(THEME_KEY)
  return v === 'light' || v === 'dark' || v === 'system' ? v : 'system'
}

export function saveTheme(v: ThemeMode): void {
  localStorage.setItem(THEME_KEY, v)
}

export function loadDraft(): string {
  return localStorage.getItem(DRAFT_KEY) ?? ''
}

export function saveDraft(v: string): void {
  localStorage.setItem(DRAFT_KEY, v)
}

export function loadThinking(): boolean {
  return localStorage.getItem(THINKING_KEY) !== '0'
}

export function saveThinking(v: boolean): void {
  localStorage.setItem(THINKING_KEY, v ? '1' : '0')
}

// ---------- 会话全量备份 / 恢复 ----------

const SESSION_BACKUP_VERSION = 1

export function backupSessions(): string {
  return JSON.stringify({
    format_version: SESSION_BACKUP_VERSION,
    sessions: loadSessions(),
  })
}

export interface SessionRestoreResult {
  added: number
  merged: number
}

/** 合并恢复会话：同 id 覆盖更新，其余追加；本地独有保留。解析失败返回全零。 */
export function restoreSessions(raw: string | null): SessionRestoreResult {
  const empty: SessionRestoreResult = { added: 0, merged: 0 }
  if (!raw || !raw.trim()) return empty
  let obj: Record<string, unknown>
  try {
    obj = JSON.parse(raw.trim())
  } catch {
    return empty
  }
  const incoming = Array.isArray(obj.sessions) ? (obj.sessions as Session[]) : Array.isArray(obj) ? (obj as Session[]) : null
  if (!incoming) return empty
  const existing = loadSessions()
  const existingIds = new Set(existing.map((s) => s.id))
  const next = [...existing]
  let added = 0
  let merged = 0
  for (const inc of incoming) {
    if (existingIds.has(inc.id)) {
      const idx = next.findIndex((s) => s.id === inc.id)
      if (idx >= 0) next[idx] = inc
      merged++
    } else {
      next.push(inc)
      added++
    }
  }
  saveSessions(next)
  return { added, merged }
}
