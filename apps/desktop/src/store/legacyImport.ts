// 旧 Kotlin 端落盘 JSON 规范化：kotlinx.serialization sealed class 用 classDiscriminator="type"
// （值为子类名 User/Assistant、Thinking/Text/Tool），TS 模型用 role/kind。导入时统一转换。
// 同时对齐旧端 load 恢复口径：中断在跑的 STREAMING/PENDING 降级为 STOPPED，避免导入后卡转圈。
import type {
  Citation,
  FileAttachment,
  Message,
  ReplyBlock,
  ReplyError,
  ReplyStatus,
  Session,
  TokenUsage,
} from '../models/types'

const MESSAGE_TYPE_MAP: Record<string, Message['role']> = {
  User: 'user',
  Assistant: 'assistant',
}

const BLOCK_TYPE_MAP: Record<string, ReplyBlock['kind']> = {
  Thinking: 'thinking',
  Text: 'text',
  Tool: 'tool',
}

const VALID_STATUS: readonly ReplyStatus[] = ['PENDING', 'STREAMING', 'DONE', 'STOPPED', 'ERROR']

function normalizeStatus(raw: unknown): ReplyStatus {
  return VALID_STATUS.includes(raw as ReplyStatus) ? (raw as ReplyStatus) : 'PENDING'
}

/** 导入时中断在跑的回复降级：对齐旧端 recoverInterruptedStreams 口径。 */
function recoverStatus(status: ReplyStatus): ReplyStatus {
  return status === 'STREAMING' || status === 'PENDING' ? 'STOPPED' : status
}

function normalizeAttachment(raw: unknown): FileAttachment | null {
  const r = raw as Partial<FileAttachment> | null
  if (!r || typeof r !== 'object') return null
  return {
    id: String(r.id ?? ''),
    serverId: r.serverId ?? null,
    name: String(r.name ?? ''),
    size: Number(r.size ?? 0),
    isImage: Boolean(r.isImage),
    mimeType: String(r.mimeType ?? ''),
    localPath: r.localPath ?? null,
    serverImageMaxEdge: r.serverImageMaxEdge ?? null,
    serverImageConverted: r.serverImageConverted ?? null,
  }
}

function normalizeBlock(raw: unknown): ReplyBlock | null {
  const r = raw as Record<string, unknown> | null
  if (!r || typeof r !== 'object') return null
  const kind = BLOCK_TYPE_MAP[String(r.type)] ?? (r.kind as ReplyBlock['kind'] | undefined)
  if (!kind) return null
  switch (kind) {
    case 'thinking':
      return {
        kind,
        thinking: String(r.thinking ?? ''),
        signature: (r.signature as string | null) ?? null,
        startedAt: (r.startedAt as number | null) ?? null,
        endedAt: (r.endedAt as number | null) ?? null,
        elapsedSeconds: (r.elapsedSeconds as number | null) ?? null,
      }
    case 'text':
      return {
        kind,
        text: String(r.text ?? ''),
        citations: Array.isArray(r.citations) ? (r.citations as Citation[]) : [],
        isTemplate: Boolean(r.isTemplate),
      }
    case 'tool':
      return { kind, payload: r.payload ?? null }
    default:
      return null
  }
}

function normalizeMessage(raw: unknown): Message | null {
  const r = raw as Record<string, unknown> | null
  if (!r || typeof r !== 'object') return null
  const role = MESSAGE_TYPE_MAP[String(r.type)] ?? (r.role as Message['role'] | undefined)

  if (role === 'user') {
    return {
      role: 'user',
      id: String(r.id ?? ''),
      content: String(r.content ?? ''),
      files: Array.isArray(r.files) ? r.files.map(normalizeAttachment).filter((x): x is FileAttachment => x !== null) : [],
      createdAt: Number(r.createdAt ?? 0),
      parentId: (r.parentId as string | null) ?? null,
      selectedChildId: (r.selectedChildId as string | null) ?? null,
    }
  }

  if (role === 'assistant') {
    const blocks = Array.isArray(r.blocks)
      ? r.blocks.map(normalizeBlock).filter((x): x is ReplyBlock => x !== null)
      : []
    const usage = (r.usage as TokenUsage | null) ?? null
    return {
      role: 'assistant',
      id: String(r.id ?? ''),
      createdAt: Number(r.createdAt ?? 0),
      model: (r.model as string | null) ?? null,
      thinking: Boolean(r.thinking),
      search: Boolean(r.search),
      latestReminder: (r.latestReminder as string | null) ?? null,
      prefix: r.prefix !== false,
      status: recoverStatus(normalizeStatus(r.status)),
      blocks,
      stopReason: (r.stopReason as string | null) ?? null,
      error: (r.error as ReplyError | null) ?? null,
      reaction: (r.reaction as string | null) ?? null,
      usage,
      parentId: (r.parentId as string | null) ?? null,
      selectedChildId: (r.selectedChildId as string | null) ?? null,
    }
  }

  return null
}

/** 规范化单个旧端会话文件；字段名已与 TS 对齐，仅转换判别字段与中断状态。 */
export function normalizeSession(raw: unknown): Session | null {
  const r = raw as Record<string, unknown> | null
  if (!r || typeof r !== 'object') return null
  const messages = Array.isArray(r.messages)
    ? r.messages.map(normalizeMessage).filter((x): x is Message => x !== null)
    : []
  if (!String(r.id ?? '')) return null
  return {
    id: String(r.id),
    title: String(r.title ?? '新会话'),
    createdAt: Number(r.createdAt ?? 0),
    updatedAt: Number(r.updatedAt ?? 0),
    messages,
    rootMessageId: (r.rootMessageId as string | null) ?? null,
    contextCheckpoints: Array.isArray(r.contextCheckpoints) ? r.contextCheckpoints : [],
    roleId: (r.roleId as string | null) ?? null,
  }
}

/**
 * 解析旧端/新端导出的备份文本，返回规范化会话列表。
 * 兼容：聚合包 { format_version, sessions: [...] }、纯数组、单会话文件（顶层即 Session）。
 */
export function normalizeSessionList(rawText: string): Session[] {
  let obj: unknown
  try {
    obj = JSON.parse(rawText.trim())
  } catch {
    return []
  }
  let incoming: unknown
  if (Array.isArray(obj)) {
    incoming = obj
  } else if (obj && typeof obj === 'object' && Array.isArray((obj as Record<string, unknown>).sessions)) {
    incoming = (obj as Record<string, unknown>).sessions
  } else if (obj && typeof obj === 'object' && (obj as Record<string, unknown>).messages !== undefined) {
    incoming = [obj]
  } else {
    return []
  }
  return (incoming as unknown[]).map(normalizeSession).filter((x): x is Session => x !== null)
}
