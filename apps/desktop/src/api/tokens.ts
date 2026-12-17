//  token 估算：对齐 Kotlin ApiProtocol.kt 的粗估口径（非 BPE 精确计数，仅用于动态 max_tokens 余量计算）。
import type {
  AssistantMsg,
  FileAttachment,
  Message,
  UserMsg,
} from '../models/types'
import { replyText } from '../models/types'
import { MAX_OUTPUT_TOKENS, MODEL_WINDOW_TOKENS, SYSTEM_PROMPT } from './config'

const CONTEXT_HEADROOM_TOKENS = 65_536
const MIN_OUTPUT_TOKENS = 1_024

export function estimateTextTokens(text: string): number {
  if (!text) return 0
  let nonAscii = 0
  for (const ch of text) {
    if (ch.codePointAt(0)! > 127) nonAscii++
  }
  const ascii = text.length - nonAscii
  return Math.ceil(ascii / 3 + nonAscii * 1.25)
}

function estimateAttachmentTokens(file: FileAttachment): number {
  if (!file.serverId) return 0
  return file.isImage ? 4_096 : Math.min(131_072, Math.max(512, Math.ceil(file.size / 2)))
}

function estimateUserTokens(user: UserMsg): number {
  return 16 + estimateTextTokens(user.content) + user.files.reduce((s, f) => s + estimateAttachmentTokens(f), 0)
}

function estimateAssistantOutputTokens(reply: AssistantMsg): number {
  const links = reply.blocks.filter(
    (b) => b.kind === 'tool' && (b.payload as { type?: string } | null)?.type === 'web_fetch_tool_result',
  ).length
  return estimateTextTokens(replyText(reply)) + links * 8_192 + 32
}

/** 历史是否可作为上下文（与 protocol.ts 回灌口径一致）。 */
function usableHistory(a: AssistantMsg): boolean {
  if (a.status !== 'DONE' && a.status !== 'STOPPED') return false
  if (a.stopReason === 'refusal') return false
  const texts = a.blocks.filter((b) => b.kind === 'text')
  if (texts.some((b) => b.isTemplate)) return false
  return texts.some((b) => b.text.trim().length > 0)
}

export function estimateRequestInputTokens(history: Message[], question: UserMsg): number {
  let total = 16 + estimateTextTokens(SYSTEM_PROMPT)
  let i = 0
  while (i + 1 < history.length) {
    const u = history[i]
    const a = history[i + 1]
    if (u.role === 'user' && a.role === 'assistant' && usableHistory(a)) {
      if (u.content || u.files.some((f) => f.serverId)) {
        total += estimateUserTokens(u) + estimateAssistantOutputTokens(a)
      }
      i++
    }
    i++
  }
  total += estimateUserTokens(question)
  return total
}

export function computeDynamicMaxTokens(
  estimatedInputTokens: number,
  cap: number = MAX_OUTPUT_TOKENS,
  windowTokens: number = MODEL_WINDOW_TOKENS,
  headroom: number = CONTEXT_HEADROOM_TOKENS,
): number {
  const available = windowTokens - estimatedInputTokens - headroom
  return Math.min(cap, Math.max(MIN_OUTPUT_TOKENS, available))
}
