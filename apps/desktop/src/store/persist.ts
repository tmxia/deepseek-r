// 会话持久化适配层：Electron 主进程文件为权威落盘（userData/chat/<id>.json，对齐旧端布局），
// localStorage 作同步缓存与浏览器/dev 兜底。写入双写（fire-and-forget，失败不阻断 UI）；
// 启动时从主进程目录回填合并，磁盘为权威。渲染层读取仍走同步缓存，不改变现有初始化节奏。
import type { Session } from '../models/types'
import { normalizeSession } from './legacyImport'

const SESSIONS_KEY = 'dsr.sessions'

function cacheLoad(): Session[] {
  try {
    const raw = localStorage.getItem(SESSIONS_KEY)
    return raw ? (JSON.parse(raw) as Session[]) : []
  } catch {
    return []
  }
}

function cacheSave(sessions: Session[]): void {
  localStorage.setItem(SESSIONS_KEY, JSON.stringify(sessions))
}

/** 缓存读取（同步，供 hook 初始化）。 */
export function loadCachedSessions(): Session[] {
  return cacheLoad()
}

/** 全量覆盖缓存（备份恢复/合并后调用）。 */
export function saveCachedSessions(sessions: Session[]): void {
  cacheSave(sessions)
}

/** 单会话落盘：写缓存 + Electron 主进程单文件。 */
export function persistSession(session: Session): void {
  const cache = cacheLoad()
  const idx = cache.findIndex((s) => s.id === session.id)
  if (idx >= 0) cache[idx] = session
  else cache.push(session)
  cacheSave(cache)
  if (window.desktop) {
    void window.desktop.writeJson(`${session.id}.json`, session).catch(() => {})
  }
}

/** 单会话删除：清缓存 + Electron 主进程文件。 */
export function persistRemoveSession(id: string): void {
  cacheSave(cacheLoad().filter((s) => s.id !== id))
  if (window.desktop) {
    void window.desktop.deleteJson(`${id}.json`).catch(() => {})
  }
}

/** 启动回填：Electron 下列主进程 chat 目录全部会话，规范化后合并进缓存；磁盘为权威。 */
export async function bootstrapPersist(): Promise<Session[]> {
  if (!window.desktop) return cacheLoad()
  try {
    const onDisk = await window.desktop.listSessions<unknown>()
    const normalized = onDisk
      .map(normalizeSession)
      .filter((x): x is Session => x !== null)
    if (normalized.length === 0) return cacheLoad()
    const merged = new Map(cacheLoad().map((s) => [s.id, s]))
    for (const s of normalized) merged.set(s.id, s)
    const next = [...merged.values()]
    cacheSave(next)
    return next
  } catch {
    return cacheLoad()
  }
}

// ---------- 配置类键值（角色/记忆/开关）：同样双写主进程文件 ----------

function configStorageKey(key: string): string {
  return `dsr.${key}`
}

export function loadConfig<T>(key: string, fallback: T): T {
  const raw = localStorage.getItem(configStorageKey(key))
  if (raw == null) return fallback
  try {
    return JSON.parse(raw) as T
  } catch {
    // 兼容旧版纯文本存储（非 JSON 字符串）：原样返回。
    return raw as T
  }
}

export function persistConfig(key: string, data: unknown): void {
  localStorage.setItem(configStorageKey(key), JSON.stringify(data))
  if (window.desktop) {
    void window.desktop.writeJson(`${key}.json`, data).catch(() => {})
  }
}

/** 启动回填单个配置键：主进程文件存在则以磁盘为准，否则回缓存。 */
export async function bootstrapConfig<T>(key: string, fallback: T): Promise<T> {
  if (!window.desktop) return loadConfig(key, fallback)
  try {
    const onDisk = await window.desktop.readJson<T>(`${key}.json`)
    if (onDisk == null) return loadConfig(key, fallback)
    localStorage.setItem(configStorageKey(key), JSON.stringify(onDisk))
    return onDisk
  } catch {
    return loadConfig(key, fallback)
  }
}
