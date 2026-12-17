// 数据模型：对齐现有 desktop Kotlin Models.kt 的序列化字段，便于 JSON 互通与真机对照。
// 联合类型对应 Kotlin sealed class，判别字段用 role / kind。

export type ReplyStatus = 'PENDING' | 'STREAMING' | 'DONE' | 'STOPPED' | 'ERROR'

export interface Citation {
  url: string
  title: string | null
  cited_text: string
}

export interface FileAttachment {
  id: string
  serverId: string | null
  name: string
  size: number
  isImage: boolean
  mimeType: string
  localPath: string | null
  serverImageMaxEdge: number | null
  serverImageConverted: boolean | null
}

export type ReplyBlock =
  | {
      kind: 'thinking'
      thinking: string
      signature: string | null
      startedAt: number | null
      endedAt: number | null
      elapsedSeconds: number | null
    }
  | {
      kind: 'text'
      text: string
      citations: Citation[]
      isTemplate: boolean
    }
  | {
      kind: 'tool'
      payload: unknown
    }

export interface TokenUsage {
  inputTokens: number | null
  outputTokens: number | null
  cacheReadTokens: number | null
  cacheCreationTokens: number | null
}

export interface ReplyError {
  kind: string
  message: string
  status: number | null
  retryable: boolean | null
}

export type Message =
  | {
      role: 'user'
      id: string
      content: string
      files: FileAttachment[]
      createdAt: number
      parentId: string | null
      selectedChildId: string | null
    }
  | {
      role: 'assistant'
      id: string
      createdAt: number
      model: string | null
      thinking: boolean
      search: boolean
      latestReminder: string | null
      prefix: boolean
      status: ReplyStatus
      blocks: ReplyBlock[]
      stopReason: string | null
      error: ReplyError | null
      reaction: string | null
      usage: TokenUsage | null
      parentId: string | null
      selectedChildId: string | null
    }

export type UserMsg = Extract<Message, { role: 'user' }>
export type AssistantMsg = Extract<Message, { role: 'assistant' }>

export interface ContextCheckpoint {
  replyId: string
  summary: string
  offset: number | null
}

export interface Session {
  id: string
  title: string
  createdAt: number
  updatedAt: number
  messages: Message[]
  rootMessageId: string | null
  contextCheckpoints: ContextCheckpoint[]
  roleId: string | null
}

export interface SessionSummary {
  id: string
  title: string
  createdAt: number
  updatedAt: number
}

/** 由 assistant 所有 text 块拼接正文（对齐 Kotlin replyText）。 */
export function replyText(msg: Extract<Message, { role: 'assistant' }>): string {
  return msg.blocks
    .filter((b): b is Extract<ReplyBlock, { kind: 'text' }> => b.kind === 'text')
    .map((b) => b.text)
    .join('')
}
