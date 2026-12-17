interface ComposerProps {
  input: string
  onInput: (v: string) => void
  thinking: boolean
  onToggleThinking: () => void
  streaming: boolean
  onSend: () => void
  onStop: () => void
}

export function Composer({
  input,
  onInput,
  thinking,
  onToggleThinking,
  streaming,
  onSend,
  onStop,
}: ComposerProps) {
  const onKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      if (!streaming) onSend()
    }
  }

  return (
    <div className="composer">
      <div className="composer-box">
        <textarea
          value={input}
          placeholder="输入消息…（Enter 发送，Shift+Enter 换行）"
          onChange={(e) => onInput(e.target.value)}
          onKeyDown={onKeyDown}
          rows={1}
        />
        <button
          className="sidebar-new"
          onClick={onToggleThinking}
          title="开关深度思考"
          style={{ flex: '0 0 auto' }}
        >
          {thinking ? '思考：开' : '思考：关'}
        </button>
        {streaming ? (
          <button className="send-btn" onClick={onStop}>
            停止
          </button>
        ) : (
          <button className="send-btn" onClick={onSend} disabled={!input.trim()}>
            发送
          </button>
        )}
      </div>
    </div>
  )
}
