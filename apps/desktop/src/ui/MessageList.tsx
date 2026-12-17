import { useEffect, useRef, useState } from 'react'
import type { AssistantMsg, Message, ReplyBlock, UserMsg } from '../models/types'
import { replyText } from '../models/types'
import { canContinueReply } from '../store/sessionLogic'
import { Markdown } from './markdown/Markdown'
import { ContextMenu, type MenuItem } from './ContextMenu'

type ThinkingBlock = Extract<ReplyBlock, { kind: 'thinking' }>
type TextBlock = Extract<ReplyBlock, { kind: 'text' }>

export interface MessageActions {
  streaming: boolean
  onCopy: (text: string) => void
  onRegenerate: (msgId: string) => void
  onContinue: (msgId: string) => void
  onReaction: (msgId: string, reaction: string | null) => void
  onStop: () => void
}

function UserRow({ msg, actions }: { msg: UserMsg; actions: MessageActions }) {
  const [menu, setMenu] = useState<{ x: number; y: number } | null>(null)
  const items: MenuItem[] = [{ label: '复制', onClick: () => actions.onCopy(msg.content) }]
  return (
    <div
      className="message-row user"
      onContextMenu={(e) => {
        e.preventDefault()
        setMenu({ x: e.clientX, y: e.clientY })
      }}
    >
      <div className="message-bubble">
        {msg.files.length > 0 && (
          <div className="attach-row">
            {msg.files.map((a) => (
              <div key={a.id} className="attach-chip">
                {a.isImage && a.localPath ? (
                  <img className="attach-thumb" src={a.localPath} alt={a.name} />
                ) : (
                  <span className="attach-file-icon">📄</span>
                )}
                <span className="attach-name">{a.name}</span>
              </div>
            ))}
          </div>
        )}
        {msg.content && <div>{msg.content}</div>}
      </div>
      {menu && <ContextMenu x={menu.x} y={menu.y} items={items} onClose={() => setMenu(null)} />}
    </div>
  )
}

function ThinkingBlockView({ block }: { block: ThinkingBlock }) {
  const [open, setOpen] = useState(false)
  return (
    <div className="thinking-block">
      <button className="thinking-toggle" onClick={() => setOpen((v) => !v)}>
        <span className={`thinking-caret ${open ? 'open' : ''}`}>▸</span>
        思考过程
      </button>
      {open && <div className="thinking-body">{block.thinking}</div>}
    </div>
  )
}

function CitationList({ citations }: { citations: TextBlock['citations'] }) {
  if (citations.length === 0) return null
  return (
    <div className="citation-list">
      {citations.map((c, i) => (
        <a key={i} className="citation-item" href={c.url} target="_blank" rel="noreferrer">
          [{i + 1}] {c.title || c.url}
        </a>
      ))}
    </div>
  )
}

function ToolSummary({ block }: { block: Extract<ReplyBlock, { kind: 'tool' }> }) {
  const p = block.payload as { type?: string; name?: string; query?: string; title?: string } | null
  const label = p?.name || p?.type || '工具'
  const detail = p?.query || p?.title || ''
  return (
    <div className="tool-block">
      <span className="tool-badge">{label}</span>
      {detail && <span className="tool-detail">{detail}</span>}
    </div>
  )
}

function usageText(msg: AssistantMsg): string {
  const u = msg.usage
  if (!u) return ''
  const parts: string[] = []
  if (u.inputTokens) parts.push(`输入 ${u.inputTokens}`)
  if (u.outputTokens) parts.push(`输出 ${u.outputTokens}`)
  if (u.cacheReadTokens) parts.push(`缓存读 ${u.cacheReadTokens}`)
  return parts.join(' · ')
}

function AssistantRow({ msg, actions }: { msg: AssistantMsg; actions: MessageActions }) {
  const [menu, setMenu] = useState<{ x: number; y: number } | null>(null)
  const thinking = msg.blocks.find((b): b is ThinkingBlock => b.kind === 'thinking' && b.thinking.length > 0)
  const texts = msg.blocks.filter((b): b is TextBlock => b.kind === 'text')
  const tools = msg.blocks.filter((b): b is Extract<ReplyBlock, { kind: 'tool' }> => b.kind === 'tool')
  const usage = usageText(msg)
  const fullText = replyText(msg)
  const canContinue = canContinueReply(msg)

  const menuItems: MenuItem[] = [
    { label: '复制', onClick: () => actions.onCopy(fullText) },
    { label: '重新生成', onClick: () => actions.onRegenerate(msg.id) },
  ]
  if (canContinue) menuItems.push({ label: '续写', onClick: () => actions.onContinue(msg.id) })
  if (actions.streaming) menuItems.push({ label: '停止', onClick: actions.onStop, danger: true })

  const toggleReaction = (r: string) => {
    actions.onReaction(msg.id, msg.reaction === r ? null : r)
  }

  return (
    <div
      className="message-row assistant"
      onContextMenu={(e) => {
        e.preventDefault()
        setMenu({ x: e.clientX, y: e.clientY })
      }}
    >
      <div className="message-bubble">
        {thinking && <ThinkingBlockView block={thinking} />}
        {texts.map((b, i) => (
          <div key={i}>
            <Markdown text={b.text} />
            <CitationList citations={b.citations} />
          </div>
        ))}
        {tools.map((b, i) => (
          <ToolSummary key={i} block={b} />
        ))}
        {msg.status === 'STREAMING' && texts.length === 0 && !thinking && tools.length === 0 && (
          <div className="sidebar-item-time">正在思考…</div>
        )}
        {msg.status === 'ERROR' && msg.error && <div className="error-text">{msg.error.message}</div>}
        {usage && <div className="usage-text">{usage}</div>}

        {!actions.streaming &&
          (msg.status === 'DONE' || msg.status === 'STOPPED' || msg.status === 'ERROR') && (
            <div className="message-actions">
              <button className="action-btn" onClick={() => actions.onCopy(fullText)} title="复制">
                复制
              </button>
              <button className="action-btn" onClick={() => actions.onRegenerate(msg.id)} title="重新生成">
                重生成
              </button>
              {canContinue && (
                <button className="action-btn" onClick={() => actions.onContinue(msg.id)} title="续写">
                  续写
                </button>
              )}
              {msg.status === 'DONE' && (
                <>
                  <button
                    className={`action-btn${msg.reaction === 'up' ? ' active' : ''}`}
                    onClick={() => toggleReaction('up')}
                    title="赞"
                  >
                    👍
                  </button>
                  <button
                    className={`action-btn${msg.reaction === 'down' ? ' active' : ''}`}
                    onClick={() => toggleReaction('down')}
                    title="踩"
                  >
                    👎
                  </button>
                </>
              )}
            </div>
          )}
      </div>
      {menu && <ContextMenu x={menu.x} y={menu.y} items={menuItems} onClose={() => setMenu(null)} />}
    </div>
  )
}

export function MessageList({ messages, actions }: { messages: Message[]; actions: MessageActions }) {
  const listRef = useRef<HTMLDivElement>(null)
  const stickRef = useRef(true)

  const onScroll = () => {
    const el = listRef.current
    if (!el) return
    stickRef.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80
  }

  useEffect(() => {
    const el = listRef.current
    if (el && stickRef.current) el.scrollTop = el.scrollHeight
  }, [messages])

  if (messages.length === 0) {
    return (
      <div className="message-list empty">
        <div className="empty-state">
          <div className="empty-title">DeepSeek-R</div>
          <div className="empty-hint">输入消息开始对话</div>
        </div>
      </div>
    )
  }

  return (
    <div className="message-list" ref={listRef} onScroll={onScroll}>
      {messages.map((m) =>
        m.role === 'user' ? (
          <UserRow key={m.id} msg={m} actions={actions} />
        ) : (
          <AssistantRow key={m.id} msg={m} actions={actions} />
        ),
      )}
    </div>
  )
}
