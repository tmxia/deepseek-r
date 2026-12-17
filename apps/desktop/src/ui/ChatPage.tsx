import { useChat } from '../store/useChat'
import { summaries } from '../store/sessionStore'
import { Sidebar } from './Sidebar'
import { MessageList } from './MessageList'
import { Composer } from './Composer'

export function ChatPage() {
  const chat = useChat()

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
        <MessageList messages={chat.active?.messages ?? []} />
        <Composer
          input={chat.input}
          onInput={chat.setInput}
          thinking={chat.thinking}
          onToggleThinking={chat.toggleThinking}
          streaming={chat.streaming}
          onSend={() => void chat.send(chat.input)}
          onStop={chat.stop}
        />
      </main>
    </div>
  )
}
