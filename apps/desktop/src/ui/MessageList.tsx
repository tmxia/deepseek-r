import type { AssistantMsg, Message, ReplyBlock, UserMsg } from '../models/types'

function UserRow({ msg }: { msg: UserMsg }) {
  return (
    <div className="message-row user">
      <div className="message-bubble">{msg.content}</div>
    </div>
  )
}

type ThinkingBlock = Extract<ReplyBlock, { kind: 'thinking' }>
type TextBlock = Extract<ReplyBlock, { kind: 'text' }>

function AssistantRow({ msg }: { msg: AssistantMsg }) {
  const thinking = msg.blocks.find(
    (b): b is ThinkingBlock => b.kind === 'thinking' && b.thinking.length > 0,
  )
  const texts = msg.blocks.filter((b): b is TextBlock => b.kind === 'text')
  const toolCount = msg.blocks.filter((b) => b.kind === 'tool').length

  return (
    <div className="message-row assistant">
      <div className="message-bubble">
        {thinking && <div className="thinking-block">{thinking.thinking}</div>}
        {texts.map((b, i) => (
          <div key={i}>{b.text}</div>
        ))}
        {toolCount > 0 && <div className="sidebar-item-time">（{toolCount} 个工具结果）</div>}
        {msg.status === 'STREAMING' && texts.length === 0 && !thinking && <div className="sidebar-item-time">正在思考…</div>}
        {msg.status === 'ERROR' && msg.error && <div className="error-text">{msg.error.message}</div>}
      </div>
    </div>
  )
}

export function MessageList({ messages }: { messages: Message[] }) {
  return (
    <div className="message-list">
      {messages.map((m) =>
        m.role === 'user' ? <UserRow key={m.id} msg={m} /> : <AssistantRow key={m.id} msg={m} />,
      )}
    </div>
  )
}
