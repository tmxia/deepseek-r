import type { Message, ReplyBlock } from '../models/types'
import { MODEL, SYSTEM_PROMPT } from './config'
import { computeDynamicMaxTokens, estimateRequestInputTokens } from './tokens'

type AssistantMsg = Extract<Message, { role: 'assistant' }>
type UserMsg = Extract<Message, { role: 'user' }>
type TextBlock = Extract<ReplyBlock, { kind: 'text' }>

/** 历史 assistant 是否可作为上下文回灌（对齐 Kotlin isUsableHistoryReply 的最小口径）。 */
function usableHistoryReply(a: AssistantMsg): boolean {
  if (a.status !== 'DONE' && a.status !== 'STOPPED') return false
  if (a.stopReason === 'refusal') return false
  const texts = a.blocks.filter((b): b is TextBlock => b.kind === 'text')
  if (texts.some((b) => b.isTemplate)) return false
  return texts.some((b) => b.text.trim().length > 0)
}

/** 历史 assistant 回灌：只合并正文 text，thinking/tool 块不入历史（对齐旧端）。 */
function assistantContent(a: AssistantMsg): unknown[] {
  const texts = a.blocks
    .filter((b): b is TextBlock => b.kind === 'text' && !b.isTemplate)
    .map((b) => b.text)
    .filter((t) => t.length > 0)
  if (texts.length === 0) return []
  return [{ type: 'text', text: texts.join('\n\n') }]
}

/** prefix 续写用 assistant 内容：thinking 块按本轮思考开关带，text 块合并（对齐旧端）。 */
function assistantPrefixContent(a: AssistantMsg, includeThinking: boolean): unknown[] {
  const content: unknown[] = []
  let pendingText: string[] = []
  const flushText = () => {
    const t = pendingText.join('\n\n')
    if (t.trim()) content.push({ type: 'text', text: t })
    pendingText = []
  }
  for (const b of a.blocks) {
    if (b.kind === 'thinking') {
      flushText()
      if (includeThinking && b.thinking.trim()) {
        content.push({ type: 'thinking', thinking: b.thinking, signature: b.signature ?? '' })
      }
    } else if (b.kind === 'text') {
      if (b.isTemplate) continue
      if (b.text.trim()) pendingText.push(b.text)
    }
  }
  flushText()
  return content
}

/** user 消息 content：有附件时为块数组（image/document file_id + text），否则为字符串。 */
function userContent(u: UserMsg): unknown {
  const blocks: unknown[] = u.files
    .filter((f) => f.serverId)
    .map((f) => ({
      type: f.isImage ? 'image' : 'document',
      source: { type: 'file', file_id: f.serverId },
    }))
  if (blocks.length === 0) return u.content
  if (u.content) blocks.push({ type: 'text', text: u.content })
  return blocks
}

/** 构造请求 messages：成对历史 + 当前提问；prefix 续写时末尾追加前缀 assistant。 */
export function buildMessages(
  history: Message[],
  question: UserMsg,
  prefix?: AssistantMsg | null,
  includeThinking = false,
): unknown[] {
  const messages: unknown[] = []
  let i = 0
  while (i + 1 < history.length) {
    const u = history[i]
    const a = history[i + 1]
    if (u.role === 'user' && a.role === 'assistant' && usableHistoryReply(a)) {
      messages.push({ role: 'user', content: userContent(u) })
      messages.push({ role: 'assistant', content: assistantContent(a) })
      i++
    }
    i++
  }
  messages.push({ role: 'user', content: userContent(question) })
  if (prefix && prefix.prefix) {
    const content = assistantPrefixContent(prefix, includeThinking)
    if (content.length > 0) messages.push({ role: 'assistant', content })
  }
  return messages
}

export interface CreateRequestOptions {
  thinking: boolean
  search?: boolean
  roleDirective?: string
  memoryPrompt?: string
  /** 续写前缀：复用原回复作为消息末尾 assistant 前缀。 */
  prefix?: AssistantMsg | null
}

/** 构造 /anthropic/v1/messages 请求体。上下文摘要后续迁。 */
export function buildCreateMessageRequest(
  history: Message[],
  question: UserMsg,
  opts: CreateRequestOptions,
): Record<string, unknown> {
  const tools: Record<string, string>[] = [{ type: 'deepseek_read_url', name: 'deepseek_read_url' }]
  if (opts.search) tools.push({ type: 'deepseek_web_search', name: 'deepseek_web_search' })
  const maxTokens = computeDynamicMaxTokens(estimateRequestInputTokens(history, question))
  const systemParts = [SYSTEM_PROMPT, opts.roleDirective, opts.memoryPrompt].filter((p) => p && p.trim())
  return {
    model: MODEL,
    max_tokens: maxTokens,
    system: [
      { type: 'text', text: systemParts.join('\n'), cache_control: { type: 'ephemeral' } },
    ],
    messages: buildMessages(history, question, opts.prefix, opts.thinking),
    thinking: { type: opts.thinking ? 'enabled' : 'disabled' },
    safety_check: { level: 'low' },
    tools,
    stream: true,
  }
}
