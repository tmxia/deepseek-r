import { useRef } from 'react'
import type { FileAttachment } from '../models/types'

interface ComposerProps {
  input: string
  onInput: (v: string) => void
  thinking: boolean
  onToggleThinking: () => void
  streaming: boolean
  uploading: boolean
  attachments: FileAttachment[]
  onAddFiles: (files: FileList) => void
  onRemoveAttachment: (id: string) => void
  onSend: () => void
  onStop: () => void
}

export function Composer({
  input,
  onInput,
  thinking,
  onToggleThinking,
  streaming,
  uploading,
  attachments,
  onAddFiles,
  onRemoveAttachment,
  onSend,
  onStop,
}: ComposerProps) {
  const fileRef = useRef<HTMLInputElement>(null)

  const onKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      if (!streaming) onSend()
    }
  }

  const canSend = !streaming && !uploading && (input.trim() || attachments.length > 0)

  return (
    <div className="composer">
      {attachments.length > 0 && (
        <div className="attach-row">
          {attachments.map((a) => (
            <div key={a.id} className="attach-chip">
              {a.isImage && a.localPath ? (
                <img className="attach-thumb" src={a.localPath} alt={a.name} />
              ) : (
                <span className="attach-file-icon">📄</span>
              )}
              <span className="attach-name">{a.name}</span>
              <button className="attach-del" onClick={() => onRemoveAttachment(a.id)}>
                ×
              </button>
            </div>
          ))}
        </div>
      )}
      <div className="composer-box">
        <input
          ref={fileRef}
          type="file"
          multiple
          hidden
          onChange={(e) => {
            if (e.target.files) onAddFiles(e.target.files)
            e.target.value = ''
          }}
        />
        <button
          className="action-btn"
          title="添加附件"
          onClick={() => fileRef.current?.click()}
        >
          📎
        </button>
        <textarea
          value={input}
          placeholder="输入消息…（Enter 发送，Shift+Enter 换行）"
          onChange={(e) => onInput(e.target.value)}
          onKeyDown={onKeyDown}
          rows={1}
        />
        <button
          className={`thinking-toggle-btn${thinking ? ' active' : ''}`}
          onClick={onToggleThinking}
          title="开关深度思考"
        >
          {thinking ? '思考：开' : '思考：关'}
        </button>
        {streaming ? (
          <button className="send-btn" onClick={onStop}>
            停止
          </button>
        ) : (
          <button className="send-btn" onClick={onSend} disabled={!canSend}>
            {uploading ? '上传中…' : '发送'}
          </button>
        )}
      </div>
    </div>
  )
}
