import { useState } from 'react'
import { loadApiKey } from './store/sessionStore'
import { useTheme } from './store/useTheme'
import { ApiKeyForm } from './ui/ApiKeyForm'
import { ChatPage } from './ui/ChatPage'
import { SettingsPanel } from './ui/SettingsPanel'

export default function App() {
  const { mode, setTheme } = useTheme()
  const [apiKey, setApiKey] = useState(() => loadApiKey())
  const [settingsOpen, setSettingsOpen] = useState(false)

  if (!apiKey) {
    return (
      <div className="center-screen">
        <ApiKeyForm onSaved={() => setApiKey(loadApiKey())} />
      </div>
    )
  }

  return (
    <>
      <ChatPage onOpenSettings={() => setSettingsOpen(true)} />
      {settingsOpen && (
        <SettingsPanel
          theme={mode}
          onThemeChange={setTheme}
          onClose={() => setSettingsOpen(false)}
          onApiKeySaved={() => setApiKey(loadApiKey())}
        />
      )}
    </>
  )
}
