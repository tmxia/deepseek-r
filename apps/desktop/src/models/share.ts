// 对话转纯文本（分享/复制底稿）：对齐 Kotlin formatShareTranscript。
import type { Message } from '../models/types'
import { replyText } from '../models/types'

/** 把消息序列拼成 "User:/DeepSeek:" 分段文本；空内容跳过。 */
export function formatTranscript(messages: Message[]): string {
  const parts: string[] = []
  for (const m of messages) {
    if (m.role === 'user') {
      if (m.content.trim()) parts.push(`User:\n${m.content.trim()}`)
    } else {
      const txt = replyText(m).trim()
      if (txt) parts.push(`DeepSeek:\n${txt}`)
    }
  }
  return parts.join('\n\n')
}
