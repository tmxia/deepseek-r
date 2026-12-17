// 角色与长期记忆本地持久化、召回与合并备份：对齐 Kotlin RoleStore/MemoryStore/ProfileBackup。
import type { CustomRole, MemoryItem } from '../models/profile'
import {
  MEMORY_MAX_TEXT_LENGTH,
  MEMORY_RECALL_LIMIT,
  MEMORY_MAX_TOTAL_CHARS,
  ROLE_MAX_DIRECTIVE_LENGTH,
  ROLE_MAX_NAME_LENGTH,
  isKnownRoleId,
} from '../models/profile'

const ROLES_KEY = 'dsr.customRoles'
const MEMORIES_KEY = 'dsr.memories'
const MEMORY_ENABLED_KEY = 'dsr.memoryEnabled'
const PROFILE_BACKUP_VERSION = 1

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

function writeJson(key: string, value: unknown): void {
  localStorage.setItem(key, JSON.stringify(value))
}

// ---------- 角色 ----------

export function loadRoles(): CustomRole[] {
  return readJson<CustomRole[]>(ROLES_KEY, [])
}

export function saveRoles(roles: CustomRole[]): void {
  writeJson(ROLES_KEY, roles)
}

export function addRole(name: string, directive: string): CustomRole | null {
  const clean = name.trim()
  if (!clean) return null
  const now = Date.now()
  const role: CustomRole = {
    id: crypto.randomUUID(),
    name: clean.slice(0, ROLE_MAX_NAME_LENGTH),
    directive: directive.trim().slice(0, ROLE_MAX_DIRECTIVE_LENGTH),
    createdAt: now,
    updatedAt: now,
  }
  saveRoles([...loadRoles(), role])
  return role
}

export function updateRole(id: string, name: string, directive: string): void {
  const clean = name.trim()
  if (!clean) return
  const now = Date.now()
  saveRoles(
    loadRoles().map((r) =>
      r.id === id
        ? { ...r, name: clean.slice(0, ROLE_MAX_NAME_LENGTH), directive: directive.trim().slice(0, ROLE_MAX_DIRECTIVE_LENGTH), updatedAt: now }
        : r,
    ),
  )
}

export function removeRole(id: string): void {
  saveRoles(loadRoles().filter((r) => r.id !== id))
}

export interface RestoreResult {
  added: number
  merged: number
}

/** 合并角色：同 id 覆盖更新，其余追加；本地独有保留。 */
export function mergeRoles(existing: CustomRole[], incoming: CustomRole[], now: number): { next: CustomRole[]; result: RestoreResult } {
  const existingIds = new Set(existing.map((r) => r.id))
  const next = [...existing]
  let added = 0
  let merged = 0
  for (const inc of incoming) {
    if (existingIds.has(inc.id)) {
      const idx = next.findIndex((r) => r.id === inc.id)
      if (idx >= 0) next[idx] = { ...inc, updatedAt: now }
      merged++
    } else {
      next.push(inc)
      added++
    }
  }
  return { next, result: { added, merged } }
}

// ---------- 记忆 ----------

export function loadMemories(): MemoryItem[] {
  return readJson<MemoryItem[]>(MEMORIES_KEY, [])
}

export function saveMemories(items: MemoryItem[]): void {
  writeJson(MEMORIES_KEY, items)
}

export function loadMemoryEnabled(): boolean {
  return localStorage.getItem(MEMORY_ENABLED_KEY) !== '0'
}

export function saveMemoryEnabled(enabled: boolean): void {
  localStorage.setItem(MEMORY_ENABLED_KEY, enabled ? '1' : '0')
}

export function addMemory(text: string, tags: string[], roleIds: string[]): MemoryItem | null {
  const clean = text.trim()
  if (!clean) return null
  const now = Date.now()
  const roles = roleIds.filter((id) => isKnownRoleId(id, loadRoles())).filter((v, i, a) => a.indexOf(v) === i)
  const item: MemoryItem = {
    id: crypto.randomUUID(),
    text: clean.slice(0, MEMORY_MAX_TEXT_LENGTH),
    tags: tags.map((t) => t.trim()).filter(Boolean).filter((v, i, a) => a.indexOf(v) === i).slice(0, 5),
    roleIds: roles,
    createdAt: now,
    updatedAt: now,
  }
  saveMemories([...loadMemories(), item])
  return item
}

export function updateMemory(id: string, text: string, roleIds: string[]): void {
  const clean = text.trim()
  if (!clean) return
  const now = Date.now()
  const roles = roleIds.filter((r) => isKnownRoleId(r, loadRoles())).filter((v, i, a) => a.indexOf(v) === i)
  saveMemories(
    loadMemories().map((m) =>
      m.id === id ? { ...m, text: clean.slice(0, MEMORY_MAX_TEXT_LENGTH), roleIds: roles, updatedAt: now } : m,
    ),
  )
}

export function removeMemory(id: string): void {
  saveMemories(loadMemories().filter((m) => m.id !== id))
}

export function clearMemories(): void {
  saveMemories([])
}

function tokenize(query: string): string[] {
  return query
    .toLowerCase()
    .split(/[\s,，。.;；、/|]+/)
    .filter((t) => t.length >= 2)
}

function scoreMemory(item: MemoryItem, query: string): number {
  if (!query.trim()) return 0
  const haystack = (item.text + ' ' + item.tags.join(' ')).toLowerCase()
  let score = 0
  if (haystack.includes(query.toLowerCase().trim())) score += 3
  for (const token of tokenize(query)) {
    if (haystack.includes(token)) score += 1
  }
  return score
}

function memoryMatchesRole(item: MemoryItem, roleId: string | null): boolean {
  return item.roleIds.length === 0 || roleId == null || item.roleIds.includes(roleId)
}

/** 按相关度召回；同分按最近更新优先；无查询时按更新时间倒序。 */
export function recallMemory(
  items: MemoryItem[],
  query: string,
  roleId: string | null,
  limit: number = MEMORY_RECALL_LIMIT,
): MemoryItem[] {
  if (items.length === 0) return []
  const eligible = items.filter((m) => memoryMatchesRole(m, roleId))
  if (eligible.length === 0) return []
  const scored = eligible.map((m) => ({ m, s: scoreMemory(m, query) }))
  scored.sort((a, b) => b.s - a.s || b.m.updatedAt - a.m.updatedAt)
  const picked = scored.filter((x) => x.s > 0)
  return (picked.length > 0 ? picked : scored).slice(0, limit).map((x) => x.m)
}

/** 召回记忆拼成系统提示片段；无可用记忆返回空串。 */
export function buildMemoryPrompt(items: MemoryItem[]): string {
  if (items.length === 0) return ''
  const lines: string[] = []
  let total = 0
  for (const item of items) {
    const tagPart = item.tags.length === 0 ? '' : `（${item.tags.join('、')}）`
    const line = `- ${item.text}${tagPart}`
    if (total + line.length > MEMORY_MAX_TOTAL_CHARS) break
    lines.push(line)
    total += line.length
  }
  if (lines.length === 0) return ''
  return '【长期记忆】以下是需要长期记住的用户偏好与事实，回答时保持一致：\n' + lines.join('\n')
}

/** 统计绑定到指定角色的记忆条目数；通用条目（roleIds 为空）不计入。 */
export function countBoundToRole(roleId: string): number {
  return loadMemories().filter((m) => m.roleIds.includes(roleId)).length
}

/** 合并备份 / 恢复 ---------- */

export interface ProfileBackupResult {
  rolesAdded: number
  rolesMerged: number
  memoryAdded: number
  memoryMerged: number
}

export function backupProfile(): string {
  return JSON.stringify({
    format_version: PROFILE_BACKUP_VERSION,
    roles: loadRoles(),
    memories: loadMemories(),
  })
}

/** 解析合并备份包；兼容纯角色包（roles）与纯记忆包（items）。解析失败返回全零。 */
export function restoreProfile(raw: string | null): ProfileBackupResult {
  const empty: ProfileBackupResult = { rolesAdded: 0, rolesMerged: 0, memoryAdded: 0, memoryMerged: 0 }
  if (!raw || !raw.trim()) return empty
  let obj: Record<string, unknown>
  try {
    obj = JSON.parse(raw.trim())
  } catch {
    return empty
  }
  const now = Date.now()

  let rolesAdded = 0
  let rolesMerged = 0
  if (Array.isArray(obj.roles)) {
    const incoming = obj.roles as CustomRole[]
    const { next, result } = mergeRoles(loadRoles(), incoming, now)
    saveRoles(next)
    rolesAdded = result.added
    rolesMerged = result.merged
  }

  let memoryAdded = 0
  let memoryMerged = 0
  const memEl = Array.isArray(obj.memories) ? obj.memories : Array.isArray(obj.items) ? obj.items : null
  if (Array.isArray(memEl)) {
    const incoming = memEl as MemoryItem[]
    const existingIds = new Set(loadMemories().map((m) => m.id))
    const next = [...loadMemories()]
    for (const inc of incoming) {
      if (existingIds.has(inc.id)) {
        const idx = next.findIndex((m) => m.id === inc.id)
        if (idx >= 0) next[idx] = { ...inc, updatedAt: now }
        memoryMerged++
      } else {
        next.push(inc)
        memoryAdded++
      }
    }
    saveMemories(next)
  }

  return { rolesAdded, rolesMerged, memoryAdded, memoryMerged }
}
