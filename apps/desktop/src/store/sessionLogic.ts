// 会话可见链与续写闸门：对齐 Kotlin SessionLogic.canContinueReply。
import type { AssistantMsg, ReplyBlock } from '../models/types'

/** 续写闸门需排除的工具结果类型（对齐旧端）。 */
const TOOL_BLOCK_EXCLUDED = new Set([
  'server_tool_use',
  'web_search_tool_result',
  'web_fetch_tool_result',
])

function toolBlockType(block: Extract<ReplyBlock, { kind: 'tool' }>): string | null {
  const payload = block.payload as { type?: string } | null
  return payload?.type ?? null
}

/** 中断错误是否可带前缀续写；鉴权/余额等不可自动续写。 */
function isRecoverableError(err: NonNullable<AssistantMsg['error']>): boolean {
  if (err.kind === 'network' || err.kind === 'protocol') return true
  if (err.kind !== 'http') return false
  return err.status == null || err.status === 429 || err.status >= 500
}

/**
 * 被停止、到输出上限或可恢复错误的回复可续写。
 * prefix 关闭、被拒/工具中断、含模板文本或排除类工具块的回复不可续写。
 */
export function canContinueReply(reply: AssistantMsg): boolean {
  if (!reply.prefix || reply.stopReason === 'refusal' || reply.stopReason === 'tool_use') return false
  for (const block of reply.blocks) {
    if (block.kind === 'text' && block.isTemplate) return false
    if (block.kind === 'tool' && TOOL_BLOCK_EXCLUDED.has(toolBlockType(block) ?? '')) return false
  }
  if (reply.status === 'STOPPED') return true
  if (reply.status === 'DONE' && reply.stopReason === 'max_tokens') return true
  if (reply.status === 'ERROR' && reply.error && isRecoverableError(reply.error)) return true
  return false
}
