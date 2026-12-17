// 流式事件 → assistant 消息状态归约：对齐 Kotlin ChatStore.applyEvent / toReplyBlock / mergeUsage。
import type { AssistantMsg, ReplyBlock, TokenUsage } from '../models/types'
import type { StreamEvent } from '../api/client'

type RawUsage = {
  input_tokens?: number
  output_tokens?: number
  cache_read_input_tokens?: number
  cache_creation_input_tokens?: number
}

/** 字段级合并：新帧出现且为正的字段覆盖，缺失/0 保留上一帧。 */
function mergeUsage(prev: TokenUsage | null, raw: RawUsage | null | undefined): TokenUsage | null {
  if (!raw) return prev
  const num = (v: number | undefined): number | null =>
    typeof v === 'number' && v > 0 ? v : null
  const next: TokenUsage = {
    inputTokens: num(raw.input_tokens) ?? prev?.inputTokens ?? null,
    outputTokens: num(raw.output_tokens) ?? prev?.outputTokens ?? null,
    cacheReadTokens: num(raw.cache_read_input_tokens) ?? prev?.cacheReadTokens ?? null,
    cacheCreationTokens: num(raw.cache_creation_input_tokens) ?? prev?.cacheCreationTokens ?? null,
  }
  if (
    next.inputTokens == null &&
    next.outputTokens == null &&
    next.cacheReadTokens == null &&
    next.cacheCreationTokens == null
  ) {
    return prev
  }
  return next
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function toReplyBlock(block: any): ReplyBlock | null {
  if (!block || typeof block.type !== 'string') return null
  switch (block.type) {
    case 'text':
      return { kind: 'text', text: block.text ?? '', citations: [], isTemplate: false }
    case 'thinking':
      return {
        kind: 'thinking',
        thinking: block.thinking ?? '',
        signature: block.signature ?? null,
        startedAt: Date.now(),
        endedAt: null,
        elapsedSeconds: null,
      }
    case 'server_tool_use':
    case 'web_search_tool_result':
    case 'web_fetch_tool_result':
      return { kind: 'tool', payload: block }
    default:
      return null
  }
}

/**
 * 应用一个 SSE 事件。indexMap 维护 SSE content_block index → blocks 数组下标，
 * 由调用方在一次流式会话内持有。
 */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export function applyEvent(reply: AssistantMsg, event: StreamEvent, indexMap: Map<number, number>): AssistantMsg {
  const next: AssistantMsg = reply.status === 'STREAMING' ? reply : { ...reply, status: 'STREAMING' }
  const p = event.payload ?? {}

  switch (event.type) {
    case 'message_start': {
      const raw = p.message?.usage as RawUsage | undefined
      return { ...next, usage: mergeUsage(next.usage, raw) }
    }

    case 'content_block_start': {
      const index: number = p.index
      const converted = toReplyBlock(p.content_block)
      if (!converted) return next
      let existingThinking = -1
      for (let i = next.blocks.length - 1; i >= 0; i--) {
        if (next.blocks[i].kind === 'thinking') {
          existingThinking = i
          break
        }
      }
      if (converted.kind === 'thinking' && existingThinking >= 0) {
        indexMap.set(index, existingThinking)
        return next
      }
      indexMap.set(index, next.blocks.length)
      return { ...next, blocks: [...next.blocks, converted] }
    }

    case 'content_block_delta': {
      const idx = indexMap.get(p.index)
      if (idx === undefined) return next
      const delta = p.delta ?? {}
      const blocks = next.blocks.map((b, i) => {
        if (i !== idx) return b
        if (b.kind === 'text') {
          if (delta.type === 'text_delta') {
            return { ...b, text: b.text + (delta.text ?? '') }
          }
          if (delta.type === 'citations_delta' && delta.citation) {
            const c = delta.citation
            return {
              ...b,
              citations: [
                ...b.citations,
                { url: c.url ?? '', title: c.title ?? null, cited_text: c.cited_text ?? '' },
              ],
            }
          }
          return b
        }
        if (b.kind === 'thinking') {
          if (delta.type === 'thinking_delta') return { ...b, thinking: b.thinking + (delta.thinking ?? '') }
          if (delta.type === 'signature_delta') return { ...b, signature: (b.signature ?? '') + (delta.signature ?? '') }
          return b
        }
        return b
      })
      return { ...next, blocks }
    }

    case 'content_block_stop': {
      const idx = indexMap.get(p.index)
      if (idx === undefined) return next
      indexMap.delete(p.index)
      const blocks = next.blocks.map((b, i) =>
        i === idx && b.kind === 'thinking' && b.startedAt != null && b.endedAt == null
          ? { ...b, endedAt: Date.now() }
          : b,
      )
      return { ...next, blocks }
    }

    case 'message_delta': {
      const delta = p.delta ?? {}
      return {
        ...next,
        stopReason: delta.stop_reason ?? next.stopReason,
        usage: mergeUsage(next.usage, p.usage as RawUsage | undefined),
      }
    }

    default:
      return next
  }
}
