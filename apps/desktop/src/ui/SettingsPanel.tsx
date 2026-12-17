import { useState } from 'react'
import { verifyApiKey } from '../api/client'
import { API_ORIGIN } from '../api/config'
import {
  loadApiKey,
  loadOrigin,
  saveApiKey,
  saveOrigin,
  type ThemeMode,
} from '../store/sessionStore'
interface SettingsPanelProps {
  theme: ThemeMode
  onThemeChange: (v: ThemeMode) => void
  onClose: () => void
  onApiKeySaved: () => void
}

export function SettingsPanel({ theme, onThemeChange, onClose, onApiKeySaved }: SettingsPanelProps) {
  const [apiKey, setApiKey] = useState(loadApiKey())
  const [origin, setOrigin] = useState(loadOrigin() || API_ORIGIN)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [saved, setSaved] = useState('')

  const saveKey = async () => {
    const key = apiKey.trim()
    if (!key || busy) return
    setBusy(true)
    setError('')
    setSaved('')
    try {
      await verifyApiKey(key, origin)
      saveApiKey(key)
      setSaved('API Key 已保存')
      onApiKeySaved()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  const clearKey = () => {
    saveApiKey('')
    setApiKey('')
    onApiKeySaved()
  }

  const persistOrigin = () => {
    saveOrigin(origin)
    setSaved('接口地址已保存')
  }

  return (
    <div className="settings-overlay" onClick={onClose}>
      <div className="settings-panel" onClick={(e) => e.stopPropagation()}>
        <div className="settings-head">
          <h2>设置</h2>
          <button className="sidebar-item-del" onClick={onClose}>
            ×
          </button>
        </div>

        <div className="settings-group">
          <label className="settings-label">API Key</label>
          <input
            type="password"
            value={apiKey}
            placeholder="sk-..."
            onChange={(e) => setApiKey(e.target.value)}
          />
          <div className="settings-row">
            <button className="send-btn" onClick={() => void saveKey()} disabled={busy}>
              {busy ? '校验中…' : '保存 Key'}
            </button>
            <button className="action-btn" onClick={clearKey}>
              清除 Key
            </button>
          </div>
        </div>

        <div className="settings-group">
          <label className="settings-label">接口地址</label>
          <input value={origin} onChange={(e) => setOrigin(e.target.value)} />
          <div className="settings-row">
            <button className="action-btn" onClick={persistOrigin}>
              保存地址
            </button>
          </div>
        </div>

        <div className="settings-group">
          <label className="settings-label">主题</label>
          <div className="settings-row">
            {(['light', 'dark', 'system'] as ThemeMode[]).map((m) => (
              <button
                key={m}
                className={`action-btn${theme === m ? ' active' : ''}`}
                onClick={() => onThemeChange(m)}
              >
                {m === 'light' ? '浅色' : m === 'dark' ? '暗色' : '跟随系统'}
              </button>
            ))}
          </div>
        </div>

        {error && <div className="error-text">{error}</div>}
        {saved && <div className="settings-saved">{saved}</div>}
      </div>
    </div>
  )
}
