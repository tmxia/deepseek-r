import { useState } from 'react'
import { verifyApiKey } from '../api/client'
import { API_ORIGIN } from '../api/config'
import { loadOrigin, saveApiKey } from '../store/sessionStore'

export function ApiKeyForm({ onSaved }: { onSaved: () => void }) {
  const [value, setValue] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const submit = async () => {
    const key = value.trim()
    if (!key || busy) return
    setBusy(true)
    setError('')
    try {
      await verifyApiKey(key, loadOrigin() || API_ORIGIN)
      saveApiKey(key)
      onSaved()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="api-card">
      <h2>DeepSeek-R</h2>
      <p className="hint">填写 API Key 后开始对话。Key 仅保存在本机。</p>
      <input
        type="password"
        placeholder="sk-..."
        value={value}
        onChange={(e) => setValue(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') void submit()
        }}
      />
      <button className="send-btn" onClick={() => void submit()} disabled={busy}>
        {busy ? '校验中…' : '保存并继续'}
      </button>
      {error && <div className="error-text">{error}</div>}
    </div>
  )
}
