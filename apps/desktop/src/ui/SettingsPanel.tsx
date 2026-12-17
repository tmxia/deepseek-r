import { useRef, useState, type ChangeEvent } from 'react'
import { fetchBalance, verifyApiKey, type AccountBalance } from '../api/client'
import { API_ORIGIN, APP_VERSION } from '../api/config'
import { checkLatestRelease, type UpdateResult } from '../api/updater'
import { backupSessions, restoreSessions, loadApiKey, loadOrigin, saveApiKey, saveOrigin, type ThemeMode } from '../store/sessionStore'
import { backupProfile, restoreProfile } from '../store/profileStore'
import { ProfileManager } from './ProfileManager'

function downloadJson(filename: string, text: string): void {
  const blob = new Blob([text], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}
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
  const [balance, setBalance] = useState<AccountBalance | null>(null)
  const [balanceBusy, setBalanceBusy] = useState(false)
  const [balanceError, setBalanceError] = useState('')
  const fileRef = useRef<HTMLInputElement>(null)
  const pendingImport = useRef<'sessions' | 'profile'>('sessions')
  const [update, setUpdate] = useState<UpdateResult | null>(null)
  const [updateBusy, setUpdateBusy] = useState(false)

  const checkUpdate = async () => {
    if (updateBusy) return
    setUpdateBusy(true)
    setUpdate(null)
    try {
      setUpdate(await checkLatestRelease(APP_VERSION))
    } catch {
      setUpdate({ upToDate: true })
    } finally {
      setUpdateBusy(false)
    }
  }

  const currencySymbol = (c: string | null): string =>
    c === 'CNY' ? '¥' : c === 'USD' ? '$' : ''

  const triggerImport = (kind: 'sessions' | 'profile') => {
    pendingImport.current = kind
    fileRef.current?.click()
  }

  const onImportFile = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    e.target.value = ''
    if (!file) return
    const raw = await file.text()
    if (pendingImport.current === 'sessions') {
      const r = restoreSessions(raw)
      setSaved(`会话恢复：新增 ${r.added}，合并 ${r.merged}`)
    } else {
      const r = restoreProfile(raw)
      setSaved(`资料恢复：角色 +${r.rolesAdded}/合并 ${r.rolesMerged}，记忆 +${r.memoryAdded}/合并 ${r.memoryMerged}`)
    }
    window.setTimeout(() => window.location.reload(), 600)
  }

  const queryBalance = async () => {
    const key = apiKey.trim()
    if (!key || balanceBusy) return
    setBalanceBusy(true)
    setBalanceError('')
    setBalance(null)
    try {
      setBalance(await fetchBalance(key, origin))
    } catch (e) {
      setBalanceError(e instanceof Error ? e.message : String(e))
    } finally {
      setBalanceBusy(false)
    }
  }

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
          <label className="settings-label">账户余额</label>
          <div className="settings-row">
            <button className="action-btn" onClick={() => void queryBalance()} disabled={balanceBusy}>
              {balanceBusy ? '查询中…' : '查询余额'}
            </button>
          </div>
          {balance && (
            <div className="balance-box">
              <div>
                可用总额 <strong>{currencySymbol(balance.currency)}{balance.totalBalance}</strong>
              </div>
              <div className="balance-sub">
                赠送 {balance.currency ?? ''} {balance.grantedBalance} · 充值 {balance.toppedUpBalance}
              </div>
            </div>
          )}
          {balanceError && <div className="error-text">{balanceError}</div>}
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

        <div className="settings-group">
          <label className="settings-label">更新</label>
          <div className="settings-row">
            <button className="action-btn" onClick={() => void checkUpdate()} disabled={updateBusy}>
              {updateBusy ? '检查中…' : '检查更新'}
            </button>
            <span className="balance-sub">当前版本 {APP_VERSION}</span>
          </div>
          {update && !update.upToDate && (
            <div className="balance-box">
              发现新版本 <strong>{update.version}</strong>
              <div className="balance-sub">
                <a href={update.releaseUrl} target="_blank" rel="noreferrer">前往下载</a>
              </div>
            </div>
          )}
          {update && update.upToDate && <div className="balance-sub">已是最新版本</div>}
        </div>

        <ProfileManager />

        <div className="settings-group">
          <label className="settings-label">数据备份与恢复</label>
          <div className="settings-row">
            <button className="action-btn" onClick={() => downloadJson('deepseek-r-sessions.json', backupSessions())}>
              导出会话
            </button>
            <button className="action-btn" onClick={() => triggerImport('sessions')}>
              导入会话
            </button>
          </div>
          <div className="settings-row">
            <button className="action-btn" onClick={() => downloadJson('deepseek-r-profile.json', backupProfile())}>
              导出角色/记忆
            </button>
            <button className="action-btn" onClick={() => triggerImport('profile')}>
              导入角色/记忆
            </button>
          </div>
          <input ref={fileRef} type="file" accept="application/json,.json" hidden onChange={onImportFile} />
        </div>

        {error && <div className="error-text">{error}</div>}
        {saved && <div className="settings-saved">{saved}</div>}
      </div>
    </div>
  )
}
