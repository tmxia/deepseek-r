// 本地存储：Electron 主进程文件为权威落盘，localStorage 为同步缓存/兜底（见 persist.ts）。
import type { Session, SessionSummary } from '../models/types'
import { normalizeSessionList } from './legacyImport'
import {
  loadCachedSessions,
  loadConfig,
  persistConfig,
  persistRemoveSession,
  persistSession,
  saveCachedSessions,
} from './persist'

const API_KEY_KEY = 'apiKey'
const ORIGIN_KEY = 'origin'
const THINKING_KEY = 'thinking'
const THEME_KEY = 'theme'
const DRAFT_KEY = 'draft'

export function loadSessions(): Session[] {
  return loadCachedSessions()
}

export function saveSessions(sessions: Session[]): void {
  saveCachedSessions(sessions)
}

export function upsertSession(session: Session): void {
  persistSession(session)
}

export function deleteSession(id: string): void {
  persistRemoveSession(id)
}

export function summaries(sessions: Session[]): SessionSummary[] {
  return sessions.map(({ id, title, createdAt, updatedAt }) => ({ id, title, createdAt, updatedAt }))
}

export function loadApiKey(): string {
  return loadConfig<string>(API_KEY_KEY, '')
}

export function saveApiKey(v: string): void {
  persistConfig(API_KEY_KEY, v)
}

export function loadOrigin(): string {
  return loadConfig<string>(ORIGIN_KEY, '')
}

export function saveOrigin(v: string): void {
  persistConfig(ORIGIN_KEY, v.trim())
}

export type ThemeMode = 'light' | 'dark' | 'system'

export function loadTheme(): ThemeMode {
  const v = loadConfig<string>(THEME_KEY, 'system')
  return v === 'light' || v === 'dark' || v === 'system' ? v : 'system'
}

export function saveTheme(v: ThemeMode): void {
  persistConfig(THEME_KEY, v)
}

export function loadDraft(): string {
  return loadConfig<string>(DRAFT_KEY, '')
}

export function saveDraft(v: string): void {
  persistConfig(DRAFT_KEY, v)
}

export function loadThinking(): boolean {
  return loadConfig<boolean>(THINKING_KEY, true)
}

export function saveThinking(v: boolean): void {
  persistConfig(THINKING_KEY, v)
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

/** 合并恢复会话：同 id 覆盖更新，其余追加；本地独有保留。解析失败返回全零。兼容旧端单文件/聚合包。 */
export function restoreSessions(raw: string | null): SessionRestoreResult {
  const empty: SessionRestoreResult = { added: 0, merged: 0 }
  if (!raw || !raw.trim()) return empty
  const incoming = normalizeSessionList(raw)
  if (incoming.length === 0) return empty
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
