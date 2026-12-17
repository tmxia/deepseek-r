import { useChat } from '../store/useChat'
import { summaries } from '../store/sessionStore'
import { formatTranscript } from '../models/share'
import { Sidebar } from './Sidebar'
import { MessageList, type MessageActions } from './MessageList'
import { Composer } from './Composer'
import { RolePicker } from './RolePicker'

interface ChatPageProps {
  onOpenSettings: () => void
}

async function copyText(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    /* 剪贴板不可用时静默 */
  }
}

export function ChatPage({ onOpenSettings }: ChatPageProps) {
  const chat = useChat()

  const actions: MessageActions = {
    streaming: chat.streaming,
    onCopy: (text) => void copyText(text),
    onRegenerate: () => void chat.regenerate(),
    onContinue: (msgId) => void chat.continueReply(msgId),
    onReaction: (msgId, reaction) => chat.setReaction(msgId, reaction),
    onStop: chat.stop,
  }

  const title = chat.active?.title || '新对话'

  const shareTranscript = async () => {
    const text = formatTranscript(chat.active?.messages ?? [])
    if (text) await copyText(text)
  }

  return (
    <div className="chat-layout">
      <Sidebar
        summaries={summaries(chat.sessions)}
        activeId={chat.activeId}
        onNew={chat.newSession}
        onSelect={chat.selectSession}
        onRemove={chat.removeSession}
      />
      <main className="main">
        <div className="main-toolbar">
          <div className="main-title">{title}</div>
          <RolePicker value={chat.activeRoleId} onChange={chat.setRole} />
          <button className="action-btn" onClick={() => void shareTranscript()} title="复制对话文本">
            分享
          </button>
          <button className="action-btn" onClick={onOpenSettings} title="设置">
            ⚙ 设置
          </button>
        </div>
        <MessageList key={chat.activeId} messages={chat.active?.messages ?? []} actions={actions} />
        <Composer
          input={chat.input}
          onInput={chat.setInput}
          thinking={chat.thinking}
          onToggleThinking={chat.toggleThinking}
          streaming={chat.streaming}
          uploading={chat.uploading}
          attachments={chat.attachments}
          onAddFiles={chat.addFiles}
          onRemoveAttachment={chat.removeAttachment}
          onSend={() => void chat.send(chat.input)}
          onStop={chat.stop}
        />
      </main>
    </div>
  )
}
