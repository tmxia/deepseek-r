import { useState } from 'react'
import { loadApiKey } from './store/sessionStore'
import { ApiKeyForm } from './ui/ApiKeyForm'
import { ChatPage } from './ui/ChatPage'

export default function App() {
  const [apiKey, setApiKey] = useState(() => loadApiKey())

  if (!apiKey) {
    return (
      <div className="center-screen">
        <ApiKeyForm onSaved={() => setApiKey(loadApiKey())} />
      </div>
    )
  }

  return <ChatPage />
}
